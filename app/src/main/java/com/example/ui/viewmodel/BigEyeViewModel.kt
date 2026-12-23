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
import com.example.data.local.RewriteRuleEntity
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

enum class TimeRangeFilter(val durationMs: Long?) {
    ONE_HOUR(3_600_000L),
    TWENTY_FOUR_HOURS(86_400_000L),
    SEVEN_DAYS(7L * 86_400_000L),
    ALL(null),
}

enum class AppFilterMode {
    ALL,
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

    private val _selectedRange = MutableStateFlow(TimeRangeFilter.TWENTY_FOUR_HOURS)
    val selectedRange: StateFlow<TimeRangeFilter> = _selectedRange.asStateFlow()

    private val _appSearchQuery = MutableStateFlow("")
    val appSearchQuery: StateFlow<String> = _appSearchQuery.asStateFlow()

    private val _appFilterMode = MutableStateFlow(AppFilterMode.ALL)
    val appFilterMode: StateFlow<AppFilterMode> = _appFilterMode.asStateFlow()

    private val _appSortMode = MutableStateFlow(AppSortMode.TOTAL_BYTES)
    val appSortMode: StateFlow<AppSortMode> = _appSortMode.asStateFlow()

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
        TrafficTotals(0L, 0L, 0, 0),
    )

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

    fun setAppSearchQuery(q: String) {
        _appSearchQuery.value = q
    }

    fun setAppFilterMode(mode: AppFilterMode) {
        _appFilterMode.value = mode
    }

    fun setAppSortMode(mode: AppSortMode) {
        _appSortMode.value = mode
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
    fun observeFlowsForUid(uid: Int): Flow<List<TrafficFlowEntity>> = dao.observeFlowsForUid(uid, 200)
    fun observeFlowById(flowId: Long): Flow<TrafficFlowEntity?> = dao.observeFlowById(flowId)

    fun refreshDiagnostics() {
        viewModelScope.launch {
            appsRepo.refresh()
            xposedMonitor.refresh()
            val hasRoot = rootShell.checkRootAccess()
            if (hasRoot) {
                caManager.refreshStatus()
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
                _statusBanner.value = "Root engine stopped and iptables restored"
            } else {
                val prefs = preferences.value
                val (certPem, keyPem) = caManager.ensureRootCa()
                if (prefs.autoInstallCa && !caStatus.value.installedInApex) {
                    caManager.installToSystemTrustStore(prefs.bootCaScriptEnabled)
                }
                val result = rootShell.startEngine(
                    proxyPort = prefs.proxyPort,
                    dnsPort = prefs.dnsPort,
                    globalCaptureAll = prefs.globalCaptureAll,
                    caCertPem = certPem,
                    caKeyPem = keyPem,
                )
                result.onSuccess {
                    _statusBanner.value = "BigEye root engine active on port ${prefs.proxyPort}"
                    _iptablesDiagnostics.value = rootShell.fetchIptablesDiagnostics()
                }.onFailure { err ->
                    _statusBanner.value = err.message ?: "Failed to start root engine"
                }
            }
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
                )
            )
            syncDaemonIfRunning()
        }
    }

    fun toggleGlobalCaptureAll(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setGlobalCaptureAll(enabled)
            val prefs = preferences.value.copy(globalCaptureAll = enabled)
            rootShell.syncPolicyAndRules(prefs.proxyPort, prefs.dnsPort, enabled)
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

    fun regenerateRootCa() {
        viewModelScope.launch {
            val (cert, key) = caManager.regenerateRootCa()
            val prefs = preferences.value
            if (daemonState.value.running) {
                rootShell.syncPolicyAndRules(prefs.proxyPort, prefs.dnsPort, prefs.globalCaptureAll, cert, key)
            }
            _statusBanner.value = "Regenerated Root CA. Re-install to Conscrypt APEX to trust."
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
            dao.clearAppStats()
            dao.clearDomainStats()
            _statusBanner.value = "Cleared captured flows and statistics"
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
        )
    }
}
