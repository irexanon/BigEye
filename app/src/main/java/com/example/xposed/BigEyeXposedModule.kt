package com.example.xposed

import android.net.Uri
import android.os.Process
import android.util.Log
import android.webkit.SslErrorHandler
import com.example.daemon.DynamicCertManager
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.ByteArrayInputStream
import java.io.File
import java.lang.reflect.Method
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.KeyManager
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Bundled LSPosed module (libxposed API 102) with strict safety invariants:
 * 1. In-memory per-app trust for BigEye's locally generated Root CA ONLY — never accepts
 *    arbitrary or invalid certificates.
 * 2. Certificate pinning bypass is OFF by default and enabled strictly per-package after an
 *    explicit warning dialog in BigEye. Even when enabled, connections still require either
 *    system trust or a cryptographically valid leaf chain signed by BigEye's CA.
 * 3. WebView SSL error hook ONLY proceeds when the leaf certificate cryptographically chains
 *    to BigEye's CA and matches the requested host.
 */
class BigEyeXposedModule : XposedModule() {

    private val installed = AtomicBoolean(false)

    override fun onPackageReady(param: PackageReadyParam) {
        val pkg = param.applicationInfo.packageName
        if (pkg == "com.bigeye.app" || pkg.startsWith("com.aistudio.bigeye") || Process.myUid() == Process.SYSTEM_UID) return
        if (!installed.compareAndSet(false, true)) return

        val prefs = runCatching { getRemotePreferences(XposedScopeMonitor.PREFS_GROUP) }.getOrNull()
        // SAFETY: Pinning bypass is strictly OFF by default.
        val bypassPinning = runCatching {
            prefs?.getBoolean("${XposedScopeMonitor.KEY_PREFIX}$pkg", DEFAULT_BYPASS_PINNING)
                ?: DEFAULT_BYPASS_PINNING
        }.getOrDefault(DEFAULT_BYPASS_PINNING)

        val bigeyeCa = runCatching {
            val pem = prefs?.getString(XposedScopeMonitor.KEY_CA_PEM, null)
            if (!pem.isNullOrBlank()) {
                val cf = CertificateFactory.getInstance("X.509")
                cf.generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8))) as? X509Certificate
            } else {
                null
            }
        }.getOrNull()

        if (bigeyeCa == null) {
            log(Log.INFO, TAG, "BigEye CA not synced; skipping TLS hooks in $pkg")
            return
        }

        val guardDir = File(param.applicationInfo.deviceProtectedDataDir, "bigeye_guard")
        if (!allowModuleStart(guardDir)) {
            log(Log.WARN, TAG, "StartGuard tripped in $pkg; skipping TLS hooks")
            return
        }

        val cl = param.classLoader
        var hookCount = 0
        hookCount += hookConscryptTrustManager(cl, bigeyeCa)
        hookCount += hookSslContextInit(cl, bigeyeCa)
        if (bypassPinning) {
            // Only disable app-level pinners (OkHttp CertificatePinner) when explicitly opted in;
            // chain validation still requires system trust or BigEye's CA.
            hookCount += hookOkHttpCertificatePinner(cl)
        }
        hookCount += hookWebViewClientSslError(cl, bigeyeCa)
        clearStartMarker(guardDir)
        log(
            Log.INFO,
            TAG,
            "BigEye LSPosed TLS ready in $pkg ($hookCount hooks, caLoaded=true, bypassPinning=$bypassPinning)",
        )
    }

    private fun hookConscryptTrustManager(
        cl: ClassLoader,
        bigeyeCa: X509Certificate,
    ): Int {
        var count = 0
        val cls = runCatching { Class.forName("com.android.org.conscrypt.TrustManagerImpl", false, cl) }.getOrNull()
            ?: return 0
        val methods = runCatching { HiddenApiBypass.getDeclaredMethods(cls).filterIsInstance<Method>() }
            .getOrElse { cls.declaredMethods.toList() }
        for (method in methods) {
            if (method.name == "checkTrustedRecursive") {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(CheckTrustedRecursiveHooker(bigeyeCa))
                count++
            } else if (method.name == "verifyChain") {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(VerifyChainHooker(bigeyeCa))
                count++
            }
        }
        return count
    }

    private fun hookSslContextInit(
        cl: ClassLoader,
        bigeyeCa: X509Certificate,
    ): Int {
        var count = 0
        val cls = runCatching { Class.forName("javax.net.ssl.SSLContext", false, cl) }.getOrNull() ?: return 0
        for (method in cls.declaredMethods) {
            if (method.name == "init" && method.parameterTypes.size == 3) {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(SslContextInitHooker(bigeyeCa))
                count++
            }
        }
        return count
    }

    private fun hookOkHttpCertificatePinner(cl: ClassLoader): Int {
        var count = 0
        val pinnerCls = runCatching { Class.forName("okhttp3.CertificatePinner", false, cl) }.getOrNull() ?: return 0
        for (method in pinnerCls.declaredMethods) {
            val params = method.parameterTypes
            val isCheckBySig = (method.name == "check" || method.name == "check\$okhttp") ||
                (params.size == 2 && params[0] == String::class.java && List::class.java.isAssignableFrom(params[1]))
            if (isCheckBySig) {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(NoOpVoidHooker())
                count++
            }
        }
        return count
    }

    private fun hookWebViewClientSslError(
        cl: ClassLoader,
        bigeyeCa: X509Certificate,
    ): Int {
        var count = 0
        val cls = runCatching { Class.forName("android.webkit.WebViewClient", false, cl) }.getOrNull() ?: return 0
        for (method in cls.declaredMethods) {
            if (method.name == "onReceivedSslError" && method.parameterTypes.size == 3) {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(WebViewSslProceedHooker(bigeyeCa))
                count++
            }
        }
        return count
    }

    private fun allowModuleStart(dir: File): Boolean {
        return runCatching {
            dir.mkdirs()
            val marker = File(dir, "starts.log")
            val now = System.currentTimeMillis()
            val recent = if (marker.exists()) {
                marker.readLines().mapNotNull { it.toLongOrNull() }.filter { now - it < 5 * 60_000L }
            } else {
                emptyList()
            }
            if (recent.size >= 3) {
                false
            } else {
                marker.writeText((recent + now).joinToString("\n"))
                true
            }
        }.getOrDefault(true)
    }

    private fun clearStartMarker(dir: File) {
        runCatching {
            val marker = File(dir, "starts.log")
            if (marker.exists()) {
                marker.delete()
            }
        }
    }

    private class CheckTrustedRecursiveHooker(
        private val bigeyeCa: X509Certificate,
    ) : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            @Suppress("UNCHECKED_CAST")
            val certs = (chain.args.firstOrNull() as? Array<out X509Certificate>)?.toList().orEmpty()
            val host = chain.args.getOrNull(3) as? String
            if (isChainSignedByBigEyeCa(certs, bigeyeCa, host)) {
                return ArrayList(certs)
            }
            // Fall through to real Android system TrustManager verification. Never blindly accept.
            return chain.proceed()
        }
    }

    private class VerifyChainHooker(
        private val bigeyeCa: X509Certificate,
    ) : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            @Suppress("UNCHECKED_CAST")
            val untrusted = chain.args.firstOrNull() as? List<X509Certificate>
            val host = chain.args.getOrNull(2) as? String
            if (untrusted != null && isChainSignedByBigEyeCa(untrusted, bigeyeCa, host)) {
                return untrusted
            }
            return chain.proceed()
        }
    }

    private class NoOpVoidHooker : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? = null
    }

    private class SslContextInitHooker(
        private val bigeyeCa: X509Certificate,
    ) : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val args = chain.args.toMutableList()
            if (args.size == 3) {
                val km = args[0] as? Array<KeyManager>
                @Suppress("UNCHECKED_CAST")
                val existingTms = args[1] as? Array<TrustManager>
                val sr = (args[2] as? SecureRandom) ?: SecureRandom()
                val baseTm = existingTms?.filterIsInstance<X509TrustManager>()?.firstOrNull()
                    ?: defaultSystemTrustManager()
                val safeTm = BigEyeCompositeTrustManager(baseTm, bigeyeCa)
                return chain.proceed(arrayOf(km, arrayOf<TrustManager>(safeTm), sr))
            }
            return chain.proceed()
        }
    }

    private class WebViewSslProceedHooker(
        private val bigeyeCa: X509Certificate,
    ) : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val handler = chain.args.getOrNull(1) as? SslErrorHandler
            if (handler != null) {
                val sslError = chain.args.getOrNull(2) as? android.net.http.SslError
                val leaf = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    sslError?.certificate?.x509Certificate
                } else {
                    null
                }
                val host = runCatching { sslError?.url?.let { Uri.parse(it).host } }.getOrNull()
                if (shouldProceedWebViewSslError(leaf, bigeyeCa, host)) {
                    handler.proceed()
                    return null
                }
            }
            // Untrusted or mismatched certificate — let the app's original WebViewClient reject it.
            return chain.proceed()
        }
    }

    internal class BigEyeCompositeTrustManager(
        private val systemTm: X509TrustManager?,
        private val bigeyeCa: X509Certificate?,
    ) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            systemTm?.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val list = chain?.toList().orEmpty()
            if (list.isEmpty()) {
                throw CertificateException("Empty server certificate chain")
            }
            // Accept if and only if strictly signed by BigEye's CA or trusted by system TrustManager.
            if (isChainSignedByBigEyeCa(list, bigeyeCa)) return
            if (systemTm != null) {
                systemTm.checkServerTrusted(chain, authType)
                return
            }
            throw CertificateException("Untrusted certificate chain")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> {
            val sys = systemTm?.acceptedIssuers.orEmpty().toList()
            return if (bigeyeCa != null) (sys + bigeyeCa).toTypedArray() else sys.toTypedArray()
        }
    }

    companion object {
        private const val TAG = "BigEyeXposed"
        const val DEFAULT_BYPASS_PINNING = XposedSecurityPolicy.DEFAULT_BYPASS_PINNING

        internal fun isChainSignedByBigEyeCa(
            chain: List<X509Certificate>,
            bigeyeCa: X509Certificate?,
            expectedHost: String? = null,
        ): Boolean = XposedSecurityPolicy.isChainSignedByBigEyeCa(chain, bigeyeCa, expectedHost)

        internal fun shouldProceedWebViewSslError(
            leaf: X509Certificate?,
            bigeyeCa: X509Certificate?,
            expectedHost: String?,
        ): Boolean = XposedSecurityPolicy.shouldProceedWebViewSslError(leaf, bigeyeCa, expectedHost)

        private fun defaultSystemTrustManager(): X509TrustManager? {
            return runCatching {
                val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                tmf.init(null as KeyStore?)
                tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            }.getOrNull()
        }
    }
}
