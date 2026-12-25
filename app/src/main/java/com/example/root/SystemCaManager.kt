package com.example.root

import android.content.Context
import android.os.Build
import com.example.daemon.DynamicCertManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

data class CaStatus(
    val certGenerated: Boolean = false,
    val hashFilename: String = "",
    val browserHashFilename: String = "",
    val caSha256Fingerprint: String = "",
    val installedInApex: Boolean = false,
    val installedInSystem: Boolean = false,
    val installedInUserStore: Boolean = false,
    val trustedInZygote: Boolean = false,
    val trustedInAppTrustStore: Boolean = false,
    val bootScriptInstalled: Boolean = false,
    val androidApi: Int = Build.VERSION.SDK_INT,
    val lastMessage: String = "",
    val lastError: String? = null,
) {
    val isReadyForMitm: Boolean
        get() = (installedInApex || installedInSystem) && (trustedInZygote || trustedInAppTrustStore)
}

class SystemCaManager(
    private val context: Context,
    private val rootShell: RootShellController,
) {
    private val caDir = File(context.filesDir, "ca").apply { mkdirs() }
    val certFile = File(caDir, "bigeye_ca.crt")
    val keyFile = File(caDir, "bigeye_ca.key")
    val browserCertFile = File(caDir, "bigeye_browser_ca.crt")
    val browserKeyFile = File(caDir, "bigeye_browser_ca.key")

    private val _caStatus = MutableStateFlow(CaStatus())
    val caStatus: StateFlow<CaStatus> = _caStatus.asStateFlow()

    private fun enforceKeyPermissions(file: File) {
        if (file.exists()) {
            // Strict owner-only 0600 permissions for CA private keys
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setExecutable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }
    }

    suspend fun ensureRootCa(): Pair<String, String> = withContext(Dispatchers.IO) {
        if (!certFile.exists() || !keyFile.exists() || certFile.readText().isBlank()) {
            val (certPem, keyPem) = DynamicCertManager.generateRootCa(SYSTEM_CA_COMMON_NAME)
            certFile.writeText(certPem)
            keyFile.writeText(keyPem)
        }
        enforceKeyPermissions(keyFile)
        val certPem = certFile.readText()
        val keyPem = keyFile.readText()
        if (!_caStatus.value.certGenerated || _caStatus.value.hashFilename.isBlank()) {
            val hashName = DynamicCertManager.computeAndroidCaFilename(certPem)
            val fp = computeSha256Fingerprint(certPem)
            _caStatus.value = _caStatus.value.copy(
                certGenerated = true,
                hashFilename = hashName,
                caSha256Fingerprint = fp,
            )
        }
        certPem to keyPem
    }

    /**
     * Separate User-Only CA used exclusively for Chromium / browser HTTPS MITM.
     * Installed strictly into `/data/misc/user/<id>/cacerts-added` (NEVER into system cacerts)
     * so Chromium's `X509Util.isKnownRoot()` returns false and skips Certificate Transparency
     * and static HPKP checks on Google/HSTS domains.
     */
    suspend fun ensureBrowserUserCa(): Pair<String, String> = withContext(Dispatchers.IO) {
        if (!browserCertFile.exists() || !browserKeyFile.exists() || browserCertFile.readText().isBlank()) {
            val (certPem, keyPem) = DynamicCertManager.generateRootCa(BROWSER_CA_COMMON_NAME)
            browserCertFile.writeText(certPem)
            browserKeyFile.writeText(keyPem)
        }
        enforceKeyPermissions(browserKeyFile)
        val certPem = browserCertFile.readText()
        val keyPem = browserKeyFile.readText()
        val browserHash = DynamicCertManager.computeAndroidCaFilename(certPem)
        if (_caStatus.value.browserHashFilename != browserHash) {
            _caStatus.value = _caStatus.value.copy(browserHashFilename = browserHash)
        }
        certPem to keyPem
    }

    suspend fun regenerateRootCa(): Pair<String, String> = withContext(Dispatchers.IO) {
        val (certPem, keyPem) = DynamicCertManager.generateRootCa(SYSTEM_CA_COMMON_NAME)
        certFile.writeText(certPem)
        keyFile.writeText(keyPem)
        enforceKeyPermissions(keyFile)

        val (browserCertPem, browserKeyPem) = DynamicCertManager.generateRootCa(BROWSER_CA_COMMON_NAME)
        browserCertFile.writeText(browserCertPem)
        browserKeyFile.writeText(browserKeyPem)
        enforceKeyPermissions(browserKeyFile)

        refreshStatus("Generated fresh BigEye Root & Browser CAs")
        certPem to keyPem
    }

    suspend fun deleteRootCa(): Result<CaStatus> = withContext(Dispatchers.IO) {
        val hashName = _caStatus.value.hashFilename.ifBlank {
            if (certFile.exists()) DynamicCertManager.computeAndroidCaFilename(certFile.readText()) else "bigeye.0"
        }
        val browserHash = _caStatus.value.browserHashFilename.ifBlank {
            if (browserCertFile.exists()) DynamicCertManager.computeAndroidCaFilename(browserCertFile.readText()) else null
        }
        rootShell.runRoot(buildUninstallScript(hashName, browserHash), bulk = true)
        runCatching { certFile.delete() }
        runCatching { keyFile.delete() }
        runCatching { browserCertFile.delete() }
        runCatching { browserKeyFile.delete() }
        caDir.listFiles()?.filter { it.name.endsWith(".0") }?.forEach { runCatching { it.delete() } }
        val cleared = CaStatus(
            certGenerated = false,
            lastMessage = "Removed Root CA and deleted private keys",
        )
        _caStatus.value = cleared
        Result.success(cleared)
    }

    suspend fun refreshStatus(message: String = "", error: String? = null): CaStatus = withContext(Dispatchers.IO) {
        val (certPem, _) = ensureRootCa()
        val (browserCertPem, _) = ensureBrowserUserCa()
        val hashName = DynamicCertManager.computeAndroidCaFilename(certPem)
        val browserHashName = DynamicCertManager.computeAndroidCaFilename(browserCertPem)
        val fp = computeSha256Fingerprint(certPem)
        val trustedLocally = verifyCertInAndroidCaStore(certPem)

        val safeHash = requireValidHashName(hashName)
        val safeBrowserHash = requireValidHashName(browserHashName)

        val probeCmd = """
            APEX=0; SYS=0; ZYG=0; BOOT=0; USR=0
            [ -f /apex/com.android.conscrypt/cacerts/$safeHash ] && APEX=1
            [ -f /system/etc/security/cacerts/$safeHash ] && SYS=1
            [ -f /data/misc/user/0/cacerts-added/$safeBrowserHash ] && USR=1
            ZPID=${'$'}(pidof zygote64 2>/dev/null | awk '{print ${'$'}1}')
            [ -z "${'$'}ZPID" ] && ZPID=${'$'}(pidof zygote 2>/dev/null | awk '{print ${'$'}1}')
            if [ -n "${'$'}ZPID" ]; then
                if [ -d /apex/com.android.conscrypt/cacerts ]; then
                    nsenter --mount=/proc/${'$'}ZPID/ns/mnt -- test -f /apex/com.android.conscrypt/cacerts/$safeHash 2>/dev/null && ZYG=1
                else
                    nsenter --mount=/proc/${'$'}ZPID/ns/mnt -- test -f /system/etc/security/cacerts/$safeHash 2>/dev/null && ZYG=1
                fi
            fi
            [ -f /data/adb/service.d/bigeye_ca.sh ] && BOOT=1
            echo "${'$'}APEX|${'$'}SYS|${'$'}ZYG|${'$'}BOOT|${'$'}USR"
        """.trimIndent()

        val res = rootShell.runRoot(probeCmd, bulk = true)
        val parts = res.stdout.trim().split('|')
        val apex = parts.getOrNull(0) == "1"
        val sys = parts.getOrNull(1) == "1"
        val zygote = parts.getOrNull(2) == "1"
        val boot = parts.getOrNull(3) == "1"
        val userStore = parts.getOrNull(4) == "1"

        val status = CaStatus(
            certGenerated = true,
            hashFilename = hashName,
            browserHashFilename = browserHashName,
            caSha256Fingerprint = fp,
            installedInApex = apex,
            installedInSystem = sys,
            installedInUserStore = userStore,
            trustedInZygote = zygote,
            trustedInAppTrustStore = trustedLocally,
            bootScriptInstalled = boot,
            androidApi = Build.VERSION.SDK_INT,
            lastMessage = message,
            lastError = error,
        )
        _caStatus.value = status
        status
    }

    suspend fun installToSystemTrustStore(installBootScript: Boolean): Result<CaStatus> = withContext(Dispatchers.IO) {
        val (certPem, _) = ensureRootCa()
        val (browserCertPem, _) = ensureBrowserUserCa()
        val hashName = DynamicCertManager.computeAndroidCaFilename(certPem)
        val browserHashName = DynamicCertManager.computeAndroidCaFilename(browserCertPem)

        val stagedCert = File(caDir, hashName).apply {
            writeText(certPem)
            setReadable(true, false)
        }
        val stagedBrowserCert = File(caDir, browserHashName).apply {
            writeText(browserCertPem)
            setReadable(true, false)
        }

        val script = buildInstallScript(
            sourcePath = stagedCert.absolutePath,
            hashName = hashName,
            installBootScript = installBootScript,
            browserSourcePath = stagedBrowserCert.absolutePath,
            browserHashName = browserHashName,
        )
        val res = rootShell.runRoot(script, bulk = true)
        if (!res.isSuccess) {
            val errMsg = res.stderr.ifBlank { res.stdout }.ifBlank { "Root mount script exited with failure" }
            refreshStatus(message = "CA mount failed", error = errMsg)
            return@withContext Result.failure(IllegalStateException(errMsg))
        }

        val verified = refreshStatus()
        if (!verified.installedInApex && !verified.installedInSystem && !verified.installedInUserStore) {
            val errMsg = "Mount command completed, but $hashName is not visible in system or user trust store."
            refreshStatus(message = "Verification failed", error = errMsg)
            return@withContext Result.failure(IllegalStateException(errMsg))
        }

        val summary = buildString {
            append("Mounted $hashName")
            if (verified.installedInUserStore) {
                append(" + Browser User CA")
            }
            if (verified.trustedInZygote) {
                append(" • Verified in Zygote")
            } else {
                append(" • Restart open apps if needed")
            }
        }
        val finalStatus = refreshStatus(message = summary, error = null)
        Result.success(finalStatus)
    }

    suspend fun removeFromSystemTrustStore(): Result<CaStatus> = withContext(Dispatchers.IO) {
        val (certPem, _) = ensureRootCa()
        val hashName = DynamicCertManager.computeAndroidCaFilename(certPem)
        val browserHash = _caStatus.value.browserHashFilename.ifBlank {
            if (browserCertFile.exists()) DynamicCertManager.computeAndroidCaFilename(browserCertFile.readText()) else null
        }
        val res = rootShell.runRoot(buildUninstallScript(hashName, browserHash), bulk = true)
        val st = refreshStatus(
            message = "Unmounted / removed BigEye System & Browser CAs",
            error = if (res.isSuccess) null else res.stderr.ifBlank { null },
        )
        Result.success(st)
    }

    private fun verifyCertInAndroidCaStore(certPem: String): Boolean {
        return runCatching {
            val cf = CertificateFactory.getInstance("X.509")
            val targetCert = cf.generateCertificate(ByteArrayInputStream(certPem.toByteArray(Charsets.UTF_8))) as X509Certificate
            val targetDer = targetCert.encoded

            val ks = runCatching {
                KeyStore.getInstance("AndroidCAStore").apply { load(null) }
            }.getOrNull()
            if (ks != null) {
                val aliases = ks.aliases()
                while (aliases.hasMoreElements()) {
                    val cert = ks.getCertificate(aliases.nextElement()) as? X509Certificate ?: continue
                    if (cert.encoded.contentEquals(targetDer)) return true
                }
            }

            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            tmf.init(null as KeyStore?)
            val tm = tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull() ?: return false
            tm.acceptedIssuers.any { it.encoded.contentEquals(targetDer) }
        }.getOrDefault(false)
    }

    private fun computeSha256Fingerprint(certPem: String): String {
        return runCatching {
            val cf = CertificateFactory.getInstance("X.509")
            val cert = cf.generateCertificate(ByteArrayInputStream(certPem.toByteArray(Charsets.UTF_8))) as X509Certificate
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            digest.take(8).joinToString(":") { "%02X".format(it) }
        }.getOrDefault("")
    }

    companion object {
        const val SYSTEM_CA_COMMON_NAME = "BigEye Root CA"
        const val BROWSER_CA_COMMON_NAME = "BigEye Browser User CA"
        private val HASH_NAME_REGEX = Regex("^[0-9a-fA-F]{8}\\.[0-9]+$")

        internal fun requireValidHashName(hashName: String): String {
            val trimmed = hashName.trim()
            require(HASH_NAME_REGEX.matches(trimmed)) { "Invalid Android CA hash filename: $hashName" }
            return trimmed
        }

        internal fun shellSingleQuote(value: String): String {
            require(!value.contains('\u0000') && !value.contains('\n') && !value.contains('\r')) {
                "Invalid control characters in shell argument"
            }
            return "'" + value.replace("'", "'\"'\"'") + "'"
        }

        fun buildInstallScript(
            sourcePath: String,
            hashName: String,
            installBootScript: Boolean,
            browserSourcePath: String? = null,
            browserHashName: String? = null,
        ): String {
            val safeHash = requireValidHashName(hashName)
            val quotedSource = shellSingleQuote(sourcePath)
            val safeBrowserHash = browserHashName?.takeIf { it.isNotBlank() }?.let { requireValidHashName(it) }
            val quotedBrowserSource = browserSourcePath?.takeIf { it.isNotBlank() }?.let { shellSingleQuote(it) }

            val userCaInstallBlock = if (safeBrowserHash != null && quotedBrowserSource != null) {
                """
                BSRC=$quotedBrowserSource
                if [ -f "${'$'}BSRC" ]; then
                    mkdir -p /data/misc/user/0/cacerts-added 2>/dev/null || true
                    chown system:system /data/misc/user/0/cacerts-added 2>/dev/null || true
                    chmod 0755 /data/misc/user/0/cacerts-added 2>/dev/null || true
                    chcon u:object_r:misc_user_data_file:s0 /data/misc/user/0/cacerts-added 2>/dev/null || true
                    for UDIR in /data/misc/user/[0-9]*; do
                        [ -d "${'$'}UDIR" ] || continue
                        mkdir -p "${'$'}UDIR/cacerts-added" 2>/dev/null || continue
                        cp -f "${'$'}BSRC" "${'$'}UDIR/cacerts-added/$safeBrowserHash" 2>/dev/null || continue
                        chown system:system "${'$'}UDIR/cacerts-added/$safeBrowserHash" 2>/dev/null || true
                        chmod 0644 "${'$'}UDIR/cacerts-added/$safeBrowserHash" 2>/dev/null || true
                        restorecon -R "${'$'}UDIR/cacerts-added" 2>/dev/null || \
                            chcon -R u:object_r:misc_user_data_file:s0 "${'$'}UDIR/cacerts-added" 2>/dev/null || true
                    done
                    # Keep browser user CA out of system cacerts so Chromium isKnownRoot() stays false (skips CT)
                    rm -f "/system/etc/security/cacerts/$safeBrowserHash" 2>/dev/null || true
                fi
                """.trimIndent()
            } else {
                ""
            }

            val core = """
                SRC=$quotedSource
                if [ ! -f "${'$'}SRC" ]; then
                    echo "Missing source CA file: ${'$'}SRC" >&2
                    exit 1
                fi

                mkdir -p /data/adb/bigeye || exit 1
                chmod 0700 /data/adb/bigeye || true
                STAGE="/data/adb/bigeye/ca_stage_${'$'}${'$'}"
                rm -rf "${'$'}STAGE" 2>/dev/null || true
                mkdir -p "${'$'}STAGE" || exit 1
                chmod 0700 "${'$'}STAGE" || exit 1

                for P in /apex/com.android.conscrypt/cacerts /system/etc/security/cacerts; do
                    while mountpoint -q "${'$'}P" 2>/dev/null || grep -q " ${'$'}P " /proc/mounts 2>/dev/null; do
                        umount -l "${'$'}P" 2>/dev/null || break
                    done
                done

                if [ -d /apex/com.android.conscrypt/cacerts ]; then
                    cp -f /apex/com.android.conscrypt/cacerts/* "${'$'}STAGE/" 2>/dev/null || true
                elif [ -d /system/etc/security/cacerts ]; then
                    cp -f /system/etc/security/cacerts/* "${'$'}STAGE/" 2>/dev/null || true
                fi
                cp -f "${'$'}SRC" "${'$'}STAGE/$safeHash" || exit 1

                mkdir -p /system/etc/security/cacerts 2>/dev/null || true
                mount -t tmpfs tmpfs /system/etc/security/cacerts || exit 1
                cp -f "${'$'}STAGE"/* /system/etc/security/cacerts/ || exit 1
                rm -rf "${'$'}STAGE" 2>/dev/null || true

                chown root:shell /system/etc/security/cacerts 2>/dev/null || chown root:root /system/etc/security/cacerts 2>/dev/null || true
                chmod 0755 /system/etc/security/cacerts || true
                chown root:shell /system/etc/security/cacerts/* 2>/dev/null || chown root:root /system/etc/security/cacerts/* 2>/dev/null || true
                chmod 0644 /system/etc/security/cacerts/* || exit 1

                if [ -d /apex/com.android.conscrypt/cacerts ]; then
                    chcon -R u:object_r:system_security_cacerts_file:s0 /system/etc/security/cacerts 2>/dev/null || \
                        chcon -R u:object_r:system_file:s0 /system/etc/security/cacerts 2>/dev/null || true

                    mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts || exit 1

                    for ZPID in ${'$'}(pidof zygote zygote64 webview_zygote usap32 usap64 system_server 2>/dev/null); do
                        nsenter --mount=/proc/${'$'}ZPID/ns/mnt -- sh -c '
                            umount -l /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                            mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts
                        ' 2>/dev/null || true
                    done

                    for STATUS in /proc/[0-9]*/status; do
                        [ -r "${'$'}STATUS" ] || continue
                        APP_UID=${'$'}(awk '/^Uid:/ {print ${'$'}2; exit}' "${'$'}STATUS" 2>/dev/null)
                        if [ -n "${'$'}APP_UID" ] && [ "${'$'}APP_UID" -ge 10000 ] 2>/dev/null; then
                            APID="${'$'}{STATUS#/proc/}"
                            APID="${'$'}{APID%/status}"
                            nsenter --mount=/proc/${'$'}APID/ns/mnt -- sh -c '
                                umount -l /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                                mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts
                            ' 2>/dev/null || true
                        fi
                    done
                else
                    chcon -R u:object_r:system_file:s0 /system/etc/security/cacerts 2>/dev/null || true
                fi

                $userCaInstallBlock

                am broadcast -a android.security.action.TRUST_STORE_CHANGED 2>/dev/null || true
                am broadcast -a android.security.action.KEYCHAIN_CHANGED 2>/dev/null || true
            """.trimIndent()

            if (!installBootScript) return core

            val bootBrowserCopy = if (safeBrowserHash != null && quotedBrowserSource != null) {
                """
                cp -f $quotedBrowserSource "/data/adb/bigeye/$safeBrowserHash" 2>/dev/null || true
                chmod 0644 "/data/adb/bigeye/$safeBrowserHash" 2>/dev/null || true
                """.trimIndent()
            } else {
                ""
            }

            val bootBrowserInstall = if (safeBrowserHash != null) {
                """
                BSRC="/data/adb/bigeye/$safeBrowserHash"
                if [ -f "${'$'}BSRC" ]; then
                    mkdir -p /data/misc/user/0/cacerts-added 2>/dev/null || true
                    cp -f "${'$'}BSRC" "/data/misc/user/0/cacerts-added/$safeBrowserHash" 2>/dev/null || true
                    chown system:system "/data/misc/user/0/cacerts-added/$safeBrowserHash" 2>/dev/null || true
                    chmod 0644 "/data/misc/user/0/cacerts-added/$safeBrowserHash" 2>/dev/null || true
                    restorecon -R /data/misc/user/0/cacerts-added 2>/dev/null || \
                        chcon -R u:object_r:misc_user_data_file:s0 /data/misc/user/0/cacerts-added 2>/dev/null || true
                fi
                """.trimIndent()
            } else {
                ""
            }

            return """
                $core
                if [ -d /data/adb/service.d ] || mkdir -p /data/adb/service.d 2>/dev/null; then
                    mkdir -p /data/adb/bigeye
                    chmod 0700 /data/adb/bigeye || true
                    cp -f $quotedSource "/data/adb/bigeye/$safeHash"
                    chmod 0644 "/data/adb/bigeye/$safeHash"
                    $bootBrowserCopy
                    cat << 'EOF' > /data/adb/service.d/bigeye_ca.sh
#!/system/bin/sh
sleep 15
SRC="/data/adb/bigeye/$safeHash"
[ -f "${'$'}SRC" ] || exit 0
mkdir -p /data/adb/bigeye || exit 0
chmod 0700 /data/adb/bigeye 2>/dev/null || true
STAGE="/data/adb/bigeye/ca_stage_${'$'}${'$'}"
rm -rf "${'$'}STAGE" 2>/dev/null || true
mkdir -p "${'$'}STAGE" || exit 0
chmod 0700 "${'$'}STAGE" || exit 0
if [ -d /apex/com.android.conscrypt/cacerts ]; then
    cp -f /apex/com.android.conscrypt/cacerts/* "${'$'}STAGE/" 2>/dev/null || true
elif [ -d /system/etc/security/cacerts ]; then
    cp -f /system/etc/security/cacerts/* "${'$'}STAGE/" 2>/dev/null || true
fi
cp -f "${'$'}SRC" "${'$'}STAGE/$safeHash"
mount -t tmpfs tmpfs /system/etc/security/cacerts || exit 0
cp -f "${'$'}STAGE"/* /system/etc/security/cacerts/
rm -rf "${'$'}STAGE" 2>/dev/null || true
chown root:shell /system/etc/security/cacerts/* 2>/dev/null || true
chmod 0644 /system/etc/security/cacerts/*
if [ -d /apex/com.android.conscrypt/cacerts ]; then
    chcon -R u:object_r:system_security_cacerts_file:s0 /system/etc/security/cacerts 2>/dev/null || \
        chcon -R u:object_r:system_file:s0 /system/etc/security/cacerts 2>/dev/null || true
    mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts
    for ZPID in ${'$'}(pidof zygote zygote64 webview_zygote usap32 usap64 system_server 2>/dev/null); do
        nsenter --mount=/proc/${'$'}ZPID/ns/mnt -- mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts 2>/dev/null || true
    done
else
    chcon -R u:object_r:system_file:s0 /system/etc/security/cacerts 2>/dev/null || true
fi
$bootBrowserInstall
EOF
                    chmod 0755 /data/adb/service.d/bigeye_ca.sh
                fi
            """.trimIndent()
        }

        fun buildUninstallScript(hashName: String, browserHashName: String? = null): String {
            val safeHash = hashName.trim().takeIf { HASH_NAME_REGEX.matches(it) }
            val safeBrowserHash = browserHashName?.trim()?.takeIf { HASH_NAME_REGEX.matches(it) }
            val rmHashLine = if (safeHash != null) {
                """rm -f "/system/etc/security/cacerts/$safeHash" "/data/adb/bigeye/$safeHash" 2>/dev/null || true"""
            } else {
                ""
            }
            val rmBrowserLine = if (safeBrowserHash != null) {
                """rm -f /data/misc/user/*/cacerts-added/"$safeBrowserHash" "/data/adb/bigeye/$safeBrowserHash" 2>/dev/null || true"""
            } else {
                ""
            }
            return """
                rm -f /data/adb/service.d/bigeye_ca.sh 2>/dev/null || true
                rm -rf /data/adb/bigeye/ca_stage_* /data/local/tmp/bigeye_ca_stage /data/local/tmp/bigeye_cacerts /data/local/tmp/bigeye_syscacerts 2>/dev/null || true
                if [ -d /apex/com.android.conscrypt/cacerts ]; then
                    for ZPID in ${'$'}(pidof zygote zygote64 webview_zygote usap32 usap64 system_server 2>/dev/null); do
                        nsenter --mount=/proc/${'$'}ZPID/ns/mnt -- umount -l /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                    done
                    for STATUS in /proc/[0-9]*/status; do
                        [ -r "${'$'}STATUS" ] || continue
                        APP_UID=${'$'}(awk '/^Uid:/ {print ${'$'}2; exit}' "${'$'}STATUS" 2>/dev/null)
                        if [ -n "${'$'}APP_UID" ] && [ "${'$'}APP_UID" -ge 10000 ] 2>/dev/null; then
                            APID="${'$'}{STATUS#/proc/}"
                            APID="${'$'}{APID%/status}"
                            nsenter --mount=/proc/${'$'}APID/ns/mnt -- umount -l /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                        fi
                    done
                    umount -l /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                fi
                umount -l /system/etc/security/cacerts 2>/dev/null || true
                $rmHashLine
                $rmBrowserLine
                am broadcast -a android.security.action.TRUST_STORE_CHANGED 2>/dev/null || true
                am broadcast -a android.security.action.KEYCHAIN_CHANGED 2>/dev/null || true
            """.trimIndent()
        }
    }
}
