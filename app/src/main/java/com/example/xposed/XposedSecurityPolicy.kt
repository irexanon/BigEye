package com.example.xposed

import com.example.daemon.DynamicCertManager
import java.security.cert.X509Certificate

/**
 * Pure-Kotlin security policy shared by BigEyeXposedModule and JVM unit tests
 * without requiring libxposed.api on the unit-test runtime classpath.
 */
object XposedSecurityPolicy {
    // Safety default: certificate pinning bypass is strictly OFF until user confirms warning dialog
    const val DEFAULT_BYPASS_PINNING: Boolean = false

    fun isChainSignedByBigEyeCa(
        chain: List<X509Certificate>,
        bigeyeCa: X509Certificate?,
        expectedHost: String? = null,
    ): Boolean = DynamicCertManager.isChainSignedByCa(chain, bigeyeCa, expectedHost)

    fun shouldProceedWebViewSslError(
        leaf: X509Certificate?,
        bigeyeCa: X509Certificate?,
        expectedHost: String?,
    ): Boolean {
        if (leaf == null || bigeyeCa == null) return false
        return DynamicCertManager.isChainSignedByCa(listOf(leaf), bigeyeCa, expectedHost)
    }
}
