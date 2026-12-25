package com.example.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.BigEyeContainer
import com.example.R
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.DomainRuleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LiveUiState(
    val searchQuery: String = "",
    val selectedChip: ConnectionFilterChip = ConnectionFilterChip.ALL,
    val livePaused: Boolean = false,
    val frozenConnections: List<ConnectionEventEntity> = emptyList(),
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
    private val frozenConnections = MutableStateFlow<List<ConnectionEventEntity>>(emptyList())

    init {
        if (livePaused.value) {
            refreshFrozenSnapshot()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    val pagedConnections: Flow<PagingData<ConnectionEventEntity>> = combine(
        selectedChip,
        searchQuery.map { it.trim() }.debounce(200L).distinctUntilChanged(),
    ) { chip, query ->
        chip to query
    }.flatMapLatest { (chip, query) ->
        Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 20, enablePlaceholders = false),
            pagingSourceFactory = { dao.pagingConnections(chip.name, query) },
        ).flow
    }.cachedIn(viewModelScope)

    private val feedStateFlow = combine(
        searchQuery,
        selectedChip,
        livePaused,
        frozenConnections,
    ) { query, chip, paused, frozen ->
        LiveFeedState(query, chip, paused, frozen)
    }

    val uiState: StateFlow<LiveUiState> = combine(
        feedStateFlow,
        dao.observeAllDomainRules(),
        rootShell.daemonState,
    ) { feed, rules, daemon ->
        val blockedKeys = rules
            .filter { it.blockTraffic }
            .map { "${it.uid}:${it.domain.lowercase()}" }
            .toSet()
        LiveUiState(
            searchQuery = feed.query,
            selectedChip = feed.chip,
            livePaused = feed.paused,
            frozenConnections = feed.frozen,
            blockedKeys = blockedKeys,
            daemonRunning = daemon.running,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), LiveUiState())

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
        if (livePaused.value) {
            refreshFrozenSnapshot()
        }
    }

    fun setConnectionFilterChip(chip: ConnectionFilterChip) {
        savedStateHandle[KEY_SELECTED_CHIP] = chip.name
        if (livePaused.value) {
            refreshFrozenSnapshot()
        }
    }

    fun toggleLiveFeedPaused() {
        val next = !livePaused.value
        if (next) {
            refreshFrozenSnapshot()
        } else {
            frozenConnections.value = emptyList()
        }
        savedStateHandle[KEY_LIVE_PAUSED] = next
    }

    private fun refreshFrozenSnapshot() {
        viewModelScope.launch {
            val chip = runCatching { ConnectionFilterChip.valueOf(selectedChipName.value) }
                .getOrDefault(ConnectionFilterChip.ALL)
            val q = searchQuery.value.trim()
            val snapshot = withContext(Dispatchers.IO) {
                dao.getRecentConnections(300).filter { c ->
                    val matchesChip = when (chip) {
                        ConnectionFilterChip.ALL -> true
                        ConnectionFilterChip.UPLOADS -> c.bytesSent > 0L || c.remotePort in setOf(80, 443)
                        ConnectionFilterChip.UNENCRYPTED -> !c.isEncrypted && !c.protocol.equals("DNS", true)
                        ConnectionFilterChip.BLOCKED -> c.blocked
                        ConnectionFilterChip.DNS -> c.protocol.equals("DNS", true) || c.remotePort == 53
                    }
                    val matchesQuery = q.isEmpty() ||
                        c.domain.contains(q, ignoreCase = true) ||
                        c.remoteIp.contains(q, ignoreCase = true) ||
                        c.appName.contains(q, ignoreCase = true) ||
                        c.packageName.contains(q, ignoreCase = true)
                    matchesChip && matchesQuery
                }
            }
            frozenConnections.value = snapshot
        }
    }

    fun toggleDomainBlock(uid: Int, domain: String, includeSubdomains: Boolean = true) {
        viewModelScope.launch {
            val cleanDomain = domain.trim().lowercase()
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

    private data class LiveFeedState(
        val query: String,
        val chip: ConnectionFilterChip,
        val paused: Boolean,
        val frozen: List<ConnectionEventEntity>,
    )

    companion object {
        private const val KEY_SEARCH_QUERY = "live_search_query"
        private const val KEY_SELECTED_CHIP = "live_selected_chip"
        private const val KEY_LIVE_PAUSED = "live_paused"
    }
}
