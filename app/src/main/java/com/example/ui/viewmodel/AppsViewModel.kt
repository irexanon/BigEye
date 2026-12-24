package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeContainer
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.prefs.FeatureGuideId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppsUiState(
    val searchQuery: String = "",
    val filterMode: AppFilterMode = AppFilterMode.ALL,
    val sortMode: AppSortMode = AppSortMode.SENT_BYTES,
    val showSystemApps: Boolean = false,
    val rows: List<AppRowUi> = emptyList(),
    val isCaTrusted: Boolean = false,
    val seenGuides: Set<String> = emptySet(),
) {
    fun hasSeenGuide(guide: FeatureGuideId): Boolean = guide.name in seenGuides
}

class AppsViewModel(private val container: BigEyeContainer) : ViewModel() {

    private val dao = container.dao
    private val appsRepo = container.appsRepo
    private val prefsRepo = container.prefsRepo
    private val caManager = container.caManager
    private val xposedMonitor = container.xposedMonitor

    private val searchQuery = MutableStateFlow("")
    private val filterMode = MutableStateFlow(AppFilterMode.ALL)
    private val sortMode = MutableStateFlow(AppSortMode.SENT_BYTES)

    private val filterGroupFlow = combine(
        searchQuery,
        filterMode,
        sortMode,
        prefsRepo.preferencesFlow,
    ) { query, filter, sort, prefs ->
        AppsFilterPrefs(query, filter, sort, prefs.showSystemApps, prefs.seenGuides)
    }

    private val trustReadyFlow = combine(
        caManager.caStatus,
        xposedMonitor.status,
    ) { ca, xp ->
        ca.isReadyForMitm || (xp.isServiceBound && xp.caSyncedToLsposed && xp.scopedPackages.isNotEmpty())
    }

    val uiState: StateFlow<AppsUiState> = combine(
        appsRepo.apps,
        dao.observeAllAppStats(),
        dao.observeAllPolicies(),
        filterGroupFlow,
        trustReadyFlow,
    ) { installedApps, appStats, policies, fp, trustReady ->
        val statsByUid = appStats.associateBy { it.uid }
        val policyByUid = policies.associateBy { it.uid }
        val q = fp.query.trim()

        val rows = installedApps
            .map { info -> AppRowUi(info, statsByUid[info.uid], policyByUid[info.uid]) }
            .filter { row ->
                val matchesSystem = fp.showSystemApps || fp.filter == AppFilterMode.SYSTEM || !row.info.isSystem
                val matchesFilter = when (fp.filter) {
                    AppFilterMode.ALL -> true
                    AppFilterMode.ACTIVE -> row.totalBytes > 0L || (row.stats?.flowCount ?: 0) > 0
                    AppFilterMode.INSPECTED -> row.policy?.inspectHttps == true
                    AppFilterMode.BLOCKED -> row.policy?.blockNetwork == true
                    AppFilterMode.SYSTEM -> row.info.isSystem
                }
                val matchesQuery = q.isEmpty() ||
                    row.info.appName.contains(q, ignoreCase = true) ||
                    row.info.packageName.contains(q, ignoreCase = true) ||
                    row.info.uid.toString().contains(q)
                matchesSystem && matchesFilter && matchesQuery
            }
            .let { list ->
                when (fp.sort) {
                    AppSortMode.SENT_BYTES -> list.sortedWith(
                        compareByDescending<AppRowUi> { it.sentBytes }.thenBy { it.info.appName.lowercase() }
                    )
                    AppSortMode.TOTAL_BYTES -> list.sortedWith(
                        compareByDescending<AppRowUi> { it.totalBytes }.thenBy { it.info.appName.lowercase() }
                    )
                    AppSortMode.BACKGROUND_BYTES -> list.sortedWith(
                        compareByDescending<AppRowUi> { it.backgroundBytes }.thenBy { it.info.appName.lowercase() }
                    )
                    AppSortMode.RECENT -> list.sortedWith(
                        compareByDescending<AppRowUi> { it.stats?.lastActiveAt ?: 0L }.thenBy { it.info.appName.lowercase() }
                    )
                    AppSortMode.NAME -> list.sortedBy { it.info.appName.lowercase() }
                }
            }

        AppsUiState(
            searchQuery = fp.query,
            filterMode = fp.filter,
            sortMode = fp.sort,
            showSystemApps = fp.showSystemApps,
            rows = rows,
            isCaTrusted = trustReady,
            seenGuides = fp.seenGuides,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppsUiState())

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setFilterMode(mode: AppFilterMode) {
        filterMode.value = mode
    }

    fun setSortMode(mode: AppSortMode) {
        sortMode.value = mode
    }

    fun markGuideSeen(guide: FeatureGuideId) {
        viewModelScope.launch { prefsRepo.markGuideSeen(guide) }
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
                "Blocked internet access for $packageName."
            } else {
                "Restored internet access for $packageName."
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
            val xp = xposedMonitor.status.value
            val trustReady = caManager.caStatus.value.isReadyForMitm ||
                (xp.isServiceBound && xp.caSyncedToLsposed && xp.scopedPackages.isNotEmpty())
            container.statusBanner.value = if (nextInspect && !trustReady) {
                if (xp.isServiceBound) {
                    "Deep Capture is on for $packageName. Select it in LSPosed Manager to trust BigEye's certificate."
                } else {
                    "Deep Capture is on for $packageName. Install the HTTPS certificate in Setup to read encrypted requests."
                }
            } else if (nextInspect) {
                "Deep Capture is on for $packageName. Reopen the app to view its HTTPS requests."
            } else {
                "Deep Capture turned off for $packageName."
            }
            container.syncDaemonIfRunning()
        }
    }

    private data class AppsFilterPrefs(
        val query: String,
        val filter: AppFilterMode,
        val sort: AppSortMode,
        val showSystemApps: Boolean,
        val seenGuides: Set<String>,
    )
}
