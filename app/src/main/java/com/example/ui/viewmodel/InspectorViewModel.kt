package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.BigEyeContainer
import com.example.capture.ExportFormat
import com.example.capture.ExportManager
import com.example.data.InstalledAppInfo
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.RewriteRuleEntity
import com.example.data.local.TrafficFlowEntity
import com.example.data.prefs.FeatureGuideId
import com.example.data.prefs.UserPreferences
import com.example.root.CaStatus
import com.example.root.DaemonRuntimeState
import com.example.xposed.XposedStatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class InspectorUiState(
    val searchQuery: String = "",
    val subTab: InspectorSubTab = InspectorSubTab.FLOWS,
    val selectedChip: FlowFilterChip = FlowFilterChip.ALL,
    val rules: List<RewriteRuleEntity> = emptyList(),
    val inspectedApps: List<Pair<AppInspectionPolicyEntity, InstalledAppInfo?>> = emptyList(),
    val daemonState: DaemonRuntimeState = DaemonRuntimeState(),
    val caStatus: CaStatus = CaStatus(),
    val xposedStatus: XposedStatusSnapshot = XposedStatusSnapshot(),
    val prefs: UserPreferences = UserPreferences(),
)

class InspectorViewModel(private val container: BigEyeContainer) : ViewModel() {

    private val dao = container.dao
    private val prefsRepo = container.prefsRepo
    private val appsRepo = container.appsRepo
    private val rootShell = container.rootShell
    private val caManager = container.caManager
    private val xposedMonitor = container.xposedMonitor

    private val searchQuery = MutableStateFlow("")
    private val subTab = MutableStateFlow(InspectorSubTab.FLOWS)
    private val selectedChip = MutableStateFlow(FlowFilterChip.ALL)

    @OptIn(ExperimentalCoroutinesApi::class)
    val pagedFlows: Flow<PagingData<TrafficFlowEntity>> = combine(
        selectedChip,
        searchQuery,
    ) { chip, query ->
        chip to query.trim()
    }.flatMapLatest { (chip, query) ->
        Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 20, enablePlaceholders = false),
            pagingSourceFactory = { dao.pagingFlows(chip.name, query) },
        ).flow
    }.cachedIn(viewModelScope)

    private val filterGroupFlow = combine(
        searchQuery,
        subTab,
        selectedChip,
        dao.observeRules(),
    ) { q, tab, chip, rules ->
        InspectorFilterGroup(q, tab, chip, rules)
    }

    private val inspectedGroupFlow = combine(
        dao.observeAllPolicies(),
        appsRepo.apps,
    ) { policies, apps ->
        val byUid = apps.associateBy { it.uid }
        policies.filter { it.inspectHttps }.map { p -> p to byUid[p.uid] }
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<InspectorUiState> = combine(
        filterGroupFlow,
        inspectedGroupFlow,
        rootShell.daemonState,
        caManager.caStatus,
        xposedMonitor.status,
        prefsRepo.preferencesFlow,
    ) { values ->
        val fg = values[0] as InspectorFilterGroup
        @Suppress("UNCHECKED_CAST")
        val inspected = values[1] as List<Pair<AppInspectionPolicyEntity, InstalledAppInfo?>>
        val daemon = values[2] as DaemonRuntimeState
        val ca = values[3] as CaStatus
        val xp = values[4] as XposedStatusSnapshot
        val prefs = values[5] as UserPreferences
        InspectorUiState(
            searchQuery = fg.query,
            subTab = fg.tab,
            selectedChip = fg.chip,
            rules = fg.rules,
            inspectedApps = inspected,
            daemonState = daemon,
            caStatus = ca,
            xposedStatus = xp,
            prefs = prefs,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), InspectorUiState())

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setInspectorSubTab(tab: InspectorSubTab) {
        subTab.value = tab
    }

    fun setFlowFilterChip(chip: FlowFilterChip) {
        selectedChip.value = chip
    }

    fun toggleGlobalCaptureAll(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setGlobalCaptureAll(enabled)
            container.syncDaemonIfRunning()
        }
    }

    fun setPcapCaptureEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setPcapCaptureEnabled(enabled)
            container.syncDaemonIfRunning()
        }
    }

    fun markGuideSeen(guide: FeatureGuideId) {
        viewModelScope.launch { prefsRepo.markGuideSeen(guide) }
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

    fun syncCaToLsposed() {
        viewModelScope.launch {
            val (certPem, _) = caManager.ensureRootCa()
            val synced = xposedMonitor.syncCaCertPem(certPem)
            xposedMonitor.refresh()
            container.statusBanner.value = if (synced) {
                val scopedCount = xposedMonitor.status.value.scopedPackages.size
                if (scopedCount > 0) {
                    "Certificate synced to LSPosed for $scopedCount selected apps."
                } else {
                    "Certificate synced. Now check your target apps inside LSPosed Manager."
                }
            } else {
                "LSPosed isn't active yet. Enable the BigEye module in LSPosed Manager first."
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

    fun regenerateRootCa() {
        viewModelScope.launch {
            val (cert, key) = caManager.regenerateRootCa()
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
                )
            }
            container.statusBanner.value = if (synced) {
                "Generated new Root CA and synced to LSPosed."
            } else {
                "Generated new Root CA. Sync in LSPosed or mount System CA."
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

    fun exportCaptures(context: Context, format: ExportFormat) {
        viewModelScope.launch {
            val fileResult = withContext(Dispatchers.IO) {
                runCatching {
                    val flows = dao.getRecentFlows(500)
                    val conns = dao.getRecentConnections(500)
                    val livePcap = if (rootShell.daemonState.value.pcapActive) rootShell.livePcapFile else null
                    ExportManager.writeExportFile(context, format, flows, conns, livePcap)
                }
            }
            fileResult.onSuccess { file ->
                ExportManager.shareFile(context, file, format.mimeType, "Export ${format.label}")
            }.onFailure { err ->
                container.statusBanner.value = "Export failed: ${err.message}"
            }
        }
    }

    suspend fun getCaCertPem(): String = caManager.ensureRootCa().first

    private data class InspectorFilterGroup(
        val query: String,
        val tab: InspectorSubTab,
        val chip: FlowFilterChip,
        val rules: List<RewriteRuleEntity>,
    )
}
