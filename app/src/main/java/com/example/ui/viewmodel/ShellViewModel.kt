package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeContainer
import com.example.daemon.DaemonCommand
import com.example.daemon.DaemonEvent
import com.example.data.InstalledAppInfo
import com.example.data.local.DomainRuleEntity
import com.example.data.local.SecurityAlertEntity
import com.example.data.prefs.UserPreferences
import com.example.root.CaStatus
import com.example.root.DaemonRuntimeState
import com.example.root.RootStatus
import com.example.xposed.XposedStatusSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ShellUiState(
    val preferences: UserPreferences = UserPreferences(),
    val rootStatus: RootStatus = RootStatus.CHECKING,
    val daemonState: DaemonRuntimeState = DaemonRuntimeState(),
    val caStatus: CaStatus = CaStatus(),
    val xposedStatus: XposedStatusSnapshot = XposedStatusSnapshot(),
    val activeAlerts: List<SecurityAlertEntity> = emptyList(),
    val activeBreakpoint: DaemonEvent.BreakpointPaused? = null,
    val statusBanner: String? = null,
    val undoDomainEvent: UndoableDomainUnblock? = null,
    val isCaTrusted: Boolean = false,
    val installedApps: List<InstalledAppInfo> = emptyList(),
)

class ShellViewModel(private val container: BigEyeContainer) : ViewModel() {

    private val dao = container.dao
    private val prefsRepo = container.prefsRepo
    private val appsRepo = container.appsRepo
    private val rootShell = container.rootShell
    private val caManager = container.caManager
    private val xposedMonitor = container.xposedMonitor

    private val _activeBreakpoint = MutableStateFlow<DaemonEvent.BreakpointPaused?>(null)

