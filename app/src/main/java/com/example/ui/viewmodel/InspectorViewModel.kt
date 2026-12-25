package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.BigEyeContainer
import com.example.R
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
import com.example.util.runSuspendCatching
import com.example.xposed.XposedStatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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

class InspectorViewModel(
    private val container: BigEyeContainer,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    private val dao = container.dao
    private val prefsRepo = container.prefsRepo
    private val appsRepo = container.appsRepo
    private val rootShell = container.rootShell
    private val caManager = container.caManager
    private val xposedMonitor = container.xposedMonitor

    private val searchQuery = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")
    private val subTab = savedStateHandle.getStateFlow(KEY_SUB_TAB, InspectorSubTab.FLOWS.name).map { name ->
        runCatching { InspectorSubTab.valueOf(name) }.getOrDefault(InspectorSubTab.FLOWS)
    }
    private val selectedChip = savedStateHandle.getStateFlow(KEY_SELECTED_CHIP, FlowFilterChip.ALL.name).map { name ->
        runCatching { FlowFilterChip.valueOf(name) }.getOrDefault(FlowFilterChip.ALL)
    }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    val pagedFlows: Flow<PagingData<TrafficFlowEntity>> = combine(
        selectedChip,
        searchQuery.map { it.trim() }.debounce(200L).distinctUntilChanged(),
    ) { chip, query ->
        chip to query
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

    private val envGroupFlow = combine(
        rootShell.daemonState,
        caManager.caStatus,
        xposedMonitor.status,
        prefsRepo.preferencesFlow,
    ) { daemon, ca, xp, prefs ->
        InspectorEnvGroup(daemon, ca, xp, prefs)
    }

    val uiState: StateFlow<InspectorUiState> = combine(
        filterGroupFlow,
        inspectedGroupFlow,
        envGroupFlow,
    ) { fg, inspected, env ->
        InspectorUiState(
            searchQuery = fg.query,
            subTab = fg.tab,
            selectedChip = fg.chip,
            rules = fg.rules,
            inspectedApps = inspected,
            daemonState = env.daemon,
            caStatus = env.ca,
            xposedStatus = env.xp,
            prefs = env.prefs,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), InspectorUiState())

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    fun setInspectorSubTab(tab: InspectorSubTab) {
        savedStateHandle[KEY_SUB_TAB] = tab.name
    }

    fun setFlowFilterChip(chip: FlowFilterChip) {
        savedStateHandle[KEY_SELECTED_CHIP] = chip.name
    }

    fun toggleGlobalCaptureAll(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setGlobalCaptureAll(enabled)
            if (enabled) {
                container.ensureCaReadyForHttpsCapture()
            }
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
                runSuspendCatching {
                    val flows = dao.getRecentFlows(500)
                    val conns = dao.getRecentConnections(500)
                    val livePcap = if (rootShell.daemonState.value.pcapActive) rootShell.livePcapFile else null
                    ExportManager.writeExportFile(context, format, flows, conns, livePcap)
                }
            }
            fileResult.onSuccess { file ->
                ExportManager.shareFile(context, file, format.mimeType, "Export ${format.label}")
            }.onFailure { err ->
                container.postBanner(
                    R.string.banner_export_failed,
                    err.message ?: container.getString(R.string.banner_unknown_error),
                )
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

    private data class InspectorEnvGroup(
        val daemon: DaemonRuntimeState,
        val ca: CaStatus,
        val xp: XposedStatusSnapshot,
        val prefs: UserPreferences,
    )

    companion object {
        private const val KEY_SEARCH_QUERY = "inspector_search_query"
        private const val KEY_SUB_TAB = "inspector_sub_tab"
        private const val KEY_SELECTED_CHIP = "inspector_selected_chip"
    }
}
