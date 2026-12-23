package com.example.root

import android.content.Context
import android.os.Build
import com.example.daemon.DynamicCertManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

data class CaStatus(
    val certGenerated: Boolean = false,
    val hashFilename: String = "",
    val installedInApex: Boolean = false,
    val installedInSystem: Boolean = false,
    val bootScriptInstalled: Boolean = false,
    val androidApi: Int = Build.VERSION.SDK_INT,
    val lastMessage: String = "",
)

class SystemCaManager(
    private val context: Context,
    private val rootShell: RootShellController,
) {
    private val caDir = File(context.filesDir, "ca").apply { mkdirs() }
    private val certFile = File(caDir, "bigeye_ca.crt")
    private val keyFile = File(caDir, "bigeye_ca.key")

    private val _caStatus = MutableStateFlow(CaStatus())
    val caStatus: StateFlow<CaStatus> = _caStatus.asStateFlow()

    suspend fun ensureRootCa(): Pair<String, String> = withContext(Dispatchers.IO) {
        if (!certFile.exists() || !keyFile.exists() || certFile.readText().isBlank()) {
            val (certPem, keyPem) = DynamicCertManager.generateRootCa()
            certFile.writeText(certPem)
            keyFile.writeText(keyPem)
        }
        certFile.readText() to keyFile.readText()
    }

    suspend fun regenerateRootCa(): Pair<String, String> = withContext(Dispatchers.IO) {
        val (certPem, keyPem) = DynamicCertManager.generateRootCa()
        certFile.writeText(certPem)
        keyFile.writeText(keyPem)
        refreshStatus("Generated fresh BigEye Root CA")
        certPem to keyPem
    }

    suspend fun refreshStatus(message: String = ""): CaStatus = withContext(Dispatchers.IO) {
        val (certPem, _) = ensureRootCa()
        val hashName = DynamicCertManager.computeAndroidCaFilename(certPem)
        val probeCmd = """
            APEX=0; SYS=0; BOOT=0
            [ -f /apex/com.android.conscrypt/cacerts/$hashName ] && APEX=1
            [ -f /system/etc/security/cacerts/$hashName ] && SYS=1
            [ -f /data/adb/service.d/bigeye_ca.sh ] && BOOT=1
            echo "${'$'}APEX|${'$'}SYS|${'$'}BOOT"
        """.trimIndent()
        val res = rootShell.runRoot(probeCmd, bulk = true)
        val parts = res.stdout.trim().split('|')
        val status = CaStatus(
            certGenerated = true,
            hashFilename = hashName,
            installedInApex = parts.getOrNull(0) == "1",
            installedInSystem = parts.getOrNull(1) == "1",
            bootScriptInstalled = parts.getOrNull(2) == "1",
            androidApi = Build.VERSION.SDK_INT,
            lastMessage = message,
        )
        _caStatus.value = status
        status
    }

    suspend fun installToSystemTrustStore(installBootScript: Boolean): Result<CaStatus> = withContext(Dispatchers.IO) {
        val (certPem, _) = ensureRootCa()
        val hashName = DynamicCertManager.computeAndroidCaFilename(certPem)
        val stagedCert = File(caDir, hashName).apply { writeText(certPem) }

        val script = buildInstallScript(stagedCert.absolutePath, hashName, installBootScript)
        val res = rootShell.runRoot(script, bulk = true)
        if (!res.isSuccess) {
            val st = refreshStatus("Install error: ${res.stderr}")
            return@withContext Result.failure(IllegalStateException(st.lastMessage))
        }
        val st = refreshStatus("Installed $hashName into trust store")
        Result.success(st)
    }

    suspend fun removeFromSystemTrustStore(): Result<CaStatus> = withContext(Dispatchers.IO) {
        val (certPem, _) = ensureRootCa()
        val hashName = DynamicCertManager.computeAndroidCaFilename(certPem)
        val script = """
            rm -f /data/adb/service.d/bigeye_ca.sh 2>/dev/null || true
            rm -rf /data/local/tmp/bigeye_cacerts 2>/dev/null || true
            if mount | grep -q "/apex/com.android.conscrypt/cacerts"; then
                umount -l /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                for PID in ${'$'}(pidof zygote zygote64 2>/dev/null); do
                    nsenter --mount=/proc/${'$'}PID/ns/mnt -- umount -l /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                done
            fi
            if mount | grep -q "/system/etc/security/cacerts"; then
                umount -l /system/etc/security/cacerts 2>/dev/null || true
            fi
            rm -f /system/etc/security/cacerts/$hashName 2>/dev/null || true
        """.trimIndent()
        rootShell.runRoot(script, bulk = true)
        val st = refreshStatus("Unmounted / removed BigEye System CA")
        Result.success(st)
    }

    private fun buildInstallScript(sourcePath: String, hashName: String, installBootScript: Boolean): String {
        val coreScript = """
            set -e
            SRC="$sourcePath"
            TMP_APEX="/data/local/tmp/bigeye_cacerts"
            rm -rf "${'$'}TMP_APEX"
            mkdir -p "${'$'}TMP_APEX"

            if [ -d /apex/com.android.conscrypt/cacerts ]; then
                mount -t tmpfs tmpfs "${'$'}TMP_APEX"
                cp -f /apex/com.android.conscrypt/cacerts/* "${'$'}TMP_APEX/" 2>/dev/null || true
                cp -f "${'$'}SRC" "${'$'}TMP_APEX/$hashName"
                chown root:root "${'$'}TMP_APEX"/*
                chmod 0644 "${'$'}TMP_APEX"/*
                chcon -R u:object_r:system_security_cacerts_file:s0 "${'$'}TMP_APEX" 2>/dev/null || true

                mount --bind "${'$'}TMP_APEX" /apex/com.android.conscrypt/cacerts
                for PID in ${'$'}(pidof zygote zygote64 2>/dev/null); do
                    nsenter --mount=/proc/${'$'}PID/ns/mnt -- mount --bind "${'$'}TMP_APEX" /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                done
                for PID in ${'$'}(ps -e -o pid= -o uid= | awk '${'$'}2 >= 10000 {print ${'$'}1}'); do
                    nsenter --mount=/proc/${'$'}PID/ns/mnt -- mount --bind "${'$'}TMP_APEX" /apex/com.android.conscrypt/cacerts 2>/dev/null || true
                done
            fi

            if [ -d /system/etc/security/cacerts ]; then
                TMP_SYS="/data/local/tmp/bigeye_syscacerts"
                rm -rf "${'$'}TMP_SYS"
                mkdir -p "${'$'}TMP_SYS"
                mount -t tmpfs tmpfs "${'$'}TMP_SYS"
                cp -f /system/etc/security/cacerts/* "${'$'}TMP_SYS/" 2>/dev/null || true
                cp -f "${'$'}SRC" "${'$'}TMP_SYS/$hashName"
                chown root:root "${'$'}TMP_SYS"/*
                chmod 0644 "${'$'}TMP_SYS"/*
                chcon -R u:object_r:system_file:s0 "${'$'}TMP_SYS" 2>/dev/null || true
                mount --bind "${'$'}TMP_SYS" /system/etc/security/cacerts 2>/dev/null || true
            fi
        """.trimIndent()

        if (!installBootScript) return coreScript
        return """
            $coreScript
            mkdir -p /data/adb/service.d 2>/dev/null || true
            if [ -d /data/adb/service.d ]; then
                mkdir -p /data/adb/bigeye
                cp -f "$sourcePath" "/data/adb/bigeye/$hashName"
                chmod 0644 "/data/adb/bigeye/$hashName"
                cat << 'EOF' > /data/adb/service.d/bigeye_ca.sh
#!/system/bin/sh
sleep 15
SRC="/data/adb/bigeye/$hashName"
[ -f "${'$'}SRC" ] || exit 0
TMP="/data/local/tmp/bigeye_cacerts"
rm -rf "${'$'}TMP" && mkdir -p "${'$'}TMP"
if [ -d /apex/com.android.conscrypt/cacerts ]; then
  mount -t tmpfs tmpfs "${'$'}TMP"
  cp -f /apex/com.android.conscrypt/cacerts/* "${'$'}TMP/" 2>/dev/null || true
  cp -f "${'$'}SRC" "${'$'}TMP/$hashName"
  chmod 0644 "${'$'}TMP"/*
  chcon -R u:object_r:system_security_cacerts_file:s0 "${'$'}TMP" 2>/dev/null || true
  mount --bind "${'$'}TMP" /apex/com.android.conscrypt/cacerts
  for PID in ${'$'}(pidof zygote zygote64 2>/dev/null); do
    nsenter --mount=/proc/${'$'}PID/ns/mnt -- mount --bind "${'$'}TMP" /apex/com.android.conscrypt/cacerts 2>/dev/null || true
  done
fi
EOF
                chmod 0755 /data/adb/service.d/bigeye_ca.sh
            fi
        """.trimIndent()
    }
}
