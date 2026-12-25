package com.example.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeContainer
import com.example.R
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.DomainRuleEntity
import com.example.ui.common.HostDisplayFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class LiveConnectionGroup(
    val key: String,
    val representative: ConnectionEventEntity,
    val displayHost: String,
    val protocolLabel: String,
    val hitCount: Int,
    val latestTimestamp: Long,
    val totalSent: Long,
    val totalReceived: Long,
)

data class LiveUiState(
    val searchQuery: String = "",
    val selectedChip: ConnectionFilterChip = ConnectionFilterChip.ALL,
    val livePaused: Boolean = false,
    val groups: List<LiveConnectionGroup> = emptyList(),
    val isLoading: Boolean = true,
    val blockedKeys: Set<String> = emptySet(),
    val daemonRunning: Boolean = false,
)

class LiveViewModel(
    private val container: BigEyeContainer,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    private val dao = container.dao
    private val rootShell = container.rootShell

    private val searchQuery = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")
    private val selectedChipName = savedStateHandle.getStateFlow(KEY_SELECTED_CHIP, ConnectionFilterChip.ALL.name)
    private val selectedChip = selectedChipName.map { name ->
        runCatching { ConnectionFilterChip.valueOf(name) }.getOrDefault(ConnectionFilterChip.ALL)
    }
    private val livePaused = savedStateHandle.getStateFlow(KEY_LIVE_PAUSED, false)
    private val frozenRawConnections = MutableStateFlow<List<ConnectionEventEntity>>(emptyList())

    init {
        if (livePaused.value) {
            refreshFrozenSnapshot()
        }
    }

    @OptIn(FlowPreview::class)
    private val debouncedQuery = searchQuery
        .map { it.trim() }
        .debounce(150L)
        .distinctUntilChanged()

    private val filterStateFlow = combine(
        searchQuery,
        debouncedQuery,
        selectedChip,
        livePaused,
        frozenRawConnections,
    ) { rawQuery, debounced, chip, paused, frozen ->
        LiveFilterState(rawQuery, debounced, chip, paused, frozen)
    }

    val uiState: StateFlow<LiveUiState> = combine(
        filterStateFlow,
        dao.observeRecentConnections(LIVE_BUFFER_LIMIT),
        dao.observeAllDomainRules(),
        rootShell.daemonState,
    ) { filter, recentConnections, rules, daemon ->
        val sourceEvents = if (filter.paused) filter.frozen else recentConnections
        val filtered = filterConnections(sourceEvents, filter.chip, filter.debouncedQuery)
        val grouped = groupConnections(filtered)
        val blockedKeys = rules
            .filter { it.blockTraffic }
            .map { "${it.uid}:${it.domain.lowercase(Locale.ROOT)}" }
            .toSet()

        LiveUiState(
            searchQuery = filter.rawQuery,
            selectedChip = filter.chip,
            livePaused = filter.paused,
            groups = grouped,
            isLoading = false,
            blockedKeys = blockedKeys,
            daemonRunning = daemon.running,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), LiveUiState())

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    fun setConnectionFilterChip(chip: ConnectionFilterChip) {
        savedStateHandle[KEY_SELECTED_CHIP] = chip.name
    }

    fun toggleLiveFeedPaused() {
        val next = !livePaused.value
        if (next) {
            refreshFrozenSnapshot()
        } else {
            frozenRawConnections.value = emptyList()
        }
        savedStateHandle[KEY_LIVE_PAUSED] = next
    }

    private fun refreshFrozenSnapshot() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                dao.getRecentConnections(LIVE_BUFFER_LIMIT)
            }
            frozenRawConnections.value = snapshot
        }
    }

    fun toggleDomainBlock(uid: Int, domain: String, includeSubdomains: Boolean = true) {
        viewModelScope.launch {
            val cleanDomain = domain.trim().lowercase(Locale.ROOT)
            if (cleanDomain.isBlank()) return@launch
            val existing = dao.getDomainRule(uid, cleanDomain)
            if (existing != null && existing.blockTraffic) {
                dao.deleteDomainRule(existing.id)
                container.syncDaemonIfRunning()
                container.postUndoDomain(existing, R.string.banner_unblocked_domain, cleanDomain)
                return@launch
            }
            dao.upsertDomainRule(
                DomainRuleEntity(
                    id = existing?.id ?: 0,
                    uid = uid,
                    domain = cleanDomain,
                    includeSubdomains = includeSubdomains,
                    blockTraffic = true,
                    resolvedIpsCsv = "",
                )
            )
            container.syncDaemonIfRunning()
            container.postBanner(R.string.banner_blocked_domain_dns, cleanDomain)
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
            container.syncDaemonIfRunning()
            container.postBanner(
                if (nextBlocked) R.string.banner_blocked_app_all else R.string.banner_allowed_app_all,
                packageName,
            )
        }
    }

    private data class LiveFilterState(
        val rawQuery: String,
        val debouncedQuery: String,
        val chip: ConnectionFilterChip,
        val paused: Boolean,
        val frozen: List<ConnectionEventEntity>,
    )

    companion object {
        private const val KEY_SEARCH_QUERY = "live_search_query"
        private const val KEY_SELECTED_CHIP = "live_selected_chip"
        private const val KEY_LIVE_PAUSED = "live_paused"
        private const val LIVE_BUFFER_LIMIT = 300

        internal fun filterConnections(
            events: List<ConnectionEventEntity>,
            chip: ConnectionFilterChip,
            query: String,
        ): List<ConnectionEventEntity> {
            val q = query.trim()
            return events.filter { c ->
                val matchesChip = when (chip) {
                    ConnectionFilterChip.ALL -> true
                    ConnectionFilterChip.UPLOADS -> c.bytesSent > 0L || c.remotePort in setOf(80, 443)
                    ConnectionFilterChip.UNENCRYPTED -> !c.isEncrypted && !c.protocol.equals("DNS", true)
                    ConnectionFilterChip.BLOCKED -> c.blocked
                    ConnectionFilterChip.DNS -> c.protocol.equals("DNS", true) || c.remotePort == 53
                }
                val readableHost = HostDisplayFormatter.formatReadableHost(c.domain, c.remoteIp)
                val matchesQuery = q.isEmpty() ||
                    c.domain.contains(q, ignoreCase = true) ||
                    readableHost.contains(q, ignoreCase = true) ||
                    c.remoteIp.contains(q, ignoreCase = true) ||
                    c.appName.contains(q, ignoreCase = true) ||
                    c.packageName.contains(q, ignoreCase = true)
                matchesChip && matchesQuery
            }
        }

        /**
         * Collapses repetitive socket events for the same app, destination, protocol, and block state
         * into clean grouped rows ordered by most recent activity.
         */
        internal fun groupConnections(events: List<ConnectionEventEntity>): List<LiveConnectionGroup> {
            if (events.isEmpty()) return emptyList()
            val buckets = LinkedHashMap<String, MutableGroupAccumulator>(events.size.coerceAtMost(64))
            for (event in events) {
                val displayHost = HostDisplayFormatter.formatReadableHost(event.domain, event.remoteIp)
                val protocolLabel = HostDisplayFormatter.formatProtocolLabel(
                    protocol = event.protocol,
                    port = event.remotePort,
                    isEncrypted = event.isEncrypted,
                )
                val hostKey = event.domain.trim().lowercase(Locale.ROOT)
                    .ifBlank { event.remoteIp.trim().lowercase(Locale.ROOT) }
                val groupKey = "${event.uid}|$hostKey|$protocolLabel|${event.blocked}"
                val acc = buckets[groupKey]
                if (acc == null) {
                    buckets[groupKey] = MutableGroupAccumulator(
                        key = groupKey,
                        representative = event,
                        displayHost = displayHost.ifBlank { event.remoteIp },
                        protocolLabel = protocolLabel,
                        hitCount = 1,
                        latestTimestamp = event.timestamp,
                        totalSent = event.bytesSent,
                        totalReceived = event.bytesReceived,
                    )
                } else {
                    acc.hitCount += 1
                    acc.totalSent += event.bytesSent
                    acc.totalReceived += event.bytesReceived
                    if (event.timestamp > acc.latestTimestamp) {
                        acc.latestTimestamp = event.timestamp
                        acc.representative = event
                    }
                }
            }
            return buckets.values.map { acc ->
                LiveConnectionGroup(
                    key = acc.key,
                    representative = acc.representative,
                    displayHost = acc.displayHost,
                    protocolLabel = acc.protocolLabel,
                    hitCount = acc.hitCount,
                    latestTimestamp = acc.latestTimestamp,
                    totalSent = acc.totalSent,
                    totalReceived = acc.totalReceived,
                )
            }
        }

        private class MutableGroupAccumulator(
            val key: String,
            var representative: ConnectionEventEntity,
            val displayHost: String,
            val protocolLabel: String,
            var hitCount: Int,
            var latestTimestamp: Long,
            var totalSent: Long,
            var totalReceived: Long,
        )
    }
}
