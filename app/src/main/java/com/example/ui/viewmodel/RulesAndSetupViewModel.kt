package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeContainer
import com.example.R
import com.example.capture.ExportManager
import com.example.data.InstalledAppInfo
import com.example.data.local.DomainRuleEntity
import com.example.data.local.RewriteRuleEntity
import com.example.data.prefs.FeatureGuideId
import com.example.data.prefs.ThemeMode
import com.example.data.prefs.UserPreferences
import com.example.root.CaStatus
import com.example.root.DaemonRuntimeState
import com.example.root.RootStatus
import com.example.util.runSuspendCatching
import com.example.xposed.XposedStatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class RulesAndSetupUiState(
    val rules: List<RewriteRuleEntity> = emptyList(),
    val domainRules: List<DomainRuleEntity> = emptyList(),
    val appNamesByUid: Map<Int, String> = emptyMap(),
    val rootStatus: RootStatus = RootStatus.CHECKING,
    val caStatus: CaStatus = CaStatus(),
    val xposedStatus: XposedStatusSnapshot = XposedStatusSnapshot(),
    val daemonState: DaemonRuntimeState = DaemonRuntimeState(),
    val prefs: UserPreferences = UserPreferences(),
    val diagnostics: String = "",
)

class RulesAndSetupViewModel(private val container: BigEyeContainer) : ViewModel() {

    private val dao = container.dao
    private val bodyFileStore = container.bodyFileStore
    private val prefsRepo = container.prefsRepo
    private val appsRepo = container.appsRepo
    private val rootShell = container.rootShell
    private val caManager = container.caManager
    private val xposedMonitor = container.xposedMonitor

    private val diagnostics = MutableStateFlow("")

    private val rulesGroupFlow = combine(
        dao.observeRules(),
        dao.observeAllDomainRules(),
        appsRepo.apps,
    ) { rules, domainRules, apps ->
        RulesDataGroup(rules, domainRules, apps.associate { it.uid to it.appName })
    }

    private val envGroupFlow = combine(
        rootShell.rootStatus,
        caManager.caStatus,
        xposedMonitor.status,
        rootShell.daemonState,
        prefsRepo.preferencesFlow,
    ) { root, ca, xp, daemon, prefs ->
        EnvDataGroup(root, ca, xp, daemon, prefs)
    }

    val uiState: StateFlow<RulesAndSetupUiState> = combine(
        rulesGroupFlow,
        envGroupFlow,
        diagnostics,
    ) { r, env, diag ->
        RulesAndSetupUiState(
            rules = r.rules,
            domainRules = r.domainRules,
            appNamesByUid = r.appNamesByUid,
            rootStatus = env.root,
            caStatus = env.ca,
            xposedStatus = env.xp,
            daemonState = env.daemon,
            prefs = env.prefs,
            diagnostics = diag,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), RulesAndSetupUiState())

    fun saveRule(rule: RewriteRuleEntity) {
        viewModelScope.launch {
            dao.upsertRule(rule)
            container.syncDaemonIfRunning()
        }
    }

