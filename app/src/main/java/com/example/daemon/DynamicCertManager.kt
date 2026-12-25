package com.example.daemon

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.io.StringWriter
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.Date

class DynamicCertManager(
    val caCert: X509Certificate,
    val caPrivateKey: PrivateKey,
) {
    private val leafLock = Any()
    private val leafKeyPair: KeyPair by lazy { generateRsaKeyPair(2048) }
    private val leafCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, Pair<PrivateKey, Array<X509Certificate>>>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<PrivateKey, Array<X509Certificate>>>?): Boolean {
                return size > 256
            }
        }
    )

    fun getOrCreateLeaf(host: String): Pair<PrivateKey, Array<X509Certificate>> {
        val cleanHost = sanitizeHostForCert(host)
        leafCache[cleanHost]?.let { return it }
        synchronized(leafLock) {
            leafCache[cleanHost]?.let { return it }
            val now = System.currentTimeMillis()
            val notBefore = Date(now - 24L * 60L * 60L * 1000L)
            val notAfter = Date(now + 365L * 24L * 60L * 60L * 1000L)
            val serial = nextPositiveSerial()
            val issuer = X500Name.getInstance(caCert.subjectX500Principal.encoded)
            val subject = X500NameBuilder(BCStyle.INSTANCE)
                .addRDN(BCStyle.CN, cleanHost)
                .addRDN(BCStyle.O, "BigEye Proxy")
                .build()

            val builder = JcaX509v3CertificateBuilder(
                issuer,
                serial,
                notBefore,
                notAfter,
                subject,
                leafKeyPair.public,
            )

            val extUtils = JcaX509ExtensionUtils()
            builder.addExtension(
                Extension.subjectKeyIdentifier,
                false,
                extUtils.createSubjectKeyIdentifier(leafKeyPair.public),
            )
            builder.addExtension(
                Extension.authorityKeyIdentifier,
                false,
                extUtils.createAuthorityKeyIdentifier(caCert),
            )
            builder.addExtension(Extension.basicConstraints, false, BasicConstraints(false))
            builder.addExtension(
                Extension.keyUsage,
                true,
                KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyEncipherment),
            )
            builder.addExtension(
                Extension.extendedKeyUsage,
                false,
                ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth),
            )

            val san = if (isIpLiteral(cleanHost)) {
                GeneralNames(GeneralName(GeneralName.iPAddress, cleanHost))
            } else {
                val names = mutableListOf(GeneralName(GeneralName.dNSName, cleanHost))
                if (!cleanHost.startsWith("*.") && cleanHost.count { it == '.' } >= 1) {
                    names.add(GeneralName(GeneralName.dNSName, "*.$cleanHost"))
                }
                GeneralNames(names.toTypedArray())
            }
            builder.addExtension(Extension.subjectAlternativeName, false, san)

            val signer = JcaContentSignerBuilder("SHA256withRSA")
                .setProvider(bcProvider())
                .build(caPrivateKey)
            val holder = builder.build(signer)
            val cert = JcaX509CertificateConverter()
                .setProvider(bcProvider())
                .getCertificate(holder)

            val entry = leafKeyPair.private to arrayOf(cert, caCert)
            leafCache[cleanHost] = entry
            return entry
        }
    }

    companion object {
        private val secureRandom = SecureRandom()
        private val bcProviderInstance: BouncyCastleProvider by lazy { BouncyCastleProvider() }

        private fun bcProvider(): BouncyCastleProvider = bcProviderInstance

        private fun nextPositiveSerial(): BigInteger {
            // Strictly positive 128-bit ASN.1 serial number (>= 1)
            return BigInteger(127, secureRandom).add(BigInteger.ONE)
        }

        internal fun sanitizeHostForCert(host: String): String {
            val cleaned = host.trim()
                .lowercase()
                .filter { it.code >= 0x20 && it != '\u007f' }
                .take(253)
            return cleaned.ifBlank { "localhost" }
        }

        fun generateRootCa(commonName: String = "BigEye Root CA"): Pair<String, String> {
            val kp = generateRsaKeyPair(2048)
            val now = System.currentTimeMillis()
            val notBefore = Date(now - 24L * 60L * 60L * 1000L)
            val notAfter = Date(now + 10L * 365L * 24L * 60L * 60L * 1000L)
            val serial = nextPositiveSerial()
            val safeCn = commonName.trim().filter { it.code >= 0x20 && it != '\u007f' }.ifBlank { "BigEye Root CA" }
            val subject = X500NameBuilder(BCStyle.INSTANCE)
                .addRDN(BCStyle.CN, safeCn)
                .addRDN(BCStyle.O, "BigEye Security")
                .addRDN(BCStyle.OU, "Root Inspection")
                .build()

            val builder = JcaX509v3CertificateBuilder(
                subject,
                serial,
                notBefore,
                notAfter,
                subject,
                kp.public,
            )
            val extUtils = JcaX509ExtensionUtils()
            builder.addExtension(
                Extension.subjectKeyIdentifier,
                false,
                extUtils.createSubjectKeyIdentifier(kp.public),
            )
            builder.addExtension(
                Extension.authorityKeyIdentifier,
                false,
                extUtils.createAuthorityKeyIdentifier(kp.public),
            )
            builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
            builder.addExtension(
                Extension.keyUsage,
                true,
                KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign or KeyUsage.digitalSignature),
            )

            val signer = JcaContentSignerBuilder("SHA256withRSA")
                .setProvider(bcProvider())
                .build(kp.private)
            val cert = JcaX509CertificateConverter()
                .setProvider(bcProvider())
                .getCertificate(builder.build(signer))

            return toPem(cert) to toPem(kp.private)
        }

        fun fromPem(certPem: String, keyPem: String): DynamicCertManager {
            val cf = CertificateFactory.getInstance("X.509")
            val cert = cf.generateCertificate(ByteArrayInputStream(certPem.toByteArray())) as X509Certificate
            val converter = JcaPEMKeyConverter().setProvider(bcProvider())
            val parsed = PEMParser(StringReader(keyPem)).use { it.readObject() }
            val privateKey = when (parsed) {
                is PEMKeyPair -> converter.getKeyPair(parsed).private
                is org.bouncycastle.asn1.pkcs.PrivateKeyInfo -> converter.getPrivateKey(parsed)
                else -> error("Unsupported CA private key format")
            }
            return DynamicCertManager(cert, privateKey)
        }

        fun computeAndroidCaFilename(certPem: String): String {
            val cf = CertificateFactory.getInstance("X.509")
            val cert = cf.generateCertificate(ByteArrayInputStream(certPem.toByteArray())) as X509Certificate
            val encodedSubject = cert.subjectX500Principal.encoded
            // Android / Conscrypt uses OpenSSL X509_NAME_hash_old (MD5 first 4 bytes little-endian)
            val md5 = MessageDigest.getInstance("MD5").digest(encodedSubject)
            val hashInt = ByteBuffer.wrap(md5, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            return String.format("%08x.0", hashInt)
        }

        private fun generateRsaKeyPair(bits: Int): KeyPair {
            val gen = KeyPairGenerator.getInstance("RSA")
            gen.initialize(bits, secureRandom)
            return gen.generateKeyPair()
        }

        private fun toPem(obj: Any): String {
            val sw = StringWriter()
            JcaPEMWriter(sw).use { it.writeObject(obj) }
            return sw.toString()
        }

        private fun isIpLiteral(host: String): Boolean {
            if (host.contains(":")) return true
            val parts = host.split('.')
            return parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
        }

        /**
         * Strictly validates that the certificate chain starts at a valid non-CA leaf certificate
         * (index 0) and cryptographically chains up to [caCert], verifying signatures, validity
         * windows, intermediate CA constraints, and optional hostname SAN/CN matching.
         *
         * Rejects forged chains that merely append [caCert] onto an untrusted leaf.
         */
        fun isChainSignedByCa(
            chain: List<X509Certificate>,
            caCert: X509Certificate?,
            expectedHost: String? = null,
            now: Date = Date(),
        ): Boolean {
            if (caCert == null || chain.isEmpty()) return false

            val caValid = runCatching {
                caCert.checkValidity(now)
                caCert.basicConstraints >= 0
            }.getOrDefault(false)
            if (!caValid) return false

            val leaf = chain[0]
            // Leaf MUST be in position 0 and MUST NOT itself be a CA certificate
            if (leaf.encoded.contentEquals(caCert.encoded)) return false
            if (leaf.basicConstraints >= 0) return false

            // Leaf validity check
            val leafDateValid = runCatching {
                leaf.checkValidity(now)
                true
            }.getOrDefault(false)
            if (!leafDateValid) return false

            // Optional hostname check (SAN dNSName / iPAddress or CN fallback)
            if (!expectedHost.isNullOrBlank() && !matchesHostname(leaf, expectedHost)) {
                return false
            }

            // Walk the cryptographic signature path strictly from leaf (index 0) up to caCert
            var current = leaf
            val visited = HashSet<String>()
            for (depth in 0 until chain.size) {
                val fp = current.serialNumber.toString() + ":" + current.subjectX500Principal.name
                if (!visited.add(fp)) return false

                // Direct check: is `current` directly signed by our trusted BigEye CA?
                if (current.issuerX500Principal == caCert.subjectX500Principal) {
                    val verifiedByCa = runCatching {
                        current.verify(caCert.publicKey)
                        true
                    }.getOrDefault(false)
                    if (verifiedByCa) return true
                }

                // Otherwise, step up to the next certificate in the chain (must be a valid CA)
                val next = chain.getOrNull(depth + 1) ?: return false
                if (next.encoded.contentEquals(caCert.encoded)) {
                    // Already checked direct signature by caCert above; if that failed, chain is forged!
                    return false
                }
                val nextValidIntermediate = runCatching {
                    next.checkValidity(now)
                    next.basicConstraints >= 0 &&
                        current.issuerX500Principal == next.subjectX500Principal &&
                        run {
                            current.verify(next.publicKey)
                            true
                        }
                }.getOrDefault(false)
                if (!nextValidIntermediate) return false
                current = next
            }
            return false
        }

        fun matchesHostname(cert: X509Certificate, host: String): Boolean {
            val cleanHost = host.trim().lowercase().trimEnd('.')
            if (cleanHost.isEmpty()) return false
            val isIp = isIpLiteral(cleanHost)

            val sans = runCatching { cert.subjectAlternativeNames }.getOrNull()
            if (sans != null && sans.isNotEmpty()) {
                for (entry in sans) {
                    if (entry.size < 2) continue
                    val type = entry[0] as? Int ?: continue
                    val value = (entry[1] as? String)?.trim()?.lowercase()?.trimEnd('.') ?: continue
                    if (isIp && type == 7 && value == cleanHost) return true
                    if (!isIp && type == 2 && matchDnsPattern(value, cleanHost)) return true
                }
                return false
            }

            // RFC 2818 fallback to Subject CN only when no SAN extension is present
            val cn = runCatching {
                val x500 = X500Name.getInstance(cert.subjectX500Principal.encoded)
                val rdns = x500.getRDNs(org.bouncycastle.asn1.x500.style.BCStyle.CN)
                rdns.firstOrNull()?.first?.value?.toString()?.trim()?.lowercase()?.trimEnd('.')
            }.getOrNull() ?: return false
            return if (isIp) cn == cleanHost else matchDnsPattern(cn, cleanHost)
        }

        private fun matchDnsPattern(pattern: String, host: String): Boolean {
            if (pattern == host) return true
            if (!pattern.startsWith("*.")) return false
            val suffix = pattern.substring(1) // ".example.com"
            if (!host.endsWith(suffix)) return false
            val prefix = host.removeSuffix(suffix)
            // Single-label wildcard only (RFC 6125): no dots in matched prefix
            return prefix.isNotEmpty() && !prefix.contains('.')
        }
    }
}
