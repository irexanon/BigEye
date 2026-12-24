package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.BigEyeContainer
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.ConnectionEventEntity
import com.example.data.local.DomainRuleEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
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

class LiveViewModel(private val container: BigEyeContainer) : ViewModel() {

    private val dao = container.dao
    private val rootShell = container.rootShell

    private val searchQuery = MutableStateFlow("")
    private val selectedChip = MutableStateFlow(ConnectionFilterChip.ALL)
    private val livePaused = MutableStateFlow(false)
    private val frozenConnections = MutableStateFlow<List<ConnectionEventEntity>>(emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val pagedConnections: Flow<PagingData<ConnectionEventEntity>> = combine(
        selectedChip,
        searchQuery,
    ) { chip, query ->
        chip to query.trim()
    }.flatMapLatest { (chip, query) ->
        Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 20, enablePlaceholders = false),
            pagingSourceFactory = { dao.pagingConnections(chip.name, query) },
        ).flow
    }.cachedIn(viewModelScope)

    val uiState: StateFlow<LiveUiState> = combine(
        searchQuery,
        selectedChip,
        livePaused,
        frozenConnections,
        dao.observeAllDomainRules(),
        rootShell.daemonState,
    ) { values ->
        val query = values[0] as String
        val chip = values[1] as ConnectionFilterChip
        val paused = values[2] as Boolean
        @Suppress("UNCHECKED_CAST")
        val frozen = values[3] as List<ConnectionEventEntity>
        @Suppress("UNCHECKED_CAST")
        val rules = values[4] as List<DomainRuleEntity>
        val daemon = values[5] as com.example.root.DaemonRuntimeState
        val blockedKeys = rules
            .filter { it.blockTraffic }
            .map { "${it.uid}:${it.domain.lowercase()}" }
            .toSet()
        LiveUiState(
            searchQuery = query,
            selectedChip = chip,
            livePaused = paused,
            frozenConnections = frozen,
            blockedKeys = blockedKeys,
            daemonRunning = daemon.running,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), LiveUiState())

    fun setSearchQuery(query: String) {
        searchQuery.value = query
        if (livePaused.value) {
            refreshFrozenSnapshot()
        }
    }

    fun setConnectionFilterChip(chip: ConnectionFilterChip) {
        selectedChip.value = chip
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
        livePaused.value = next
    }

    private fun refreshFrozenSnapshot() {
        viewModelScope.launch {
            val chip = selectedChip.value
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
                container.undoDomainEvent.value = UndoableDomainUnblock(existing, "Unblocked $cleanDomain")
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
            container.statusBanner.value = "Blocked $cleanDomain via DNS & SNI (without blocking shared CDN IPs)"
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
            container.statusBanner.value = if (nextBlocked) {
                "Blocked all network access for $packageName"
            } else {
                "Restored network access for $packageName"
            }
        }
    }
}
