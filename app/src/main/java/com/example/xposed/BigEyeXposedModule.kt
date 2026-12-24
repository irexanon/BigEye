package com.example.xposed

import android.os.Process
import android.util.Log
import android.webkit.SslErrorHandler
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.ByteArrayInputStream
import java.io.File
import java.lang.reflect.Method
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.KeyManager
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Bundled LSPosed module (libxposed API 102) providing:
 * 1. Safe in-memory per-app Root CA trust (without touching /system or Conscrypt APEX mounts)
 *    by reading BigEye's exact CA PEM from RemotePreferences and verifying leaf chains against it.
 * 2. Optional per-app SSL pinning bypass controlled by `bypassPinningHint` and protected by StartGuard.
 */
class BigEyeXposedModule : XposedModule() {

    private val installed = AtomicBoolean(false)

    override fun onPackageReady(param: PackageReadyParam) {
        val pkg = param.applicationInfo.packageName
        if (pkg == "com.aistudio.bigeye.kqzmrx" || Process.myUid() == Process.SYSTEM_UID) return
        if (!installed.compareAndSet(false, true)) return

        val prefs = runCatching { getRemotePreferences(XposedScopeMonitor.PREFS_GROUP) }.getOrNull()
        val bypassPinning = runCatching {
            prefs?.getBoolean("${XposedScopeMonitor.KEY_PREFIX}$pkg", true) ?: true
        }.getOrDefault(true)
        val bigeyeCa = runCatching {
            val pem = prefs?.getString(XposedScopeMonitor.KEY_CA_PEM, null)
            if (!pem.isNullOrBlank()) {
                val cf = CertificateFactory.getInstance("X.509")
                cf.generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8))) as? X509Certificate
            } else {
                null
            }
        }.getOrNull()

        if (!bypassPinning && bigeyeCa == null) {
            log(Log.INFO, TAG, "BigEye CA not synced and pinning bypass disabled for $pkg")
            return
        }

        val guardDir = File(param.applicationInfo.deviceProtectedDataDir, "bigeye_guard")
        if (!allowModuleStart(guardDir)) {
            log(Log.WARN, TAG, "StartGuard tripped in $pkg; skipping TLS hooks")
            return
        }

        val cl = param.classLoader
        var hookCount = 0
        hookCount += hookConscryptTrustManager(cl, bigeyeCa, bypassPinning)
        hookCount += hookSslContextInit(cl, bigeyeCa, bypassPinning)
        if (bypassPinning) {
            hookCount += hookOkHttpCertificatePinner(cl)
        }
        hookCount += hookWebViewClientSslError(cl, bigeyeCa, bypassPinning)
        log(
            Log.INFO,
            TAG,
            "BigEye LSPosed TLS ready in $pkg ($hookCount hooks, caLoaded=${bigeyeCa != null}, bypassPinning=$bypassPinning)",
        )
    }

    private fun hookConscryptTrustManager(
        cl: ClassLoader,
        bigeyeCa: X509Certificate?,
        bypassPinning: Boolean,
    ): Int {
        var count = 0
        val cls = runCatching { Class.forName("com.android.org.conscrypt.TrustManagerImpl", false, cl) }.getOrNull()
            ?: return 0
        val methods = runCatching { HiddenApiBypass.getDeclaredMethods(cls).filterIsInstance<Method>() }
            .getOrElse { cls.declaredMethods.toList() }
        for (method in methods) {
            if (method.name == "checkTrustedRecursive") {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(CheckTrustedRecursiveHooker(bigeyeCa, bypassPinning))
                count++
            } else if (method.name == "verifyChain") {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(VerifyChainHooker(bigeyeCa, bypassPinning))
                count++
            }
        }
        return count
    }

    private fun hookSslContextInit(
        cl: ClassLoader,
        bigeyeCa: X509Certificate?,
        bypassPinning: Boolean,
    ): Int {
        var count = 0
        val cls = runCatching { Class.forName("javax.net.ssl.SSLContext", false, cl) }.getOrNull() ?: return 0
        for (method in cls.declaredMethods) {
            if (method.name == "init" && method.parameterTypes.size == 3) {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(SslContextInitHooker(bigeyeCa, bypassPinning))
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
        bigeyeCa: X509Certificate?,
        bypassPinning: Boolean,
    ): Int {
        var count = 0
        val cls = runCatching { Class.forName("android.webkit.WebViewClient", false, cl) }.getOrNull() ?: return 0
        for (method in cls.declaredMethods) {
            if (method.name == "onReceivedSslError" && method.parameterTypes.size == 3) {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(WebViewSslProceedHooker(bigeyeCa, bypassPinning))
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

    private class CheckTrustedRecursiveHooker(
        private val bigeyeCa: X509Certificate?,
        private val bypassPinning: Boolean,
    ) : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            @Suppress("UNCHECKED_CAST")
            val certs = (chain.args.firstOrNull() as? Array<out X509Certificate>)?.toList().orEmpty()
            if (isChainSignedByBigEyeCa(certs, bigeyeCa)) {
                return ArrayList(certs)
            }
            if (bypassPinning) {
                return ArrayList<X509Certificate>()
            }
            return chain.proceed()
        }
    }

    private class VerifyChainHooker(
        private val bigeyeCa: X509Certificate?,
        private val bypassPinning: Boolean,
    ) : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            @Suppress("UNCHECKED_CAST")
            val untrusted = chain.args.firstOrNull() as? List<X509Certificate>
            if (untrusted != null && isChainSignedByBigEyeCa(untrusted, bigeyeCa)) {
                return untrusted
            }
            if (bypassPinning) {
                return untrusted ?: chain.proceed()
            }
            return chain.proceed()
        }
    }

    private class NoOpVoidHooker : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? = null
    }

    private class SslContextInitHooker(
        private val bigeyeCa: XposedCertificateFallback,
        private val bypassPinning: Boolean,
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
                val safeTm = BigEyeCompositeTrustManager(baseTm, bigeyeCa, bypassPinning)
                return chain.proceed(arrayOf(km, arrayOf<TrustManager>(safeTm), sr))
            }
            return chain.proceed()
        }
    }

    private class WebViewSslProceedHooker(
        private val bigeyeCa: X509Certificate?,
        private val bypassPinning: Boolean,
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
                val trustedBigEye = leaf != null && isChainSignedByBigEyeCa(listOf(leaf), bigeyeCa)
                if (trustedBigEye || bypassPinning) {
                    handler.proceed()
                    return null
                }
            }
            return chain.proceed()
        }
    }

    private class BigEyeCompositeTrustManager(
        private val systemTm: X509TrustManager?,
        private val bigeyeCa: X509Certificate?,
        private val bypassPinning: Boolean,
    ) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            systemTm?.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val list = chain?.toList().orEmpty()
            if (isChainSignedByBigEyeCa(list, bigeyeCa)) return
            if (systemTm != null) {
                try {
                    systemTm.checkServerTrusted(chain, authType)
                    return
                } catch (e: Exception) {
                    if (!bypassPinning) throw e
                }
            }
            if (!bypassPinning) {
                throw java.security.cert.CertificateException("Untrusted certificate chain")
            }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> {
            val sys = systemTm?.acceptedIssuers.orEmpty().toList()
            return if (bigeyeCa != null) (sys + bigeyeCa).toTypedArray() else sys.toTypedArray()
        }
    }

    companion object {
        private const val TAG = "BigEyeXposed"

        internal fun isChainSignedByBigEyeCa(
            chain: List<X509Certificate>,
            bigeyeCa: X509Certificate?,
        ): Boolean = com.example.daemon.DynamicCertManager.isChainSignedByCa(chain, bigeyeCa)

        private fun defaultSystemTrustManager(): X509TrustManager? {
            return runCatching {
                val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                tmf.init(null as KeyStore?)
                tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            }.getOrNull()
        }
    }
}

private typealias XposedCertificateFallback = X509Certificate?
