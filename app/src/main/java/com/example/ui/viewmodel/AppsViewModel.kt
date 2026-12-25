package com.example.ui.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeContainer
import com.example.R
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.prefs.FeatureGuideId
import com.example.root.BrowserPackageMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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
    val isLoading: Boolean = true,
) {
    fun hasSeenGuide(guide: FeatureGuideId): Boolean = guide.name in seenGuides
}

class AppsViewModel(
    private val container: BigEyeContainer,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    private val dao = container.dao
    private val appsRepo = container.appsRepo
    private val prefsRepo = container.prefsRepo
    private val caManager = container.caManager
    private val xposedMonitor = container.xposedMonitor

    private val searchQuery = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")
    private val filterMode = savedStateHandle.getStateFlow(KEY_FILTER_MODE, AppFilterMode.ALL.name).map { name ->
        runCatching { AppFilterMode.valueOf(name) }.getOrDefault(AppFilterMode.ALL)
    }
    private val sortMode = savedStateHandle.getStateFlow(KEY_SORT_MODE, AppSortMode.SENT_BYTES.name).map { name ->
        runCatching { AppSortMode.valueOf(name) }.getOrDefault(AppSortMode.SENT_BYTES)
    }

    private val filterGroupFlow = combine(
        searchQuery,
        filterMode,
        sortMode,
        prefsRepo.preferencesFlow,
    ) { query, filter, sort, prefs ->
        AppsFilterPrefs(query, filter, sort, prefs.showSystemApps, prefs.seenGuides)
    }

    private val appsSnapshotFlow = combine(
        appsRepo.apps,
        appsRepo.isLoaded,
    ) { apps, loaded ->
        apps to loaded
    }

    private val trustReadyFlow = combine(
        caManager.caStatus,
        xposedMonitor.status,
    ) { ca, xp ->
        ca.isReadyForMitm || (xp.isServiceBound && xp.caSyncedToLsposed && xp.scopedPackages.isNotEmpty())
    }

    val uiState: StateFlow<AppsUiState> = combine(
        appsSnapshotFlow,
        dao.observeAllAppStats(),
        dao.observeAllPolicies(),
        filterGroupFlow,
        trustReadyFlow,
    ) { (installedApps, isLoaded), appStats, policies, fp, trustReady ->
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
            isLoading = !isLoaded,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppsUiState())

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    fun setFilterMode(mode: AppFilterMode) {
        savedStateHandle[KEY_FILTER_MODE] = mode.name
    }

    fun setSortMode(mode: AppSortMode) {
        savedStateHandle[KEY_SORT_MODE] = mode.name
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
            container.postBanner(
                if (nextBlocked) R.string.banner_blocked_app_all else R.string.banner_allowed_app_all,
                packageName,
            )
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
            if (nextInspect) {
                container.ensureCaReadyForHttpsCapture()
            }
            val ca = caManager.caStatus.value
            val xp = xposedMonitor.status.value
            val isBrowser = BrowserPackageMatcher.isUserCaBrowserPackage(packageName)
            val trustReady = if (isBrowser) {
                ca.installedInUserStore
            } else {
                ca.isReadyForMitm ||
                    (xp.isServiceBound && xp.caSyncedToLsposed && xp.scopedPackages.isNotEmpty())
            }
            val msgRes = when {
                nextInspect && !trustReady && !isBrowser && xp.isServiceBound -> R.string.banner_deep_on_need_lsposed
                nextInspect && !trustReady -> R.string.banner_deep_on_need_ca
                nextInspect -> R.string.banner_deep_on_ready
                else -> R.string.banner_deep_off
            }
            container.syncDaemonIfRunning()
            container.postBanner(msgRes, packageName)
        }
    }

    private data class AppsFilterPrefs(
        val query: String,
        val filter: AppFilterMode,
        val sort: AppSortMode,
        val showSystemApps: Boolean,
        val seenGuides: Set<String>,
    )

    companion object {
        private const val KEY_SEARCH_QUERY = "apps_search_query"
        private const val KEY_FILTER_MODE = "apps_filter_mode"
        private const val KEY_SORT_MODE = "apps_sort_mode"
    }
}
