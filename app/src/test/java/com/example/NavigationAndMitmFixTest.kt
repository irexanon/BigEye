package com.example

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.test.core.app.ApplicationProvider
import com.example.daemon.DnsRelayServer
import com.example.daemon.DynamicCertManager
import com.example.daemon.MitmRuleEngine
import com.example.daemon.NettyMitmServer
import com.example.data.InstalledAppInfo
import com.example.data.prefs.ThemeMode
import com.example.root.BrowserPackageMatcher
import com.example.root.IptablesController
import com.example.root.SystemCaManager
import com.example.ui.navigation.AppDetailRoute
import com.example.ui.navigation.AppsRoute
import com.example.ui.screens.AppDetailScreen
import com.example.ui.screens.AppsScreen
import com.example.ui.theme.BigEyeTheme
import com.example.ui.viewmodel.AppDetailViewModel
import com.example.ui.viewmodel.AppsViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NavigationAndMitmFixTest {

    @get:Rule
    val composeRule = createComposeRule()

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun `clicking an app in AppsScreen navigates to AppDetailScreen without crashing`() {
        val app = ApplicationProvider.getApplicationContext<BigEyeApplication>()
        val container = app.container
        val appsVm = AppsViewModel(container)
        val detailVm = AppDetailViewModel(container)

        runBlocking {
            container.appsRepo.refresh()
        }
        val firstApp = container.appsRepo.apps.value.firstOrNull()
            ?: InstalledAppInfo(
                uid = 10001,
                packageName = app.packageName,
                appName = "BigEye",
                isSystem = false,
                versionName = "1.8.0",
                isDebuggable = true,
                hasInternetPermission = true,
            )

        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                val navController = rememberNavController()
                SharedTransitionLayout {
                    val sharedScope = this@SharedTransitionLayout
                    NavHost(navController = navController, startDestination = AppsRoute) {
                        composable<AppsRoute> {
                            AppsScreen(
                                viewModel = appsVm,
                                onOpenAppDetail = { uid -> navController.navigate(AppDetailRoute(uid)) },
                                onOpenSettings = {},
                                sharedTransitionScope = sharedScope,
                                animatedVisibilityScope = this@composable,
                            )
                        }
                        composable<AppDetailRoute> { entry ->
                            val route = entry.toRoute<AppDetailRoute>()
                            AppDetailScreen(
                                uid = route.uid,
                                viewModel = detailVm,
                                onBack = { navController.popBackStack() },
                                onOpenFlow = {},
                                sharedTransitionScope = sharedScope,
                                animatedVisibilityScope = this@composable,
                            )
                        }
                    }
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_item_${firstApp.uid}").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("app_detail_back").assertIsDisplayed()
    }

    @Test
    fun `computeAndroidCaFilename matches openssl subject_hash_old and differs for system vs browser CA`() {
        val (sysCertPem, _) = DynamicCertManager.generateRootCa(SystemCaManager.SYSTEM_CA_COMMON_NAME)
        val (browserCertPem, _) = DynamicCertManager.generateRootCa(SystemCaManager.BROWSER_CA_COMMON_NAME)
        val sysComputed = DynamicCertManager.computeAndroidCaFilename(sysCertPem)
        val browserComputed = DynamicCertManager.computeAndroidCaFilename(browserCertPem)
        assertNotEquals("System and Browser CAs must have distinct subject hashes", sysComputed, browserComputed)

        val tmp = File.createTempFile("bigeye_ca_test", ".pem")
        try {
            tmp.writeText(sysCertPem)
            val proc = ProcessBuilder("openssl", "x509", "-subject_hash_old", "-noout", "-in", tmp.absolutePath)
                .redirectErrorStream(true)
                .start()
            val out = proc.inputStream.bufferedReader().readText().trim()
            proc.waitFor()
            assertEquals("$out.0", sysComputed)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `leaf cert uses 90-day validity window and validates exclusively against its issuing CA`() {
        val (sysCertPem, sysKeyPem) = DynamicCertManager.generateRootCa(SystemCaManager.SYSTEM_CA_COMMON_NAME)
        val (browserCertPem, browserKeyPem) = DynamicCertManager.generateRootCa(SystemCaManager.BROWSER_CA_COMMON_NAME)
        val sysMgr = DynamicCertManager.fromPem(sysCertPem, sysKeyPem)
        val browserMgr = DynamicCertManager.fromPem(browserCertPem, browserKeyPem)

        val (_, browserChain) = browserMgr.getOrCreateLeaf("aistudio.google.com")
        val leaf = browserChain[0]
        val validityDays = (leaf.notAfter.time - leaf.notBefore.time) / (24L * 60L * 60L * 1000L)
        assertTrue("Leaf cert validity ($validityDays d) must stay well under 200-day browser limit", validityDays in 89L..91L)
        assertTrue(DynamicCertManager.isChainSignedByCa(browserChain.toList(), browserMgr.caCert, "aistudio.google.com"))
        assertFalse(DynamicCertManager.isChainSignedByCa(browserChain.toList(), sysMgr.caCert, "aistudio.google.com"))
    }

    @Test
    fun `BrowserPackageMatcher matches Chrome Dev and other Chromium browsers only`() {
        assertTrue(BrowserPackageMatcher.isUserCaBrowserPackage("com.chrome.dev"))
        assertTrue(BrowserPackageMatcher.isUserCaBrowserPackage("com.android.chrome"))
        assertTrue(BrowserPackageMatcher.isUserCaBrowserPackage("com.chrome.beta"))
        assertTrue(BrowserPackageMatcher.isUserCaBrowserPackage("com.brave.browser"))
        assertTrue(BrowserPackageMatcher.isUserCaBrowserPackage("com.microsoft.emmx"))
        assertTrue(BrowserPackageMatcher.isUserCaBrowserPackage("com.sec.android.app.sbrowser"))
        assertFalse(BrowserPackageMatcher.isUserCaBrowserPackage("com.whatsapp"))
        assertFalse(BrowserPackageMatcher.isUserCaBrowserPackage("com.bigeye.app"))
    }

    @Test
    fun `SystemCaManager dual-CA install and uninstall scripts handle user store and APEX namespaces cleanly`() {
        val sysHash = "a1b2c3d4.0"
        val browserHash = "deadbeef.0"
        val installScript = SystemCaManager.buildInstallScript(
            sourcePath = "/data/user/0/com.bigeye.app/files/ca/$sysHash",
            hashName = sysHash,
            installBootScript = true,
            browserSourcePath = "/data/user/0/com.bigeye.app/files/ca/$browserHash",
            browserHashName = browserHash,
        )
        assertTrue(installScript.contains("/data/misc/user/0/cacerts-added"))
        assertTrue(installScript.contains("cacerts-added/$browserHash"))
        assertTrue(installScript.contains("rm -f \"/system/etc/security/cacerts/$browserHash\""))
        assertTrue(installScript.contains("usap32"))
        assertTrue(installScript.contains("usap64"))
        assertTrue(installScript.contains("/proc/[0-9]*/status"))
        assertTrue(installScript.contains("android.security.action.TRUST_STORE_CHANGED"))
        assertFalse("Must not use broken toybox ps -e -o pid= -o uid=", installScript.contains("ps -e -o pid= -o uid="))

        val uninstallScript = SystemCaManager.buildUninstallScript(sysHash, browserHash)
        assertTrue(uninstallScript.contains("/data/misc/user/*/cacerts-added/\"$browserHash\""))
        assertTrue(uninstallScript.contains("android.security.action.TRUST_STORE_CHANGED"))
    }

    @Test
    fun `NettyMitmServer selects Browser User CA for browser UIDs and System CA for non-browser UIDs`() {
        val (sysCertPem, sysKeyPem) = DynamicCertManager.generateRootCa(SystemCaManager.SYSTEM_CA_COMMON_NAME)
        val (browserCertPem, browserKeyPem) = DynamicCertManager.generateRootCa(SystemCaManager.BROWSER_CA_COMMON_NAME)
        val server = NettyMitmServer(
            port = 18888,
            certManager = DynamicCertManager.fromPem(sysCertPem, sysKeyPem),
            ruleEngine = MitmRuleEngine(Json { ignoreUnknownKeys = true }) {},
            dnsRelay = DnsRelayServer(18853) { _, _, _, _ -> },
            onFlowCaptured = {},
            browserCertManager = DynamicCertManager.fromPem(browserCertPem, browserKeyPem),
        )
        try {
            server.updateBrowserUids(setOf(10245))
            assertTrue(server.shouldUseBrowserCa(10245))
            assertFalse(server.shouldUseBrowserCa(10300))
            assertFalse(server.shouldUseBrowserCa(-1))
        } finally {
            server.stop()
        }
    }

    @Test
    fun `IptablesController boot script passes browser CA args and panic restore cleans up browser CA`() {
        val bootScript = IptablesController.buildSafeBootScript(
            packageName = "com.bigeye.app",
            appUid = 10200,
            proxyPort = 18888,
            dnsPort = 18853,
            caCertPath = "/data/user/0/com.bigeye.app/files/ca/bigeye_ca.crt",
            caKeyPath = "/data/user/0/com.bigeye.app/files/ca/bigeye_ca.key",
            globalCaptureAll = false,
            interceptDnsForAll = true,
            policies = emptyList(),
            domainRules = emptyList(),
            browserCaCertPath = "/data/user/0/com.bigeye.app/files/ca/bigeye_browser_ca.crt",
            browserCaKeyPath = "/data/user/0/com.bigeye.app/files/ca/bigeye_browser_ca.key",
        )
        assertTrue(bootScript.contains("--browser-ca-cert-file='/data/user/0/com.bigeye.app/files/ca/bigeye_browser_ca.crt'"))
        assertTrue(bootScript.contains("--browser-ca-key-file='/data/user/0/com.bigeye.app/files/ca/bigeye_browser_ca.key'"))

        val panicScript = IptablesController.buildPanicRestoreScript("a1b2c3d4.0", "deadbeef.0")
        assertTrue(panicScript.contains("/data/misc/user/*/cacerts-added/\"deadbeef.0\""))
    }

    @Test
    fun `HostDisplayFormatter simplifies protocols hides raw IPs and filters noisy CDN alerts`() {
        assertEquals("HTTPS", com.example.ui.common.HostDisplayFormatter.formatProtocolLabel("TCP", 443))
        assertEquals("HTTP", com.example.ui.common.HostDisplayFormatter.formatProtocolLabel("TCP", 80))
        assertEquals("QUIC", com.example.ui.common.HostDisplayFormatter.formatProtocolLabel("UDP", 443))
        assertEquals("DNS", com.example.ui.common.HostDisplayFormatter.formatProtocolLabel("UDP", 53))
        assertEquals("STUN", com.example.ui.common.HostDisplayFormatter.formatProtocolLabel("TCP", 3478))
        assertEquals("TCP :8443", com.example.ui.common.HostDisplayFormatter.formatProtocolLabel("TCP", 8443))

        assertEquals(null, com.example.ui.common.HostDisplayFormatter.formatOverviewSubtitleHost("142.251.157.7"))
        assertEquals("Google", com.example.ui.common.HostDisplayFormatter.formatOverviewSubtitleHost("sin11s04-in-f14.1e100.net"))
        assertEquals("aistudio.google.com", com.example.ui.common.HostDisplayFormatter.formatOverviewSubtitleHost("aistudio.google.com"))

        assertTrue(com.example.ui.common.HostDisplayFormatter.isNoisyInfrastructureHost("142.251.154.155"))
        assertTrue(com.example.ui.common.HostDisplayFormatter.isNoisyInfrastructureHost("sin11s04-in-f14.1e100.net"))
        assertTrue(com.example.ui.common.HostDisplayFormatter.isNoisyInfrastructureHost("lcmcta-am-edge.example.net"))
        assertTrue(com.example.ui.common.HostDisplayFormatter.isNoisyInfrastructureHost("d1234.cloudfront.net"))
        assertFalse(com.example.ui.common.HostDisplayFormatter.isNoisyInfrastructureHost("metrics.example.com"))
    }

    @Test
    fun `LiveViewModel groupConnections collapses repeated socket hits and sums bytes`() {
        val events = listOf(
            com.example.data.local.ConnectionEventEntity(
                id = 3,
                timestamp = 3000L,
                uid = 10520,
                packageName = "com.chrome.dev",
                appName = "Chrome Dev",
                domain = "aistudio.google.com",
                remoteIp = "142.251.157.7",
                remotePort = 443,
                protocol = "TCP",
                blocked = false,
                isEncrypted = true,
                bytesSent = 500L,
                bytesReceived = 1500L,
            ),
            com.example.data.local.ConnectionEventEntity(
                id = 2,
                timestamp = 2000L,
                uid = 10520,
                packageName = "com.chrome.dev",
                appName = "Chrome Dev",
                domain = "aistudio.google.com",
                remoteIp = "142.251.157.7",
                remotePort = 443,
                protocol = "TCP",
                blocked = false,
                isEncrypted = true,
                bytesSent = 300L,
                bytesReceived = 700L,
            ),
            com.example.data.local.ConnectionEventEntity(
                id = 1,
                timestamp = 1000L,
                uid = 10520,
                packageName = "com.chrome.dev",
                appName = "Chrome Dev",
                domain = "aistudio.google.com",
                remoteIp = "142.251.157.7",
                remotePort = 443,
                protocol = "UDP",
                blocked = false,
                isEncrypted = true,
                bytesSent = 100L,
                bytesReceived = 200L,
            ),
        )

        val groups = com.example.ui.viewmodel.LiveViewModel.groupConnections(events)
        assertEquals(2, groups.size)
        assertEquals("HTTPS", groups[0].protocolLabel)
        assertEquals(2, groups[0].hitCount)
        assertEquals(800L, groups[0].totalSent)
        assertEquals(2200L, groups[0].totalReceived)
        assertEquals(3L, groups[0].representative.id)
        assertEquals("QUIC", groups[1].protocolLabel)
        assertEquals(1, groups[1].hitCount)
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Test
    fun `AppDetailScreen switches cleanly between Overview Websites and Requests tabs`() {
        val app = ApplicationProvider.getApplicationContext<BigEyeApplication>()
        val container = app.container
        val detailVm = AppDetailViewModel(container)
        val uid = 10999

        runBlocking {
            container.dao.upsertDomainStats(
                com.example.data.local.AppDomainStatsEntity(
                    uid = uid,
                    domain = "alkalimakersuiteapplets-pa.clients6.google.com",
                    bytesSent = 4096L,
                    bytesReceived = 8192L,
                    hitCount = 9,
                    lastSeenAt = System.currentTimeMillis(),
                    countryCode = "US",
                    lastProtocol = "TCP",
                )
            )
            container.dao.insertFlow(
                com.example.data.local.TrafficFlowEntity(
                    timestamp = System.currentTimeMillis(),
                    uid = uid,
                    packageName = "com.chrome.dev",
                    appName = "Chrome Dev",
                    scheme = "https",
                    method = "POST",
                    host = "aistudio.google.com",
                    port = 443,
                    path = "/v1/generate",
                    protocol = "HTTP/2",
                    statusCode = 200,
                    requestHeadersJson = "{}",
                    requestBody = "",
                    responseHeadersJson = "{}",
                    responseBody = "{}",
                    contentType = "application/json",
                    bytesSent = 1024L,
                    bytesReceived = 2048L,
                    durationMs = 45L,
                    tlsStatus = "DECRYPTED",
                    isPinnedError = false,
                    isRewritten = false,
                    isWebSocket = false,
                    isEncrypted = true,
                )
            )
        }

        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                AppDetailScreen(
                    uid = uid,
                    viewModel = detailVm,
                    onBack = {},
                    onOpenFlow = {},
                )
            }
        }

        composeRule.waitForIdle()
        // Quick action strip and Overview controls visible by default
        composeRule.onNodeWithTag("toolbar_block_app").assertIsDisplayed()
        composeRule.onNodeWithTag("toolbar_deep_capture").assertIsDisplayed()
        composeRule.onNodeWithTag("app_detail_tab_0").assertIsDisplayed()
        composeRule.onNodeWithTag("app_detail_tab_1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("app_detail_tab_2").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
    }
}
