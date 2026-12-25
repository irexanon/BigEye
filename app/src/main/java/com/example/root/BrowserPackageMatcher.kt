package com.example.root

/**
 * Identifies Chromium and browser packages that trust Android's User CA store
 * (`/data/misc/user/<id>/cacerts-added`) and enforce Certificate Transparency (CT)
 * against System CA roots via Chromium's `X509Util.isKnownRoot()`.
 *
 * Routing these packages to BigEye's User-Only Browser CA keeps `isKnownRoot == false`,
 * preventing `ERR_CERTIFICATE_TRANSPARENCY_REQUIRED` and static HPKP pin failures
 * on Google and HSTS domains while standard apps continue using BigEye's System CA.
 */
object BrowserPackageMatcher {
    private val exactPackages = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.chrome.work",
        "com.duckduckgo.mobile.android",
        "com.mi.globalbrowser",
        "com.android.browser",
        "com.heytap.browser",
        "com.coloros.browser",
        "com.oplus.browser",
        "com.ecosia.android",
        "com.google.android.webview",
    )

    private val packagePrefixes = listOf(
        "com.brave.browser",
        "com.microsoft.emmx",
        "com.opera.",
        "com.vivaldi.browser",
        "com.kiwibrowser.",
        "com.sec.android.app.sbrowser",
        "org.chromium.",
        "com.yandex.browser",
        "com.UCMobile",
        "com.via.browser",
        "mark.via.",
        "org.cromite.",
        "org.bromite.",
    )

    fun isUserCaBrowserPackage(packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty()) return false
        if (pkg in exactPackages) return true
        return packagePrefixes.any { pkg.startsWith(it, ignoreCase = true) }
    }
}
