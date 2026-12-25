package com.example.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeContainer
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.AppMonitorStatsEntity
import com.example.data.local.SecurityAlertEntity
import com.example.data.local.TrafficTotals
import com.example.root.DaemonRuntimeState
import com.example.root.RootStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class OverviewBucketSummary(
    val timestampMs: Long,
    val sentBytes: Long,
    val receivedBytes: Long,
    val blockedCount: Int,
    val backgroundTxBytes: Long,
    val backgroundRxBytes: Long,
    val screenOffTxBytes: Long,
)

data class OverviewUiState(
    val selectedRange: TimeRangeFilter = TimeRangeFilter.DAY,
    val searchQuery: String = "",
    val totals: TrafficTotals = TrafficTotals(0L, 0L, 0, 0, 0),
    val buckets: List<OverviewBucketSummary> = emptyList(),
    val backgroundBytes: Long = 0L,
    val screenOffTxBytes: Long = 0L,
    val topApps: List<AppMonitorStatsEntity> = emptyList(),
    val policyByUid: Map<Int, AppInspectionPolicyEntity> = emptyMap(),
    val activeAlerts: List<SecurityAlertEntity> = emptyList(),
    val rootStatus: RootStatus = RootStatus.CHECKING,
    val daemonState: DaemonRuntimeState = DaemonRuntimeState(),
)

class OverviewViewModel(
    container: BigEyeContainer,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    private val dao = container.dao
    private val rootShell = container.rootShell

    private val selectedRangeName = savedStateHandle.getStateFlow(KEY_TIME_RANGE, TimeRangeFilter.DAY.name)
    private val selectedRange = selectedRangeName.map { name ->
        runCatching { TimeRangeFilter.valueOf(name) }.getOrDefault(TimeRangeFilter.DAY)
    }
    private val searchQuery = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")

    @OptIn(ExperimentalCoroutinesApi::class)
    private val totalsFlow = selectedRange.flatMapLatest { range ->
        val since = System.currentTimeMillis() - range.durationMs
        dao.observeTrafficTotalsSince(since)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val bucketsFlow = selectedRange.flatMapLatest { range ->
        val since = System.currentTimeMillis() - range.durationMs
        if (range == TimeRangeFilter.DAY) {
            dao.observeBucketsSince(since).map { list ->
                list.map {
                    OverviewBucketSummary(
                        timestampMs = it.bucketStartMs,
                        sentBytes = it.txBytes,
                        receivedBytes = it.rxBytes,
                        blockedCount = it.blockedCount,
                        backgroundTxBytes = it.backgroundTxBytes,
                        backgroundRxBytes = it.backgroundRxBytes,
                        screenOffTxBytes = it.screenOffTxBytes,
                    )
                }
            }
        } else {
            dao.observeHourlyBucketsSince(since).map { list ->
                list.map {
                    OverviewBucketSummary(
                        timestampMs = it.hourStartMs,
                        sentBytes = it.txBytes,
                        receivedBytes = it.rxBytes,
                        blockedCount = it.blockedCount,
                        backgroundTxBytes = it.backgroundTxBytes,
                        backgroundRxBytes = it.backgroundRxBytes,
                        screenOffTxBytes = it.screenOffTxBytes,
                    )
                }
            }
        }
    }

    private val telemetryGroupFlow = combine(
        selectedRange,
        searchQuery,
        totalsFlow,
        bucketsFlow,
        dao.observeAllAppStats(),
    ) { range, query, totals, buckets, appStats ->
        val q = query.trim()
        val topApps = appStats
            .filter {
                q.isEmpty() ||
                    it.appName.contains(q, ignoreCase = true) ||
                    it.packageName.contains(q, ignoreCase = true) ||
                    it.lastDomain.contains(q, ignoreCase = true)
            }
            .sortedByDescending { it.bytesSent + it.bytesReceived }
            .take(8)
        OverviewTelemetryGroup(
            range = range,
            query = query,
            totals = totals,
            buckets = buckets,
            bgBytes = buckets.sumOf { it.backgroundTxBytes + it.backgroundRxBytes },
            screenOffTx = buckets.sumOf { it.screenOffTxBytes },
            topApps = topApps,
        )
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<OverviewUiState> = combine(
        telemetryGroupFlow,
        dao.observeAllPolicies(),
        dao.observeActiveAlerts(20),
        rootShell.rootStatus,
        rootShell.daemonState,
    ) { group, policies, alerts, rootStatus, daemonState ->
        OverviewUiState(
            selectedRange = group.range,
            searchQuery = group.query,
            totals = group.totals,
            buckets = group.buckets,
            backgroundBytes = group.bgBytes,
            screenOffTxBytes = group.screenOffTx,
            topApps = group.topApps,
            policyByUid = policies.associateBy { it.uid },
            activeAlerts = alerts,
            rootStatus = rootStatus,
            daemonState = daemonState,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), OverviewUiState())

    fun setTimeRange(range: TimeRangeFilter) {
        savedStateHandle[KEY_TIME_RANGE] = range.name
    }

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    private data class OverviewTelemetryGroup(
        val range: TimeRangeFilter,
        val query: String,
        val totals: TrafficTotals,
        val buckets: List<OverviewBucketSummary>,
        val bgBytes: Long,
        val screenOffTx: Long,
        val topApps: List<AppMonitorStatsEntity>,
    )

    companion object {
        private const val KEY_TIME_RANGE = "overview_time_range"
        private const val KEY_SEARCH_QUERY = "overview_search_query"
    }
}