    fun toggleRule(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            dao.setRuleEnabled(id, enabled)
            container.syncDaemonIfRunning()
        }
    }

    fun deleteRule(id: Long) {
        viewModelScope.launch {
            dao.deleteRule(id)
            container.syncDaemonIfRunning()
        }
    }

    fun deleteDomainRule(id: Long) {
        viewModelScope.launch {
            val existing = dao.getAllDomainRules().firstOrNull { it.id == id }
            dao.deleteDomainRule(id)
            container.syncDaemonIfRunning()
            if (existing != null) {
                container.postUndoDomain(existing, R.string.banner_unblocked_domain, existing.domain)
            }
        }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            appsRepo.refresh()
            val (certPem, _) = caManager.ensureRootCa()
            xposedMonitor.syncCaCertPem(certPem)
            xposedMonitor.refresh()
            val hasRoot = rootShell.checkRootAccess()
            if (hasRoot) {
                caManager.refreshStatus()
                rootShell.pollPassiveTelemetryOnce()
                diagnostics.value = rootShell.fetchIptablesDiagnostics()
            } else {
                diagnostics.value = container.getString(R.string.banner_root_unavailable)
            }
        }
    }

    fun installSystemCa(bootScript: Boolean) {
        viewModelScope.launch {
            val res = caManager.installToSystemTrustStore(bootScript)
            prefsRepo.setBootCaScriptEnabled(bootScript)
            if (res.isSuccess) {
                container.syncDaemonIfRunning()
            }
            container.statusBanner.value = res.fold(
                onSuccess = { it.lastMessage.ifBlank { container.getString(R.string.banner_ca_installed) } },
                onFailure = { it.message ?: container.getString(R.string.banner_ca_install_failed) },
            )
        }
    }

    fun removeSystemCa() {
        viewModelScope.launch {
            val res = caManager.removeFromSystemTrustStore()
            prefsRepo.setBootCaScriptEnabled(false)
            container.statusBanner.value = res.getOrNull()?.lastMessage
                ?: container.getString(R.string.banner_ca_removed)
        }
    }

    fun regenerateRootCa() {
        viewModelScope.launch {
            val (cert, key) = caManager.regenerateRootCa()
            val (browserCert, browserKey) = caManager.ensureBrowserUserCa()
            val synced = xposedMonitor.syncCaCertPem(cert)
            val prefs = prefsRepo.preferencesFlow.first()
            if (rootShell.daemonState.value.running) {
                rootShell.syncPolicyAndRules(
                    proxyPort = prefs.proxyPort,
                    dnsPort = prefs.dnsPort,
                    globalCaptureAll = prefs.globalCaptureAll,
                    interceptDnsForAll = prefs.passiveDnsMonitor,
                    caCertPem = cert,
                    caKeyPem = key,
                    pcapEnabled = prefs.pcapCaptureEnabled,
                    browserCaCertPem = browserCert,
                    browserCaKeyPem = browserKey,
                )
            }
            container.postBanner(
                if (synced) R.string.banner_ca_regenerated_synced
                else R.string.banner_ca_regenerated_unsynced
            )
        }
    }

    fun deleteRootCa() {
        viewModelScope.launch {
            caManager.deleteRootCa()
            prefsRepo.setBootCaScriptEnabled(false)
            container.postBanner(R.string.banner_ca_deleted)
        }
    }

    fun syncCaToLsposed() {
        viewModelScope.launch {
            val (certPem, _) = caManager.ensureRootCa()
            val synced = xposedMonitor.syncCaCertPem(certPem)
            xposedMonitor.refresh()
            if (synced) {
                val scopedCount = xposedMonitor.status.value.scopedPackages.size
                if (scopedCount > 0) {
                    container.postBanner(R.string.banner_lsposed_synced_count, scopedCount)
                } else {
                    container.postBanner(R.string.banner_lsposed_synced_scope)
                }
            } else {
                container.postBanner(R.string.banner_lsposed_inactive)
            }
        }
    }

    fun openLSPosedManager(): Boolean {
        val candidates = listOf(
            "org.lsposed.manager",
            "io.github.lsposed.manager",
            "com.topjohnwu.magisk",
            "me.weishu.kernelsu",
            "me.bmax.apatch",
        )
        return candidates.any { appsRepo.launchApp(it) }
    }

    suspend fun getCaCertPem(): String = caManager.ensureRootCa().first

    fun setRetentionDays(days: Int) {
        viewModelScope.launch {
            prefsRepo.setRetentionDays(days)
            rootShell.setRetentionDays(days)
            val cutoffMs = System.currentTimeMillis() - days.toLong() * 86_400_000L
            dao.pruneOlderThan(cutoffMs)
            bodyFileStore.pruneOlderThan(cutoffMs)
            bodyFileStore.pruneUnreferenced(dao.getReferencedBodyFiles().toSet())
            val daysLabel = container.application.resources.getQuantityString(R.plurals.setting_retention_days, days, days)
            container.postBanner(R.string.banner_retention_updated, daysLabel)
        }
    }

    fun setBootDaemonEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val prefs = prefsRepo.preferencesFlow.first()
            val ok = rootShell.setBootFirewallScript(
                enabled = enabled,
                proxyPort = prefs.proxyPort,
                dnsPort = prefs.dnsPort,
                globalCaptureAll = prefs.globalCaptureAll,
                interceptDnsForAll = prefs.passiveDnsMonitor,
            )
            prefsRepo.setBootDaemonEnabled(enabled && ok)
            container.postBanner(
                when {
                    !enabled -> R.string.banner_boot_off
                    ok -> R.string.banner_boot_ready
                    else -> R.string.banner_boot_need_root
                }
            )
        }
    }

    fun setPassiveDnsMonitor(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setPassiveDnsMonitor(enabled)
            container.syncDaemonIfRunning()
        }
    }

    fun setPcapCaptureEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setPcapCaptureEnabled(enabled)
            container.syncDaemonIfRunning()
        }
    }

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    fun setUseDynamicColor(enabled: Boolean) = viewModelScope.launch { prefsRepo.setUseDynamicColor(enabled) }
    fun setShowSystemApps(show: Boolean) = viewModelScope.launch { prefsRepo.setShowSystemApps(show) }
    fun setAutoInstallCa(enabled: Boolean) = viewModelScope.launch { prefsRepo.setAutoInstallCa(enabled) }
    fun setProxyPort(port: Int) = viewModelScope.launch { prefsRepo.setProxyPort(port) }
    fun setDnsPort(port: Int) = viewModelScope.launch { prefsRepo.setDnsPort(port) }

    fun reopenOnboarding() {
        viewModelScope.launch { prefsRepo.setOnboardingCompleted(false) }
    }

    fun markGuideSeen(guide: FeatureGuideId) {
        viewModelScope.launch { prefsRepo.markGuideSeen(guide) }
    }

    fun resetFeatureGuides() {
        viewModelScope.launch {
            prefsRepo.resetFeatureGuides()
            container.postBanner(R.string.banner_guides_reset)
        }
    }

    fun clearCapturedData() {
        viewModelScope.launch {
            dao.clearFlows()
            dao.clearBuckets()
            dao.clearHourlyBuckets()
            dao.clearConnectionEvents()
            dao.clearAppStats()
            dao.clearDomainStats()
            dao.clearAlerts()
            bodyFileStore.clearAll()
            container.postBanner(R.string.banner_history_cleared)
        }
    }

    fun exportDiagnosticLogs(context: Context) {
        viewModelScope.launch {
            val fileResult = withContext(Dispatchers.IO) {
                runSuspendCatching {
                    val daemon = rootShell.daemonState.value
                    val ca = caManager.caStatus.value
                    val xp = xposedMonitor.status.value
                    val diag = buildString {
                        appendLine("BigEye Diagnostic Report")
                        appendLine("Root status: ${rootShell.rootStatus.value}")
                        appendLine("Daemon running: ${daemon.running} (pid=${daemon.pid}, proto=v${daemon.protocolVersion})")
                        appendLine("IPv6 loopback bound: ${daemon.ipv6Bound}")
                        appendLine("PCAP mode: ${daemon.pcapMode}")
                        appendLine("CA hash: ${ca.hashFilename} | APEX=${ca.installedInApex} | Zygote=${ca.trustedInZygote} | BrowserUserCA=${ca.installedInUserStore} (${ca.browserHashFilename})")
                        appendLine("LSPosed bound: ${xp.isServiceBound} | scope=${xp.scopedPackages.size}")
                        appendLine()
                        appendLine(rootShell.fetchIptablesDiagnostics())
                    }
                    ExportManager.writeDiagnosticLog(context, diag)
                }
            }
            fileResult.onSuccess { file ->
                ExportManager.shareFile(context, file, "text/plain", "Share BigEye Diagnostics")
            }.onFailure { err ->
                container.postBanner(
                    R.string.banner_diagnostics_export_failed,
                    err.message ?: container.getString(R.string.banner_unknown_error),
                )
            }
        }
    }

    private data class RulesDataGroup(
        val rules: List<RewriteRuleEntity>,
        val domainRules: List<DomainRuleEntity>,
        val appNamesByUid: Map<Int, String>,
    )

    private data class EnvDataGroup(
        val root: RootStatus,
        val ca: CaStatus,
        val xp: XposedStatusSnapshot,
        val daemon: DaemonRuntimeState,
        val prefs: UserPreferences,
    )
}
