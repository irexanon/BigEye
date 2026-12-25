package com.example

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppMonitorStatsEntity
import com.example.data.local.BigEyeDatabase
import com.example.data.local.BodyFileStore
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.DomainRuleEntity
import com.example.data.local.SecurityAlertEntity
import com.example.data.local.TrafficFlowEntity
import com.example.data.local.TrafficTotals
import com.example.data.prefs.FeatureGuideId
import com.example.data.prefs.ThemeMode
import com.example.data.prefs.UserPreferences
import com.example.root.CaStatus
import com.example.root.DaemonRuntimeState
import com.example.root.RootStatus
import com.example.ui.common.ExpressiveShapeKind
import com.example.ui.common.FeatureGuideSheetBody
import com.example.ui.common.FeatureGuideStep
import com.example.ui.screens.FlowDetailContent
import com.example.ui.screens.OverviewContent
import com.example.ui.screens.RulesAndSetupContent
import com.example.ui.screens.SettingsContent
import com.example.ui.screens.SetupContent
import com.example.ui.theme.BigEyeTheme
import com.example.ui.theme.RowStatStyle
import com.example.ui.theme.TabularStatStyle
import com.example.ui.viewmodel.OverviewUiState
import com.example.ui.viewmodel.ReplayResultState
import com.example.ui.viewmodel.RulesAndSetupUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36]) // Keep pinned to 36; Robolectric 4.16.1 does not support API 37
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: BigEyeDatabase

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, BigEyeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `English string resources resolve cleanly`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("BigEye", baseContext.getString(R.string.app_name))
        assertEquals("Usage", baseContext.getString(R.string.nav_usage))
        assertEquals("Live", baseContext.getString(R.string.nav_live))
        assertEquals("Captures", baseContext.getString(R.string.nav_captures))
        assertEquals("Apps", baseContext.getString(R.string.nav_apps))
        assertEquals("Now", baseContext.getString(R.string.label_now))
        assertEquals("1.2 KB sent", baseContext.getString(R.string.flow_hero_sent, "1.2 KB"))
        assertEquals("1 day", baseContext.resources.getQuantityString(R.plurals.setting_retention_days, 1, 1))
        assertEquals("7 days", baseContext.resources.getQuantityString(R.plurals.setting_retention_days, 7, 7))
        assertTrue(baseContext.getString(R.string.notification_permission_denied_notice).isNotBlank())
    }

    @Test
    fun `passive bucket deltas, hourly rollups, alerts, body store, and retention pruning work end to end`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = db.bigEyeDao()
        val now = System.currentTimeMillis()

        dao.mergeSocketDelta(
            uid = 10123,
            packageName = "com.example.target",
            appName = "Target App",
            domain = "cdn.target.com",
            bytesSentDelta = 1200L,
            bytesReceivedDelta = 4800L,
            timestamp = now,
            isSystem = false,
            screenOn = false,
            isForeground = false,
        )

        dao.recordConnectionWithAggregates(
            ConnectionEventEntity(
                uid = 10123,
                packageName = "com.example.target",
                appName = "Target App",
                domain = "ads.target.com",
                remoteIp = "1.2.3.4",
                remotePort = 443,
                protocol = "DNS",
                blocked = true,
                timestamp = now,
                blockReason = "DNS NXDOMAIN",
                countryCode = "US",
            ),
            isSystem = false,
        )

        val totals = dao.observeTrafficTotalsSince(now - 3_600_000L).first()
        assertEquals(1200L, totals.totalSent)
        assertEquals(4800L, totals.totalReceived)
        assertEquals(1, totals.blockedCount)

        val hourly = dao.observeHourlyBucketsSince(0L).first()
        assertEquals(1, hourly.size)
        assertEquals(1200L, hourly[0].txBytes)
        assertEquals(4800L, hourly[0].rxBytes)
        assertEquals(1, hourly[0].blockedCount)
        assertEquals(1200L, hourly[0].screenOffTxBytes)

        val appStats = dao.getAppStats(10123)
        assertEquals(1, appStats?.blockedCount)
        assertEquals(2, appStats?.domainCount)
        assertEquals(1200L, appStats?.screenOffTxBytes)
        assertEquals(1200L, appStats?.backgroundTxBytes)

        dao.upsertDomainRule(
            DomainRuleEntity(
                uid = 10123,
                domain = "ads.target.com",
                blockTraffic = true,
            )
        )
        val rules = dao.observeDomainRulesForUid(10123).first()
        assertEquals(1, rules.size)
        assertEquals("ads.target.com", rules[0].domain)

        // Large body spill-over and orphaned file cleanup
        val store = BodyFileStore(context)
        store.clearAll()
        val largePayload = "A".repeat(70_000)
        val stored = store.storeIfLarge(largePayload)
        assertTrue(stored.fileRef.isNotBlank())
        assertTrue(store.totalSizeBytes() >= 70_000L)
        assertEquals(largePayload, store.readFullBody(stored.inlinePreview, stored.fileRef))
        store.pruneUnreferenced(emptySet())
        assertEquals(0L, store.totalSizeBytes())

        // Security alerts insert & dismiss
        val alertId = dao.insertAlert(
            SecurityAlertEntity(
                uid = 10123,
                appName = "Target App",
                alertType = "SCREEN_OFF_UPLOAD",
                title = "Upload while screen was off",
                detail = "Sent 1.2 KB",
                timestamp = now,
            )
        )
        assertEquals(1, dao.observeActiveAlerts().first().size)
        dao.dismissAlert(alertId)
        assertEquals(0, dao.observeActiveAlerts().first().size)

        // Retention pruning removes older rows including hourly buckets
        dao.pruneOlderThan(now + 4_000_000L)
        assertEquals(0, dao.getRecentConnections(50).size)
        assertEquals(0, dao.observeHourlyBucketsSince(0L).first().size)
    }

    @Test
    fun `Room MIGRATION_2_3 and MIGRATION_3_4 preserve data, reset bypassPinningHint, and backfill hourly buckets`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_v2_v4.db"
        context.deleteDatabase(dbName)

        // Create v2 schema tables and seed rows (including bypassPinningHint = 1 and 2 buckets in the same hour)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(sqlDb: SupportSQLiteDatabase) {
                        sqlDb.execSQL(
                            """
                            CREATE TABLE traffic_flows (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                uid INTEGER NOT NULL,
                                packageName TEXT NOT NULL,
                                appName TEXT NOT NULL,
                                protocol TEXT NOT NULL,
                                method TEXT NOT NULL,
                                scheme TEXT NOT NULL,
                                host TEXT NOT NULL,
                                port INTEGER NOT NULL,
                                path TEXT NOT NULL,
                                statusCode INTEGER NOT NULL,
                                requestHeadersJson TEXT NOT NULL,
                                requestBody TEXT NOT NULL,
                                responseHeadersJson TEXT NOT NULL,
                                responseBody TEXT NOT NULL,
                                contentType TEXT NOT NULL,
                                bytesSent INTEGER NOT NULL,
                                bytesReceived INTEGER NOT NULL,
                                durationMs INTEGER NOT NULL,
                                tlsStatus TEXT NOT NULL,
                                isPinnedError INTEGER NOT NULL,
                                isRewritten INTEGER NOT NULL,
                                isWebSocket INTEGER NOT NULL,
                                timestamp INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        sqlDb.execSQL(
                            """
                            CREATE TABLE app_monitor_stats (
                                uid INTEGER PRIMARY KEY NOT NULL,
                                packageName TEXT NOT NULL,
                                appName TEXT NOT NULL,
                                bytesSent INTEGER NOT NULL,
                                bytesReceived INTEGER NOT NULL,
                                flowCount INTEGER NOT NULL,
                                domainCount INTEGER NOT NULL,
                                blockedCount INTEGER NOT NULL,
                                lastDomain TEXT NOT NULL,
                                lastActiveAt INTEGER NOT NULL,
                                isSystem INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        sqlDb.execSQL(
                            """
                            CREATE TABLE app_domain_stats (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                uid INTEGER NOT NULL,
                                domain TEXT NOT NULL,
                                bytesSent INTEGER NOT NULL,
                                bytesReceived INTEGER NOT NULL,
                                hitCount INTEGER NOT NULL,
                                blockedCount INTEGER NOT NULL,
                                lastSeenAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        sqlDb.execSQL(
                            """
                            CREATE TABLE traffic_buckets (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                uid INTEGER NOT NULL,
                                bucketStartMs INTEGER NOT NULL,
                                rxBytes INTEGER NOT NULL,
                                txBytes INTEGER NOT NULL,
                                blockedCount INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        sqlDb.execSQL(
                            """
                            CREATE TABLE connection_events (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                uid INTEGER NOT NULL,
                                packageName TEXT NOT NULL,
                                appName TEXT NOT NULL,
                                domain TEXT NOT NULL,
                                remoteIp TEXT NOT NULL,
                                remotePort INTEGER NOT NULL,
                                protocol TEXT NOT NULL,
                                blocked INTEGER NOT NULL,
                                timestamp INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        sqlDb.execSQL(
                            """
                            CREATE TABLE app_inspection_policies (
                                uid INTEGER PRIMARY KEY NOT NULL,
                                packageName TEXT NOT NULL,
                                inspectHttps INTEGER NOT NULL,
                                dropQuic INTEGER NOT NULL,
                                blockNetwork INTEGER NOT NULL,
                                bypassPinningHint INTEGER NOT NULL,
                                updatedAt INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        sqlDb.execSQL(
                            "INSERT INTO app_inspection_policies VALUES (10555, 'com.example.bank', 1, 1, 0, 1, 1000)"
                        )
                        sqlDb.execSQL(
                            "INSERT INTO traffic_buckets VALUES (1, 10555, 3600000, 200, 100, 1)"
                        )
                        sqlDb.execSQL(
                            "INSERT INTO traffic_buckets VALUES (2, 10555, 3900000, 300, 50, 2)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val sqlDb = helper.writableDatabase
        BigEyeDatabase.MIGRATION_2_3.migrate(sqlDb)
        BigEyeDatabase.MIGRATION_3_4.migrate(sqlDb)

        sqlDb.query("SELECT inspectHttps, bypassPinningHint FROM app_inspection_policies WHERE uid = 10555").use { c ->
            assertTrue("Expected migrated policy row to survive", c.moveToFirst())
            assertEquals("inspectHttps should be preserved", 1, c.getInt(0))
            assertEquals("bypassPinningHint must be reset to 0 for safety", 0, c.getInt(1))
        }

        // Verify security_alerts & hourly_traffic_buckets tables exist and backfill sums match
        sqlDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='security_alerts'").use { c ->
            assertTrue("Expected security_alerts table to exist", c.moveToFirst())
        }
        sqlDb.query("SELECT rxBytes, txBytes, blockedCount FROM hourly_traffic_buckets WHERE uid = 10555 AND hourStartMs = 3600000").use { c ->
            assertTrue("Expected hourly_traffic_buckets row to be backfilled", c.moveToFirst())
            assertEquals(500L, c.getLong(0))
            assertEquals(150L, c.getLong(1))
            assertEquals(3, c.getInt(2))
        }
        sqlDb.query("PRAGMA table_info(traffic_flows)").use { c ->
            val columns = buildList {
                while (c.moveToNext()) add(c.getString(1))
            }
            assertTrue("Expected remoteIp column on traffic_flows", "remoteIp" in columns)
        }

        sqlDb.close()
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun `Emerald light and dark themes expose exact palette tokens`() {
        var lightPrimary: Color? = null
        var lightBg: Color? = null
        var lightCardSurface: Color? = null
        var darkPrimary: Color? = null
        var darkBg: Color? = null
        var darkCardSurface: Color? = null

        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                lightPrimary = MaterialTheme.colorScheme.primary
                lightBg = MaterialTheme.colorScheme.background
                lightCardSurface = MaterialTheme.colorScheme.surfaceContainerLow
            }
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                darkPrimary = MaterialTheme.colorScheme.primary
                darkBg = MaterialTheme.colorScheme.background
                darkCardSurface = MaterialTheme.colorScheme.surfaceContainerLow
            }
        }
        composeRule.waitForIdle()

        assertEquals(Color(0xFF237A2D), lightPrimary)
        assertEquals(Color(0xFFF6F8F6), lightBg)
        assertNotEquals("Light cards must contrast with background", lightBg, lightCardSurface)
        assertEquals(Color(0xFF5EAF62), darkPrimary)
        assertEquals(Color(0xFF1A1C19), darkBg)
        assertTrue(
            "Dark cards must be lighter than dark background",
            darkCardSurface!!.luminance() > darkBg!!.luminance(),
        )
        assertTrue(RowStatStyle.fontSize < TabularStatStyle.fontSize)
    }

    @Test
    fun `OverviewContent renders hero total and active apps cleanly`() {
        val state = OverviewUiState(
            totals = TrafficTotals(
                totalSent = 4096L,
                totalReceived = 16_384L,
                blockedCount = 2,
                totalFlows = 5,
                pinningErrors = 0,
                screenOffSent = 512L,
                backgroundSent = 1024L,
            ),
            topApps = listOf(
                AppMonitorStatsEntity(
                    uid = 10123,
                    packageName = "com.example.demo",
                    appName = "Demo Browser",
                    bytesSent = 4096L,
                    bytesReceived = 16_384L,
                    flowCount = 5,
                    domainCount = 3,
                    blockedCount = 1,
                    lastDomain = "api.example.com",
                    lastActiveAt = System.currentTimeMillis(),
                    isSystem = false,
                )
            ),
            rootStatus = RootStatus.GRANTED,
            daemonState = DaemonRuntimeState(running = true, activeConnections = 1),
        )

        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                OverviewContent(
                    state = state,
                    onSetTimeRange = {},
                    onSetSearchQuery = {},
                    onToggleRootEngine = {},
                    onDismissAlert = {},
                    onOpenAppDetail = {},
                    onOpenAppsTab = {},
                    onOpenTimeline = {},
                    onOpenInspector = {},
                    onOpenRules = {},
                    onOpenSetup = {},
                    onOpenSettings = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("overview_hero_total").assertIsDisplayed()
        composeRule.onNodeWithTag("overview_rules_button").assertIsDisplayed()
        composeRule.onNodeWithTag("overview_setup_shortcut").assertDoesNotExist()
        composeRule.onNodeWithTag("overview_toggle_capture_button").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("overview_app_10123"))
        composeRule.onNodeWithTag("overview_app_10123").assertIsDisplayed()
    }

    @Test
    fun `SetupContent renders engine toggle and panic restore button`() {
        val state = RulesAndSetupUiState(
            rootStatus = RootStatus.GRANTED,
            caStatus = CaStatus(certGenerated = true, caSha256Fingerprint = "AB:CD"),
            daemonState = DaemonRuntimeState(running = false),
            prefs = UserPreferences(),
        )
        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                SetupContent(
                    state = state,
                    onBack = {},
                    onRefreshDiagnostics = {},
                    onToggleRootEngine = {},
                    onRestoreNetworkPanic = {},
                    onSyncCaToLsposed = {},
                    onInstallSystemCa = {},
                    onOpenLsposed = {},
                    onSetBootDaemonEnabled = {},
                    onShareCa = {},
                    onRegenerateRootCa = {},
                    onRemoveSystemCa = {},
                    onDeleteRootCa = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("setup_engine_toggle_button").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("setup_panic_restore_button"))
        composeRule.onNodeWithTag("setup_panic_restore_button").assertIsDisplayed()
    }

    @Test
    fun `SettingsContent renders segmented settings rows and reset tips row cleanly`() {
        var resetClicked = false
        val state = RulesAndSetupUiState(prefs = UserPreferences())
        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                SettingsContent(
                    state = state,
                    onBack = {},
                    onOpenSetup = {},
                    onOpenRules = {},
                    onRestoreNetworkPanic = {},
                    onSetPassiveDnsMonitor = {},
                    onSetPcapCaptureEnabled = {},
                    onSetBootDaemonEnabled = {},
                    onSetAutoInstallCa = {},
                    onSetProxyPort = {},
                    onSetDnsPort = {},
                    onSetThemeMode = {},
                    onSetUseDynamicColor = {},
                    onSetShowSystemApps = {},
                    onSetRetentionDays = {},
                    onExportDiagnosticLogs = {},
                    onClearCapturedData = {},
                    onDeleteRootCa = {},
                    onReopenOnboarding = {},
                    onResetFeatureGuides = { resetClicked = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("settings_ports_row"))
        composeRule.onNodeWithTag("settings_ports_row").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("settings_open_setup_row"))
        composeRule.onNodeWithTag("settings_open_setup_row").assertIsDisplayed()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("settings_reset_guides_row"))
        composeRule.onNodeWithTag("settings_reset_guides_row").assertIsDisplayed().performClick()
        assertTrue(resetClicked)
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("settings_about_card"))
        composeRule.onNodeWithTag("settings_about_card").assertIsDisplayed()
    }

    @Test
    fun `UserPreferences tracks seen lazy feature guides cleanly`() {
        val fresh = UserPreferences()
        assertFalse(fresh.hasSeenGuide(FeatureGuideId.DEEP_CAPTURE))
        assertFalse(fresh.hasSeenGuide(FeatureGuideId.LIVE_PCAP))

        val updated = fresh.copy(seenGuides = setOf(FeatureGuideId.DEEP_CAPTURE.name))
        assertTrue(updated.hasSeenGuide(FeatureGuideId.DEEP_CAPTURE))
        assertFalse(updated.hasSeenGuide(FeatureGuideId.LIVE_PCAP))
    }

    @Test
    fun `FeatureGuideSheetBody renders steps and fires confirm and secondary actions`() {
        var confirmed = false
        var secondary = false

        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.LIGHT, useDynamicColor = false) {
                FeatureGuideSheetBody(
                    guideId = FeatureGuideId.DEEP_CAPTURE,
                    icon = Icons.Outlined.LockOpen,
                    shapeKind = ExpressiveShapeKind.GEM,
                    title = "How Deep Capture Works",
                    subtitle = "Read encrypted HTTPS requests for this app",
                    steps = listOf(
                        FeatureGuideStep("Step 1", "See full requests and replies"),
                        FeatureGuideStep("Step 2", "Trust the local certificate"),
                    ),
                    confirmLabel = "Enable Deep Capture",
                    onConfirm = { confirmed = true },
                    onDismiss = {},
                    secondaryActionLabel = "Open Certificate Setup",
                    onSecondaryAction = { secondary = true },
                    statusNote = "Certificate not installed yet.",
                    isWarningNote = true,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("feature_guide_deep_capture").assertIsDisplayed()
        composeRule.onNodeWithTag("guide_secondary_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("guide_confirm_button").assertIsDisplayed().performClick()
        assertTrue(secondary)
        assertTrue(confirmed)
    }

    @Test
    fun `RulesAndSetupContent exposes on-demand quick guide button and hides setup card when root is granted`() {
        val state = RulesAndSetupUiState(
            rootStatus = RootStatus.GRANTED,
            prefs = UserPreferences(),
        )
        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                RulesAndSetupContent(
                    state = state,
                    onSaveRule = {},
                    onToggleRule = { _, _ -> },
                    onDeleteRule = {},
                    onDeleteDomainRule = {},
                    onOpenSetup = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rules_help_button").assertIsDisplayed()
        composeRule.onNodeWithTag("fab_add_rule").assertIsDisplayed()
        composeRule.onNodeWithTag("rules_open_setup_row").assertDoesNotExist()
    }

    @Test
    fun `FlowDetailContent renders hero headline cleanly`() {
        val flow = TrafficFlowEntity(
            id = 1L,
            uid = 10123,
            packageName = "com.example.demo",
            appName = "Demo Browser",
            protocol = "HTTPS",
            method = "GET",
            scheme = "https",
            host = "api.example.com",
            port = 443,
            path = "/v1/profile",
            statusCode = 200,
            requestHeadersJson = "[]",
            requestBody = "",
            responseHeadersJson = "[]",
            responseBody = """{"ok":true}""",
            contentType = "application/json",
            bytesSent = 320L,
            bytesReceived = 1024L,
            durationMs = 42L,
            tlsStatus = "DECRYPTED",
            isPinnedError = false,
            isRewritten = false,
            isWebSocket = false,
            timestamp = System.currentTimeMillis(),
            isEncrypted = true,
            remoteIp = "93.184.216.34",
        )
        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                FlowDetailContent(
                    flow = flow,
                    fullRequestBody = flow.requestBody,
                    fullResponseBody = flow.responseBody,
                    replayResult = ReplayResultState(),
                    onResetReplay = {},
                    onSendReplay = { _, _, _, _ -> },
                    onExport = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("flow_hero_headline").assertIsDisplayed()
        composeRule.onNodeWithTag("flow_replay_button").assertIsDisplayed()
    }

    @Test
    fun `OverviewContent formats zero-byte top app with em dash`() {
        val state = OverviewUiState(
            totals = TrafficTotals(
                totalSent = 0L,
                totalReceived = 0L,
                blockedCount = 0,
                totalFlows = 0,
                pinningErrors = 0,
                screenOffSent = 0L,
                backgroundSent = 0L,
            ),
            topApps = listOf(
                AppMonitorStatsEntity(
                    uid = 10124,
                    packageName = "com.example.idle",
                    appName = "Idle App",
                    bytesSent = 0L,
                    bytesReceived = 0L,
                    flowCount = 0,
                    domainCount = 0,
                    blockedCount = 0,
                    lastDomain = "",
                    lastActiveAt = System.currentTimeMillis(),
                    isSystem = false,
                )
            ),
            rootStatus = RootStatus.GRANTED,
            daemonState = DaemonRuntimeState(running = true, activeConnections = 0),
        )

        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                OverviewContent(
                    state = state,
                    onSetTimeRange = {},
                    onSetSearchQuery = {},
                    onToggleRootEngine = {},
                    onDismissAlert = {},
                    onOpenAppDetail = {},
                    onOpenAppsTab = {},
                    onOpenTimeline = {},
                    onOpenInspector = {},
                    onOpenRules = {},
                    onOpenSetup = {},
                    onOpenSettings = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("overview_app_10124"))
        composeRule.onNodeWithTag("overview_app_10124").assertIsDisplayed()
        composeRule.onNodeWithText("—", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `FlowDetailContent quick copy cURL button shows copied confirmation`() {
        val flow = TrafficFlowEntity(
            id = 2L,
            uid = 10123,
            packageName = "com.example.demo",
            appName = "Demo Browser",
            protocol = "HTTPS",
            method = "POST",
            scheme = "https",
            host = "api.example.com",
            port = 443,
            path = "/v1/events",
            statusCode = 201,
            requestHeadersJson = "[]",
            requestBody = """{"event":"ping"}""",
            responseHeadersJson = "[]",
            responseBody = """{"ok":true}""",
            contentType = "application/json",
            bytesSent = 128L,
            bytesReceived = 64L,
            durationMs = 19L,
            tlsStatus = "DECRYPTED",
            isPinnedError = false,
            isRewritten = false,
            isWebSocket = false,
            timestamp = System.currentTimeMillis(),
            isEncrypted = true,
            remoteIp = "93.184.216.34",
        )
        composeRule.setContent {
            BigEyeTheme(themeMode = ThemeMode.DARK, useDynamicColor = false) {
                FlowDetailContent(
                    flow = flow,
                    fullRequestBody = flow.requestBody,
                    fullResponseBody = flow.responseBody,
                    replayResult = ReplayResultState(),
                    onResetReplay = {},
                    onSendReplay = { _, _, _, _ -> },
                    onExport = {},
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("flow_quick_copy_curl_button"))
        composeRule.onNodeWithTag("flow_quick_copy_curl_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("flow_quick_copy_curl_button").assertTextContains("Copied cURL")
    }

    @Test
    fun `AlertsEngine ignores raw IP addresses for new-destination alerts and dismissAllAlerts clears all`() = runTest {
        val dao = db.bigEyeDao()
        val engine = com.example.privacy.AlertsEngine(dao)
        val now = System.currentTimeMillis()

        assertTrue(engine.isRawIpAddress("142.251.154.155"))
        assertTrue(engine.isRawIpAddress("2607:f8b0:4005:80b::200e"))
        assertFalse(engine.isRawIpAddress("api.example.com"))

        // Raw IPs must never generate NEW_DESTINATION spam
        engine.evaluateNewDestination(
            uid = 10520,
            appName = "Chrome Dev",
            domain = "142.251.154.155",
            existingDomainCount = 10,
            isFirstSeenForDomain = true,
            timestamp = now,
        )
        assertEquals(0, dao.observeActiveAlerts().first().size)

        // Real hostname emits once and per-app throttle suppresses a second immediate domain
        engine.evaluateNewDestination(
            uid = 10520,
            appName = "Chrome Dev",
            domain = "metrics.example.com",
            existingDomainCount = 10,
            isFirstSeenForDomain = true,
            timestamp = now,
        )
        engine.evaluateNewDestination(
            uid = 10520,
            appName = "Chrome Dev",
            domain = "other.example.com",
            existingDomainCount = 11,
            isFirstSeenForDomain = true,
            timestamp = now + 1000L,
        )
        assertEquals(1, dao.observeActiveAlerts().first().size)

        dao.dismissAllAlerts()
        assertEquals(0, dao.observeActiveAlerts().first().size)
    }

    @Test
    fun `recordConnectionsBatch inserts atomically and backfillConnectionDomainForIp upgrades raw IP rows`() = runTest {
        val dao = db.bigEyeDao()
        val now = System.currentTimeMillis()
        val items = listOf(
            com.example.data.local.BigEyeDao.PendingConnectionInsert(
                event = ConnectionEventEntity(
                    uid = 10520,
                    packageName = "com.chrome.dev",
                    appName = "Chrome Dev",
                    domain = "142.251.150.7",
                    remoteIp = "142.251.150.7",
                    remotePort = 443,
                    protocol = "TCP",
                    blocked = false,
                    timestamp = now,
                    isEncrypted = true,
                ),
                isSystem = false,
            )
        )
        val recorded = dao.recordConnectionsBatch(items)
        assertEquals(1, recorded.size)
        assertTrue(recorded[0].isNewDomain)

        dao.backfillConnectionDomainForIp("142.251.150.7", "lga34s32-in-f7.1e100.net")
        val updated = dao.getRecentConnections(10)
        assertEquals("lga34s32-in-f7.1e100.net", updated.first().domain)
    }
}
