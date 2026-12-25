package com.example

import com.example.daemon.BigEyeRootDaemon
import com.example.daemon.DnsRelayServer
import com.example.daemon.DynamicCertManager
import com.example.daemon.MitmRuleEngine
import com.example.root.IptablesController
import com.example.root.SystemCaManager
import com.example.ui.common.formatHarUtcTimestamp
import com.example.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.Security
import java.util.TimeZone

class SecurityAndReliabilityAuditTest {

    @Test
    fun `daemon peer uid auth fails closed when allowedUid is unset`() {
        assertFalse(BigEyeRootDaemon.isPeerUidAuthorized(peerUid = 10123, allowedUid = -1))
        assertFalse(BigEyeRootDaemon.isPeerUidAuthorized(peerUid = 10123, allowedUid = 0))
        assertFalse(BigEyeRootDaemon.isPeerUidAuthorized(peerUid = -1, allowedUid = 10123))
        assertFalse(BigEyeRootDaemon.isPeerUidAuthorized(peerUid = 10999, allowedUid = 10123))
        assertTrue(BigEyeRootDaemon.isPeerUidAuthorized(peerUid = 10123, allowedUid = 10123))
        assertTrue(BigEyeRootDaemon.isPeerUidAuthorized(peerUid = 0, allowedUid = -1))
        assertTrue(BigEyeRootDaemon.isPeerUidAuthorized(peerUid = 0, allowedUid = 10123))
    }

    @Test
    fun `daemon pcap path enforces BigEye private directory containment`() {
        assertTrue(BigEyeRootDaemon.isSafePcapPath("/data/user/0/com.bigeye.app/cache/bigeye_live.pcapng"))
        assertTrue(BigEyeRootDaemon.isSafePcapPath("/data/data/com.bigeye.app/files/capture.pcap"))
        assertFalse(BigEyeRootDaemon.isSafePcapPath("/data/local/tmp/evil.pcap"))
        assertFalse(BigEyeRootDaemon.isSafePcapPath("/data/user/0/com.bigeye.app/cache/../../system/x.pcap"))
        assertFalse(BigEyeRootDaemon.isSafePcapPath("/data/user/0/com.bigeye.app/cache/not_a_pcap.sh"))
        assertFalse(BigEyeRootDaemon.isSafePcapPath("/data/user/0/com.other.app/cache/a.pcap"))
        assertFalse(BigEyeRootDaemon.isSafePcapPath(""))
    }

    @Test
    fun `system CA install script uses root-only staging dir and validates hashName`() {
        val script = SystemCaManager.buildInstallScript(
            sourcePath = "/data/user/0/com.bigeye.app/files/ca/1a2b3c4d.0",
            hashName = "1a2b3c4d.0",
            installBootScript = true,
        )
        assertTrue(script.contains("/data/adb/bigeye/ca_stage_"))
        assertTrue(script.contains("chmod 0700"))
        assertFalse(script.contains("/data/local/tmp/bigeye_ca_stage"))
        assertTrue(script.contains("SRC='/data/user/0/com.bigeye.app/files/ca/1a2b3c4d.0'"))

        val injectedRejected = runCatching {
            SystemCaManager.buildInstallScript(
                sourcePath = "/data/user/0/com.bigeye.app/files/ca/a.0",
                hashName = "1a2b3c4d.0; id",
                installBootScript = false,
            )
        }.isFailure
        assertTrue("Shell injection in hashName must be rejected", injectedRejected)
    }

    @Test
    fun `safe boot script rejects invalid package name and single-quotes CA paths`() {
        val rejected = runCatching {
            IptablesController.buildSafeBootScript(
                packageName = "com.bigeye.app; rm -rf /",
                appUid = 10100,
                proxyPort = 18888,
                dnsPort = 18853,
                caCertPath = "/data/user/0/com.bigeye.app/files/ca/bigeye_ca.crt",
                caKeyPath = "/data/user/0/com.bigeye.app/files/ca/bigeye_ca.key",
                globalCaptureAll = false,
                interceptDnsForAll = true,
                policies = emptyList(),
                domainRules = emptyList(),
            )
        }.isFailure
        assertTrue("Malicious packageName must be rejected", rejected)

        val okScript = IptablesController.buildSafeBootScript(
            packageName = "com.bigeye.app",
            appUid = 10100,
            proxyPort = 18888,
            dnsPort = 18853,
            caCertPath = "/data/user/0/com.bigeye.app/files/ca/bigeye_ca.crt",
            caKeyPath = "/data/user/0/com.bigeye.app/files/ca/bigeye_ca.key",
            globalCaptureAll = false,
            interceptDnsForAll = true,
            policies = emptyList(),
            domainRules = emptyList(),
        )
        assertTrue(okScript.contains("--ca-cert-file='/data/user/0/com.bigeye.app/files/ca/bigeye_ca.crt'"))
        assertTrue(okScript.contains("--ca-key-file='/data/user/0/com.bigeye.app/files/ca/bigeye_ca.key'"))
    }

