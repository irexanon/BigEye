package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeApplication
import com.example.daemon.DaemonCommand
import com.example.daemon.DaemonEvent
import com.example.data.InstalledAppInfo
import com.example.data.local.AppDomainStatsEntity
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.AppMonitorStatsEntity
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.DomainRuleEntity
import com.example.data.local.RewriteRuleEntity
import com.example.data.local.TrafficBucketEntity
import com.example.data.local.TrafficFlowEntity
import com.example.data.local.TrafficTotals
import com.example.data.prefs.ThemeMode
import com.example.data.prefs.UserPreferences
import com.example.root.CaStatus
import com.example.root.DaemonRuntimeState
import com.example.root.RootStatus
import com.example.ui.common.encodeHeadersMap
import com.example.xposed.XposedStatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress

enum class TimeRangeFilter(val durationMs: Long?) {
    ONE_HOUR(3_600_000L),
    TWENTY_FOUR_HOURS(86_400_000L),
    SEVEN_DAYS(7L * 86_400_000L),
    ALL(null),
}

enum class AppFilterMode {
    ALL,
    ACTIVE,
    INSPECTED,
    BLOCKED,
    SYSTEM,
}

enum class AppSortMode {
    TOTAL_BYTES,
    SENT_BYTES,
    RECENT,
    NAME,
}

enum class ActivitySubTab {
    CONNECTIONS,
    HTTPS_FLOWS,
}

enum class InspectorSubTab {
    FLOWS,
    RULES,
    CA_SETUP,
}

enum class ConnectionFilterChip {
    ALL,
    BLOCKED,
    ALLOWED,
    DNS,
}

enum class FlowFilterChip {
    ALL,
    HTTPS,
    WEBSOCKET,
    ERRORS,
    PINNING,
    REWRITTEN,
}

data class ReplayResultState(
    val isLoading: Boolean = false,
    val statusCode: Int? = null,
    val durationMs: Long = 0L,
    val headersText: String = "",
    val bodyText: String = "",
    val error: String? = null,
)

class BigEyeViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as BigEyeApplication).container
    private val dao = container.dao
    private val prefsRepo = container.prefsRepo
    private val appsRepo = container.appsRepo
    private val rootShell = container.rootShell
    private val caManager = container.caManager
    private val xposedMonitor = container.xposedMonitor

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000L),
        UserPreferences(),
    )

    val rootStatus: StateFlow<RootStatus> = rootShell.rootStatus
    val daemonState: StateFlow<DaemonRuntimeState> = rootShell.daemonState
    val caStatus: StateFlow<CaStatus> = caManager.caStatus
    val xposedStatus: StateFlow<XposedStatusSnapshot> = xposedMonitor.status
    val installedApps: StateFlow<List<InstalledAppInfo>> = appsRepo.apps

    val isCaTrusted: StateFlow<Boolean> = combine(caStatus, xposedStatus) { ca, xp ->
        ca.isReadyForMitm || (xp.isServiceBound && xp.caSyncedToLsposed && xp.scopedPackages.isNotEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    private val _selectedRange = MutableStateFlow(TimeRangeFilter.TWENTY_FOUR_HOURS)
    val selectedRange: StateFlow<TimeRangeFilter> = _selectedRange.asStateFlow()

    private val _overviewSearchQuery = MutableStateFlow("")
    val overviewSearchQuery: StateFlow<String> = _overviewSearchQuery.asStateFlow()

    private val _appSearchQuery = MutableStateFlow("")
    val appSearchQuery: StateFlow<String> = _appSearchQuery.asStateFlow()

    private val _appFilterMode = MutableStateFlow(AppFilterMode.ALL)
    val appFilterMode: StateFlow<AppFilterMode> = _appFilterMode.asStateFlow()

    private val _appSortMode = MutableStateFlow(AppSortMode.TOTAL_BYTES)
    val appSortMode: StateFlow<AppSortMode> = _appSortMode.asStateFlow()

    private val _activitySubTab = MutableStateFlow(ActivitySubTab.CONNECTIONS)
    val activitySubTab: StateFlow<ActivitySubTab> = _activitySubTab.asStateFlow()

    private val _inspectorSubTab = MutableStateFlow(InspectorSubTab.FLOWS)
    val inspectorSubTab: StateFlow<InspectorSubTab> = _inspectorSubTab.asStateFlow()

    private val _connectionFilterChip = MutableStateFlow(ConnectionFilterChip.ALL)
    val connectionFilterChip: StateFlow<ConnectionFilterChip> = _connectionFilterChip.asStateFlow()

    private val _flowSearchQuery = MutableStateFlow("")
    val flowSearchQuery: StateFlow<String> = _flowSearchQuery.asStateFlow()

    private val _flowFilterChip = MutableStateFlow(FlowFilterChip.ALL)
    val flowFilterChip: StateFlow<FlowFilterChip> = _flowFilterChip.asStateFlow()

    private val _iptablesDiagnostics = MutableStateFlow("")
    val iptablesDiagnostics: StateFlow<String> = _iptablesDiagnostics.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _activeBreakpoint = MutableStateFlow<DaemonEvent.BreakpointPaused?>(null)
    val activeBreakpoint: StateFlow<DaemonEvent.BreakpointPaused?> = _activeBreakpoint.asStateFlow()

    private val _replayResult = MutableStateFlow(ReplayResultState())
    val replayResult: StateFlow<ReplayResultState> = _replayResult.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val trafficTotals: StateFlow<TrafficTotals> = _selectedRange.flatMapLatest { range ->
        val since = range.durationMs?.let { System.currentTimeMillis() - it } ?: 0L
        dao.observeTrafficTotalsSince(since)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000L),
        TrafficTotals(0L, 0L, 0, 0, 0),
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val timelineBuckets: StateFlow<List<TrafficBucketEntity>> = _selectedRange.flatMapLatest { range ->
        val since = range.durationMs?.let { System.currentTimeMillis() - it }
            ?: (System.currentTimeMillis() - 7L * 86_400_000L)
        dao.observeBucketsSince(since)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val timelineFlows: StateFlow<List<TrafficFlowEntity>> = _selectedRange.flatMapLatest { range ->
        val since = range.durationMs?.let { System.currentTimeMillis() - it }
            ?: (System.currentTimeMillis() - 86_400_000L)
        dao.observeFlowsSince(since)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val appStats: StateFlow<List<AppMonitorStatsEntity>> = dao.observeAllAppStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val policies: StateFlow<List<AppInspectionPolicyEntity>> = dao.observeAllPolicies()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val domainRules: StateFlow<List<DomainRuleEntity>> = dao.observeAllDomainRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val recentConnections: StateFlow<List<ConnectionEventEntity>> = dao.observeRecentConnections(500)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val filteredConnections: StateFlow<List<ConnectionEventEntity>> = combine(
        recentConnections,
        _flowSearchQuery,
        _connectionFilterChip,
    ) { conns, query, chip ->
        conns.filter { c ->
            val matchesChip = when (chip) {
                ConnectionFilterChip.ALL -> true
                ConnectionFilterChip.BLOCKED -> c.blocked
                ConnectionFilterChip.ALLOWED -> !c.blocked
                ConnectionFilterChip.DNS -> c.protocol.equals("DNS", ignoreCase = true)
            }
            val q = query.trim()
            val matchesQuery = q.isEmpty() ||
                c.domain.contains(q, ignoreCase = true) ||
                c.remoteIp.contains(q, ignoreCase = true) ||
                c.appName.contains(q, ignoreCase = true) ||
                c.packageName.contains(q, ignoreCase = true)
            matchesChip && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val recentFlows: StateFlow<List<TrafficFlowEntity>> = dao.observeRecentFlows(500)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val rules: StateFlow<List<RewriteRuleEntity>> = dao.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val filteredFlows: StateFlow<List<TrafficFlowEntity>> = combine(
        recentFlows,
        _flowSearchQuery,
        _flowFilterChip,
    ) { flows, query, chip ->
        flows.filter { f ->
            val matchesChip = when (chip) {
                FlowFilterChip.ALL -> true
                FlowFilterChip.HTTPS -> f.scheme == "https"
                FlowFilterChip.WEBSOCKET -> f.isWebSocket
                FlowFilterChip.ERRORS -> f.statusCode >= 400 || f.isPinnedError
                FlowFilterChip.PINNING -> f.isPinnedError
                FlowFilterChip.REWRITTEN -> f.isRewritten
            }
            val q = query.trim()
            val matchesQuery = q.isEmpty() ||
                f.host.contains(q, ignoreCase = true) ||
                f.path.contains(q, ignoreCase = true) ||
                f.method.contains(q, ignoreCase = true) ||
                f.appName.contains(q, ignoreCase = true) ||
                f.packageName.contains(q, ignoreCase = true)
            matchesChip && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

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
        _statusBanner.value = null
    }

    fun setTimeRange(range: TimeRangeFilter) {
        _selectedRange.value = range
    }

    fun setOverviewSearchQuery(q: String) {
        _overviewSearchQuery.value = q
    }

    fun setAppSearchQuery(q: String) {
        _appSearchQuery.value = q
    }

    fun setAppFilterMode(mode: AppFilterMode) {
        _appFilterMode.value = mode
    }

    fun setAppSortMode(mode: AppSortMode) {
        _appSortMode.value = mode
    }

    fun setActivitySubTab(tab: ActivitySubTab) {
        _activitySubTab.value = tab
    }

    fun setInspectorSubTab(tab: InspectorSubTab) {
        _inspectorSubTab.value = tab
    }

    fun setConnectionFilterChip(chip: ConnectionFilterChip) {
        _connectionFilterChip.value = chip
    }

    fun setFlowSearchQuery(q: String) {
        _flowSearchQuery.value = q
    }

    fun setFlowFilterChip(chip: FlowFilterChip) {
        _flowFilterChip.value = chip
    }

    fun observeAppStats(uid: Int): Flow<AppMonitorStatsEntity?> = dao.observeAppStats(uid)
    fun observePolicyForUid(uid: Int): Flow<AppInspectionPolicyEntity?> = dao.observePolicyForUid(uid)
    fun observeDomainsForUid(uid: Int): Flow<List<AppDomainStatsEntity>> = dao.observeDomainsForUid(uid)
    fun observeDomainRulesForUid(uid: Int): Flow<List<DomainRuleEntity>> = dao.observeDomainRulesForUid(uid)
    fun observeConnectionsForUid(uid: Int): Flow<List<ConnectionEventEntity>> = dao.observeConnectionsForUid(uid, 300)
    fun observeBucketsForUid(uid: Int, sinceMs: Long): Flow<List<TrafficBucketEntity>> =
        dao.observeBucketsForUidSince(uid, sinceMs)
    fun observeFlowsForUid(uid: Int): Flow<List<TrafficFlowEntity>> = dao.observeFlowsForUid(uid, 200)
    fun observeFlowById(flowId: Long): Flow<TrafficFlowEntity?> = dao.observeFlowById(flowId)

    fun completeOnboarding() {
        viewModelScope.launch {
            prefsRepo.setOnboardingCompleted(true)
        }
    }

    fun reopenOnboarding() {
        viewModelScope.launch {
            prefsRepo.setOnboardingCompleted(false)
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
                _iptablesDiagnostics.value = rootShell.fetchIptablesDiagnostics()
            } else {
                _iptablesDiagnostics.value = "Root shell unavailable"
            }
        }
    }

    fun toggleRootEngine() {
        viewModelScope.launch {
            if (daemonState.value.running) {
                rootShell.stopEngine()
                _statusBanner.value = "Root monitor & firewall daemon stopped"
            } else {
                val prefs = preferences.value
                val (certPem, keyPem) = caManager.ensureRootCa()
                val syncedToLsposed = xposedMonitor.syncCaCertPem(certPem)
                val safeLsposedReady = xposedStatus.value.isServiceBound && syncedToLsposed && xposedStatus.value.scopedPackages.isNotEmpty()
                val needsHttpsCa = prefs.globalCaptureAll || dao.getAllPolicies().any { it.inspectHttps }
                if (needsHttpsCa && prefs.autoInstallCa && !caStatus.value.isReadyForMitm && !safeLsposedReady) {
                    val caRes = caManager.installToSystemTrustStore(prefs.bootCaScriptEnabled)
                    if (caRes.isFailure) {
                        _statusBanner.value = "System CA mount failed: ${caRes.exceptionOrNull()?.message ?: "unknown error"}. Passive monitor started without CA."
                    }
                }
                val result = rootShell.startEngine(
                    proxyPort = prefs.proxyPort,
                    dnsPort = prefs.dnsPort,
                    globalCaptureAll = prefs.globalCaptureAll,
                    interceptDnsForAll = prefs.passiveDnsMonitor,
                    caCertPem = certPem,
                    caKeyPem = keyPem,
                )
                result.onSuccess {
                    _statusBanner.value = if (needsHttpsCa) {
                        "BigEye passive monitor + HTTPS inspector active"
                    } else {
                        "BigEye passive monitor & firewall active"
                    }
                    _iptablesDiagnostics.value = rootShell.fetchIptablesDiagnostics()
                }.onFailure { err ->
                    _statusBanner.value = err.message ?: "Failed to start root engine"
                }
            }
        }
    }

    fun toggleAppNetworkBlock(uid: Int, packageName: String) {
        viewModelScope.launch {
            val current = dao.getPolicyForUid(uid)
            val nextBlocked = !(current?.blockNetwork ?: false)
            dao.upsertPolicy(
                (current ?: AppInspectionPolicyEntity(uid = uid, packageName = packageName))
                    .copy(blockNetwork = nextBlocked, updatedAt = System.currentTimeMillis())
            )
            syncDaemonIfRunning()
            _statusBanner.value = if (nextBlocked) {
                "Blocked all network access for $packageName"
            } else {
                "Restored network access for $packageName"
            }
        }
    }

    fun toggleAppHttpsInspect(uid: Int, packageName: String) {
        viewModelScope.launch {
            val current = dao.getPolicyForUid(uid)
            val nextInspect = !(current?.inspectHttps ?: false)
            dao.upsertPolicy(
                (current ?: AppInspectionPolicyEntity(uid = uid, packageName = packageName))
                    .copy(inspectHttps = nextInspect, updatedAt = System.currentTimeMillis())
            )
            val xp = xposedStatus.value
            val trustReady = caStatus.value.isReadyForMitm || (xp.isServiceBound && xp.caSyncedToLsposed && xp.scopedPackages.isNotEmpty())
            if (nextInspect && !trustReady) {
                _statusBanner.value = if (xp.isServiceBound) {
                    "HTTPS inspection enabled for $packageName. Add $packageName to BigEye scope in LSPosed Manager for safe in-memory CA trust."
                } else {
                    "HTTPS inspection enabled for $packageName. Enable BigEye in LSPosed Manager (Safe Mode) or mount Conscrypt CA."
                }
            } else {
                _statusBanner.value = if (nextInspect) {
                    "HTTPS inspection enabled for $packageName"
                } else {
                    "HTTPS inspection disabled for $packageName"
                }
            }
            syncDaemonIfRunning()
        }
    }

    fun updateAppPolicy(
        uid: Int,
        packageName: String,
        inspectHttps: Boolean,
        dropQuic: Boolean,
        blockNetwork: Boolean,
        bypassPinningHint: Boolean,
    ) {
        viewModelScope.launch {
            dao.upsertPolicy(
                AppInspectionPolicyEntity(
                    uid = uid,
                    packageName = packageName,
                    inspectHttps = inspectHttps,
                    dropQuic = dropQuic,
                    blockNetwork = blockNetwork,
                    bypassPinningHint = bypassPinningHint,
                    updatedAt = System.currentTimeMillis(),
                )
            )
            xposedMonitor.setPackageUnpinEnabled(packageName, bypassPinningHint)
            syncDaemonIfRunning()
        }
    }

    fun toggleDomainBlock(uid: Int, domain: String, includeSubdomains: Boolean = true) {
        viewModelScope.launch {
            val cleanDomain = domain.trim().lowercase()
            if (cleanDomain.isBlank()) return@launch
            val existing = dao.getDomainRule(uid, cleanDomain)
            if (existing != null && existing.blockTraffic) {
                dao.deleteDomainRule(existing.id)
                syncDaemonIfRunning()
                _statusBanner.value = "Unblocked $cleanDomain"
                return@launch
            }

            // Resolve literal IPs on IO so ip{,6}tables immediately drops existing connections too
            val resolvedIps = withContext(Dispatchers.IO) {
                runCatching {
                    InetAddress.getAllByName(cleanDomain)
                        .mapNotNull { it.hostAddress }
                        .distinct()
                }.getOrDefault(emptyList())
            }
            val sharedDomains = if (resolvedIps.isNotEmpty()) {
                dao.findDomainsSharingIps(resolvedIps).filterNot { it.equals(cleanDomain, ignoreCase = true) }
            } else {
                emptyList()
            }

            dao.upsertDomainRule(
                DomainRuleEntity(
                    id = existing?.id ?: 0,
                    uid = uid,
                    domain = cleanDomain,
                    includeSubdomains = includeSubdomains,
                    blockTraffic = true,
                    resolvedIpsCsv = resolvedIps.joinToString(","),
                )
            )
            syncDaemonIfRunning()
            _statusBanner.value = if (sharedDomains.isNotEmpty()) {
                "Blocked $cleanDomain (note: CDN IP shared with ${sharedDomains.take(2).joinToString()})"
            } else {
                "Blocked $cleanDomain for this app"
            }
        }
    }

    fun deleteDomainRule(id: Long) {
        viewModelScope.launch {
            dao.deleteDomainRule(id)
            syncDaemonIfRunning()
        }
    }

    fun toggleGlobalCaptureAll(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setGlobalCaptureAll(enabled)
            val prefs = preferences.value.copy(globalCaptureAll = enabled)
            rootShell.syncPolicyAndRules(
                proxyPort = prefs.proxyPort,
                dnsPort = prefs.dnsPort,
                globalCaptureAll = enabled,
                interceptDnsForAll = prefs.passiveDnsMonitor,
            )
        }
    }

    fun setPassiveDnsMonitor(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setPassiveDnsMonitor(enabled)
            val prefs = preferences.value.copy(passiveDnsMonitor = enabled)
            rootShell.syncPolicyAndRules(
                proxyPort = prefs.proxyPort,
                dnsPort = prefs.dnsPort,
                globalCaptureAll = prefs.globalCaptureAll,
                interceptDnsForAll = enabled,
            )
        }
    }

    fun setBootDaemonEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val prefs = preferences.value
            val ok = rootShell.setBootFirewallScript(
                enabled = enabled,
                proxyPort = prefs.proxyPort,
                dnsPort = prefs.dnsPort,
                globalCaptureAll = prefs.globalCaptureAll,
                interceptDnsForAll = prefs.passiveDnsMonitor,
            )
            prefsRepo.setBootDaemonEnabled(enabled && ok)
            _statusBanner.value = when {
                !enabled -> "Removed boot firewall persistence script"
                ok -> "Installed boot firewall script in /data/adb/service.d"
                else -> "Could not write /data/adb/service.d (root required)"
            }
        }
    }

    fun saveRule(rule: RewriteRuleEntity) {
        viewModelScope.launch {
            dao.upsertRule(rule)
            syncDaemonIfRunning()
        }
    }

    fun toggleRule(id: Long, enabled: Boolean) {
        viewModelScope.launch {
            dao.setRuleEnabled(id, enabled)
            syncDaemonIfRunning()
        }
    }

    fun deleteRule(id: Long) {
        viewModelScope.launch {
            dao.deleteRule(id)
            syncDaemonIfRunning()
        }
    }

    fun installSystemCa(bootScript: Boolean) {
        viewModelScope.launch {
            val res = caManager.installToSystemTrustStore(bootScript)
            prefsRepo.setBootCaScriptEnabled(bootScript)
            _statusBanner.value = res.fold(
                onSuccess = { it.lastMessage.ifBlank { "System CA mounted into Conscrypt APEX" } },
                onFailure = { it.message ?: "CA install failed" },
            )
        }
    }

    fun removeSystemCa() {
        viewModelScope.launch {
            val res = caManager.removeFromSystemTrustStore()
            prefsRepo.setBootCaScriptEnabled(false)
            _statusBanner.value = res.getOrNull()?.lastMessage ?: "System CA removed"
        }
    }

    fun syncCaToLsposed() {
        viewModelScope.launch {
            val (certPem, _) = caManager.ensureRootCa()
            val synced = xposedMonitor.syncCaCertPem(certPem)
            xposedMonitor.refresh()
            _statusBanner.value = if (synced) {
                val scopedCount = xposedStatus.value.scopedPackages.size
                if (scopedCount > 0) {
                    "Root CA synced to LSPosed ($scopedCount scoped apps). Force-stop target apps if already open."
                } else {
                    "Root CA synced to LSPosed. Tick target apps in LSPosed Manager to trust safely in memory."
                }
            } else {
                "LSPosed XposedService not bound yet. Enable BigEye module in LSPosed Manager first."
            }
        }
    }

    fun regenerateRootCa() {
        viewModelScope.launch {
            val (cert, key) = caManager.regenerateRootCa()
            val synced = xposedMonitor.syncCaCertPem(cert)
            val prefs = preferences.value
            if (daemonState.value.running) {
                rootShell.syncPolicyAndRules(
                    proxyPort = prefs.proxyPort,
                    dnsPort = prefs.dnsPort,
                    globalCaptureAll = prefs.globalCaptureAll,
                    interceptDnsForAll = prefs.passiveDnsMonitor,
                    caCertPem = cert,
                    caKeyPem = key,
                )
            }
            _statusBanner.value = if (synced) {
                "Regenerated Root CA & synced to LSPosed. Restart scoped apps to apply."
            } else {
                "Regenerated Root CA. Sync in LSPosed or re-mount APEX to trust."
            }
        }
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

    fun replayRequest(
        method: String,
        url: String,
        headersText: String,
        body: String,
    ) {
        viewModelScope.launch {
            _replayResult.value = ReplayResultState(isLoading = true)
            val start = System.currentTimeMillis()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val headerLines = headersText.lines().filter { it.contains(":") }
                    val headersMap = LinkedHashMap<String, String>()
                    for (line in headerLines) {
                        val idx = line.indexOf(':')
                        val k = line.substring(0, idx).trim()
                        val v = line.substring(idx + 1).trim()
                        if (k.isNotEmpty()) headersMap[k] = v
                    }
                    val ct = headersMap.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
                    val requiresBody = method.uppercase() in setOf("POST", "PUT", "PATCH", "DELETE")
                    val reqBody = when {
                        body.isNotEmpty() -> body.toRequestBody(ct?.toMediaTypeOrNull())
                        requiresBody -> ByteArray(0).toRequestBody(ct?.toMediaTypeOrNull())
                        else -> null
                    }
                    val builder = Request.Builder().url(url.trim()).method(method.uppercase(), reqBody)
                    for ((k, v) in headersMap) {
                        if (!k.equals("Content-Length", true) && !k.equals("Host", true)) {
                            builder.addHeader(k, v)
                        }
                    }
                    container.replayClient.newCall(builder.build()).execute().use { resp ->
                        val resHeaders = StringBuilder()
                        val resHeaderMap = LinkedHashMap<String, String>()
                        for (i in 0 until resp.headers.size) {
                            val name = resp.headers.name(i)
                            val value = resp.headers.value(i)
                            resHeaders.append("$name: $value\n")
                            resHeaderMap[name] = value
                        }
                        val respBody = resp.body?.string().orEmpty()
                        val parsedUri = resp.request.url
                        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        dao.recordFlowWithAggregates(
                            TrafficFlowEntity(
                                uid = android.os.Process.myUid(),
                                packageName = getApplication<Application>().packageName,
                                appName = "BigEye Replay",
                                protocol = if (parsedUri.isHttps) "HTTPS" else "HTTP",
                                method = method.uppercase(),
                                scheme = parsedUri.scheme,
                                host = parsedUri.host,
                                port = parsedUri.port,
                                path = parsedUri.encodedPath + (parsedUri.encodedQuery?.let { "?$it" } ?: ""),
                                statusCode = resp.code,
                                requestHeadersJson = encodeHeadersMap(headersMap),
                                requestBody = body,
                                responseHeadersJson = encodeHeadersMap(resHeaderMap),
                                responseBody = respBody,
                                contentType = resHeaderMap["Content-Type"] ?: "",
                                bytesSent = body.length.toLong(),
                                bytesReceived = respBody.length.toLong(),
                                durationMs = elapsed,
                                tlsStatus = if (parsedUri.isHttps) "DECRYPTED" else "PLAIN",
                                isPinnedError = false,
                                isRewritten = false,
                                isWebSocket = false,
                                timestamp = start,
                            ),
                            isSystem = false,
                        )
                        ReplayResultState(
                            isLoading = false,
                            statusCode = resp.code,
                            durationMs = elapsed,
                            headersText = resHeaders.toString().trim(),
                            bodyText = respBody,
                        )
                    }
                }
            }
            _replayResult.value = result.getOrElse { err ->
                ReplayResultState(
                    isLoading = false,
                    error = err.message ?: "Replay failed",
                )
            }
        }
    }

    fun resetReplayResult() {
        _replayResult.value = ReplayResultState()
    }

    fun clearCapturedData() {
        viewModelScope.launch {
            dao.clearFlows()
            dao.clearBuckets()
            dao.clearConnectionEvents()
            dao.clearAppStats()
            dao.clearDomainStats()
            _statusBanner.value = "Cleared captured traffic, connections, and stats"
        }
    }

    fun launchApp(packageName: String): Boolean = appsRepo.launchApp(packageName)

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

    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    fun setUseDynamicColor(enabled: Boolean) = viewModelScope.launch { prefsRepo.setUseDynamicColor(enabled) }
    fun setShowSystemApps(show: Boolean) = viewModelScope.launch { prefsRepo.setShowSystemApps(show) }
    fun setAutoInstallCa(enabled: Boolean) = viewModelScope.launch { prefsRepo.setAutoInstallCa(enabled) }
    fun setProxyPort(port: Int) = viewModelScope.launch { prefsRepo.setProxyPort(port) }
    fun setDnsPort(port: Int) = viewModelScope.launch { prefsRepo.setDnsPort(port) }

    private suspend fun syncDaemonIfRunning() {
        val prefs = preferences.value
        rootShell.syncPolicyAndRules(
            proxyPort = prefs.proxyPort,
            dnsPort = prefs.dnsPort,
            globalCaptureAll = prefs.globalCaptureAll,
            interceptDnsForAll = prefs.passiveDnsMonitor,
        )
    }
}