    private val preferencesFlow = prefsRepo.preferencesFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000L),
        UserPreferences(),
    )

    private val activeAlertsFlow = dao.observeActiveAlerts(20).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000L),
        emptyList(),
    )

    private val envFlow = combine(
        preferencesFlow,
        rootShell.rootStatus,
        rootShell.daemonState,
        caManager.caStatus,
        xposedMonitor.status,
    ) { prefs, root, daemon, ca, xp ->
        EnvSnapshot(prefs, root, daemon, ca, xp)
    }

    val uiState: StateFlow<ShellUiState> = combine(
        envFlow,
        activeAlertsFlow,
        _activeBreakpoint,
        container.statusBanner,
        container.undoDomainEvent,
        appsRepo.apps,
    ) { values ->
        val env = values[0] as EnvSnapshot
        @Suppress("UNCHECKED_CAST")
        val alerts = values[1] as List<SecurityAlertEntity>
        val bp = values[2] as DaemonEvent.BreakpointPaused?
        val banner = values[3] as String?
        val undo = values[4] as UndoableDomainUnblock?
        @Suppress("UNCHECKED_CAST")
        val apps = values[5] as List<InstalledAppInfo>
        val caTrusted = env.ca.isReadyForMitm ||
            (env.xp.isServiceBound && env.xp.caSyncedToLsposed && env.xp.scopedPackages.isNotEmpty())
        ShellUiState(
            preferences = env.prefs,
            rootStatus = env.root,
            daemonState = env.daemon,
            caStatus = env.ca,
            xposedStatus = env.xp,
            activeAlerts = alerts,
            activeBreakpoint = bp,
            statusBanner = banner,
            undoDomainEvent = undo,
            isCaTrusted = caTrusted,
            installedApps = apps,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ShellUiState())

    init {
        viewModelScope.launch {
            rootShell.breakpoints.collect { bp ->
                if (_activeBreakpoint.value == null) {
                    _activeBreakpoint.value = bp
                }
            }
        }
    }

    fun clearBanner() {
        container.statusBanner.value = null
    }

    fun postBanner(message: String) {
        container.statusBanner.value = message
    }

    fun clearUndoDomainEvent() {
        container.undoDomainEvent.value = null
    }

    fun dismissAlert(id: Long) {
        viewModelScope.launch { dao.dismissAlert(id) }
    }

    fun completeOnboarding() {
        viewModelScope.launch { prefsRepo.setOnboardingCompleted(true) }
    }

    fun reopenOnboarding() {
        viewModelScope.launch { prefsRepo.setOnboardingCompleted(false) }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            appsRepo.refresh()
            val (certPem, _) = caManager.ensureRootCa()
            xposedMonitor.syncCaCertPem(certPem)
            xposedMonitor.refresh()
            if (rootShell.checkRootAccess()) {
                caManager.refreshStatus()
                rootShell.pollPassiveTelemetryOnce()
            }
        }
    }

    fun toggleRootEngine() {
        viewModelScope.launch {
            if (rootShell.daemonState.value.running) {
                rootShell.stopEngine()
                container.statusBanner.value = "Monitoring stopped"
            } else {
                val prefs = preferencesFlow.value
                val (certPem, keyPem) = caManager.ensureRootCa()
                val syncedToLsposed = xposedMonitor.syncCaCertPem(certPem)
                val xp = xposedMonitor.status.value
                val safeLsposedReady = xp.isServiceBound && syncedToLsposed && xp.scopedPackages.isNotEmpty()
                val needsHttpsCa = prefs.globalCaptureAll || dao.getAllPolicies().any { it.inspectHttps }
                if (needsHttpsCa && prefs.autoInstallCa && !caManager.caStatus.value.isReadyForMitm && !safeLsposedReady) {
                    val caRes = caManager.installToSystemTrustStore(prefs.bootCaScriptEnabled)
                    if (caRes.isFailure) {
                        container.statusBanner.value =
                            "Could not install HTTPS certificate (${caRes.exceptionOrNull()?.message ?: "unknown error"}). Started basic monitoring instead."
                    }
                }
                val result = rootShell.startEngine(
                    proxyPort = prefs.proxyPort,
                    dnsPort = prefs.dnsPort,
                    globalCaptureAll = prefs.globalCaptureAll,
                    interceptDnsForAll = prefs.passiveDnsMonitor,
                    caCertPem = certPem,
                    caKeyPem = keyPem,
                    pcapEnabled = prefs.pcapCaptureEnabled,
                )
                result.onSuccess {
                    container.statusBanner.value = if (needsHttpsCa) {
                        "Monitoring active with HTTPS inspection"
                    } else {
                        "Monitoring active"
                    }
                }.onFailure { err ->
                    container.statusBanner.value = err.message ?: "Could not start monitoring"
                }
            }
        }
    }

    fun restoreNetworkPanic() {
        viewModelScope.launch {
            val hash = caManager.caStatus.value.hashFilename
            val res = rootShell.restoreNetworkPanic(hash)
            prefsRepo.setBootDaemonEnabled(false)
            prefsRepo.setBootCaScriptEnabled(false)
            caManager.refreshStatus()
            container.statusBanner.value = res.fold(
                onSuccess = { "Network reset complete — all BigEye rules and startup scripts were removed." },
                onFailure = { "Network reset finished with a note: ${it.message}" },
            )
        }
    }

    fun restoreDomainRule(rule: DomainRuleEntity) {
        viewModelScope.launch {
            dao.upsertDomainRule(rule.copy(id = 0))
            container.syncDaemonIfRunning()
            container.undoDomainEvent.value = null
            container.statusBanner.value = "Restored block for ${rule.domain}"
        }
    }

    fun setPassiveDnsMonitor(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setPassiveDnsMonitor(enabled)
            container.syncDaemonIfRunning()
        }
    }

    fun setBootDaemonEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val prefs = preferencesFlow.value
            val ok = rootShell.setBootFirewallScript(
                enabled = enabled,
                proxyPort = prefs.proxyPort,
                dnsPort = prefs.dnsPort,
                globalCaptureAll = prefs.globalCaptureAll,
                interceptDnsForAll = prefs.passiveDnsMonitor,
            )
            prefsRepo.setBootDaemonEnabled(enabled && ok)
            container.statusBanner.value = when {
                !enabled -> "Auto-start after reboot turned off"
                ok -> "Auto-start after reboot is ready"
                else -> "Could not save startup script (root access needed)"
            }
        }
    }

    fun installSystemCa(bootScript: Boolean) {
        viewModelScope.launch {
            val res = caManager.installToSystemTrustStore(bootScript)
            prefsRepo.setBootCaScriptEnabled(bootScript)
            container.statusBanner.value = res.fold(
                onSuccess = { it.lastMessage.ifBlank { "HTTPS certificate installed and ready." } },
                onFailure = { it.message ?: "Could not install certificate" },
            )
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

    fun resolveBreakpoint(
        interceptId: String,
        drop: Boolean,
        method: String,
        path: String,
        statusCode: Int,
        headersJson: String,
        body: String,
    ) {
        viewModelScope.launch {
            rootShell.resolveBreakpoint(
                DaemonCommand.ResolveBreakpoint(
                    interceptId = interceptId,
                    drop = drop,
                    method = method,
                    path = path,
                    statusCode = statusCode,
                    headersJson = headersJson,
                    body = body,
                )
            )
            _activeBreakpoint.value = null
        }
    }

    private data class EnvSnapshot(
        val prefs: UserPreferences,
        val root: RootStatus,
        val daemon: DaemonRuntimeState,
        val ca: CaStatus,
        val xp: XposedStatusSnapshot,
    )
}