    @Test
    fun `dynamic cert manager handles hostile SNI safely without hijacking JCA slot 1`() {
        val (caPem, keyPem) = DynamicCertManager.generateRootCa("BigEye Test CA")
        val mgr = DynamicCertManager.fromPem(caPem, keyPem)

        val (_, chain) = mgr.getOrCreateLeaf("evil.example,O=InjectedOrg,CN=bank.com")
        val leaf = chain[0]
        assertTrue("Serial must be strictly positive", leaf.serialNumber > BigInteger.ZERO)
        assertTrue("Leaf must still verify against BigEye CA", DynamicCertManager.isChainSignedByCa(chain.toList(), mgr.caCert))

        val firstProvider = Security.getProviders().firstOrNull()
        assertFalse(
            "BouncyCastle must not be inserted into JCA provider slot 1",
            firstProvider?.javaClass?.name == "org.bouncycastle.jce.provider.BouncyCastleProvider",
        )
    }

    @Test
    fun `har timestamp always formats in UTC regardless of device timezone`() {
        val prevTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Karachi"))
            assertEquals("1970-01-01T00:00:00.000Z", formatHarUtcTimestamp(0L))
            assertEquals("2026-01-02T03:04:05.678Z", formatHarUtcTimestamp(1767323045678L))
        } finally {
            TimeZone.setDefault(prevTz)
        }
    }

    @Test
    fun `dns nxdomain truncates trailing EDNS0 OPT additional bytes`() {
        // Minimal DNS query for "a.co" (12-byte header + 6-byte name + 4-byte qtype/qclass = 22 bytes)
        // plus an 11-byte EDNS0 OPT record in additional section (ARCOUNT = 1) -> total 33 bytes
        val queryWithEdns0 = byteArrayOf(
            0x12, 0x34, // ID
            0x01, 0x00, // Flags (RD)
            0x00, 0x01, // QDCOUNT = 1
            0x00, 0x00, // ANCOUNT = 0
            0x00, 0x00, // NSCOUNT = 0
            0x00, 0x01, // ARCOUNT = 1
            0x01, 'a'.code.toByte(), 0x02, 'c'.code.toByte(), 'o'.code.toByte(), 0x00, // "a.co"
            0x00, 0x01, // QTYPE = A
            0x00, 0x01, // QCLASS = IN
            // EDNS0 OPT pseudo-record (11 bytes)
            0x00, 0x00, 0x29, 0x10, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        )
        val resp = DnsRelayServer.companionBuildNxDomain(queryWithEdns0)
        assertNotNull(resp)
        assertEquals(22, resp!!.size)
        assertEquals(0, resp[10].toInt() and 0xFF)
        assertEquals(0, resp[11].toInt() and 0xFF)
        // RCODE = 3 (NXDOMAIN), QR = 1
        assertEquals(0x80, resp[2].toInt() and 0x80)
        assertEquals(0x03, resp[3].toInt() and 0x0F)
    }

    @Test
    fun `mitm rule engine linear wildcard matcher handles complex patterns fast`() {
        val engine = MitmRuleEngine(Json) {}
        assertTrue(engine.wildcardMatch("*", "anything.example.com"))
        assertTrue(engine.wildcardMatch("*.example.com", "API.EXAMPLE.COM"))
        assertFalse(engine.wildcardMatch("*.example.com", "example.com"))
        assertTrue(engine.wildcardMatch("/api/*/users/*", "/api/v2/users/42"))
        assertFalse(engine.wildcardMatch("/api/*/users/*", "/api/v2/posts/42"))
        // Adversarial multi-star pattern must finish in microseconds (no ReDoS)
        val hostileInput = "a".repeat(500) + "b"
        assertFalse(engine.wildcardMatch("*a*a*a*a*a*a*a*a*c", hostileInput))
    }

    @Test
    fun `runSuspendCatching rethrows CancellationException and catches normal exceptions`() {
        var rethrown = false
        try {
            runSuspendCatching { throw CancellationException("cancelled") }
        } catch (_: CancellationException) {
            rethrown = true
        }
        assertTrue("CancellationException must be rethrown", rethrown)

        val failed = runSuspendCatching { throw IllegalStateException("boom") }
        assertTrue(failed.isFailure)
        assertEquals("boom", failed.exceptionOrNull()?.message)
    }
}
