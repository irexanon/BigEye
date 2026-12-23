package com.example.xposed

import android.net.http.SslError
import android.os.Process
import android.util.Log
import android.webkit.SslErrorHandler
import android.webkit.WebView
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.lang.reflect.Method
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.KeyManager
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Bundled LSPosed module (libxposed API 102) for SSL/TLS pinning bypass across scoped apps.
 * Uses named Hooker classes (ProGuard-kept) and StartGuard crash-loop protection.
 */
class BigEyeXposedModule : XposedModule() {

    private val installed = AtomicBoolean(false)

    override fun onPackageReady(param: PackageReadyParam) {
        val pkg = param.applicationInfo.packageName
        if (pkg == "com.aistudio.bigeye.kqzmrx" || Process.myUid() == Process.SYSTEM_UID) return
        if (!installed.compareAndSet(false, true)) return

        val guardDir = File(param.applicationInfo.deviceProtectedDataDir, "bigeye_guard")
        if (!allowModuleStart(guardDir)) {
            log(Log.WARN, TAG, "StartGuard tripped in $pkg; skipping SSL unpinning hooks")
            return
        }

        val cl = param.classLoader
        var hookCount = 0
        hookCount += hookConscryptTrustManager(cl)
        hookCount += hookSslContextInit(cl)
        hookCount += hookOkHttpCertificatePinner(cl)
        hookCount += hookWebViewClientSslError(cl)
        log(Log.INFO, TAG, "BigEye unpinning active in $pkg ($hookCount hooks)")
    }

    private fun hookConscryptTrustManager(cl: ClassLoader): Int {
        var count = 0
        val cls = runCatching { Class.forName("com.android.org.conscrypt.TrustManagerImpl", false, cl) }.getOrNull()
            ?: return 0
        val methods = runCatching { HiddenApiBypass.getDeclaredMethods(cls).filterIsInstance<Method>() }
            .getOrElse { cls.declaredMethods.toList() }
        for (method in methods) {
            if (method.name == "checkTrustedRecursive") {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(EmptyListReturnHooker())
                count++
            } else if (method.name == "verifyChain") {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(VerifyChainBypassHooker())
                count++
            }
        }
        return count
    }

    private fun hookSslContextInit(cl: ClassLoader): Int {
        var count = 0
        val cls = runCatching { Class.forName("javax.net.ssl.SSLContext", false, cl) }.getOrNull() ?: return 0
        for (method in cls.declaredMethods) {
            if (method.name == "init" && method.parameterTypes.size == 3) {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(SslContextInitHooker())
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

    private fun hookWebViewClientSslError(cl: ClassLoader): Int {
        var count = 0
        val cls = runCatching { Class.forName("android.webkit.WebViewClient", false, cl) }.getOrNull() ?: return 0
        for (method in cls.declaredMethods) {
            if (method.name == "onReceivedSslError" && method.parameterTypes.size == 3) {
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(WebViewSslProceedHooker())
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

    private class EmptyListReturnHooker : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? = ArrayList<X509Certificate>()
    }

    private class VerifyChainBypassHooker : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            @Suppress("UNCHECKED_CAST")
            return chain.args.firstOrNull() as? List<X509Certificate> ?: chain.proceed()
        }
    }

    private class NoOpVoidHooker : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? = null
    }

    private class SslContextInitHooker : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val args = chain.args.toMutableList()
            if (args.size == 3) {
                val km = args[0] as? Array<KeyManager>
                val sr = (args[2] as? SecureRandom) ?: SecureRandom()
                val trustAll = arrayOf<TrustManager>(PermissiveTrustManager)
                return chain.proceed(arrayOf(km, trustAll, sr))
            }
            return chain.proceed()
        }
    }

    private class WebViewSslProceedHooker : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val handler = chain.args.getOrNull(1) as? SslErrorHandler
            if (handler != null) {
                handler.proceed()
                return null
            }
            return chain.proceed()
        }
    }

    private object PermissiveTrustManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private const val TAG = "BigEyeXposed"
    }
}
