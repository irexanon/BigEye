package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BigEyeContainer
import com.example.data.InstalledAppInfo
import com.example.data.local.AppDomainStatsEntity
import com.example.data.local.AppInspectionPolicyEntity
import com.example.data.local.AppMonitorStatsEntity
import com.example.data.local.DomainRuleEntity
import com.example.data.local.TrafficBucketEntity
import com.example.data.local.TrafficFlowEntity
import com.example.data.prefs.FeatureGuideId
import com.example.data.prefs.UserPreferences
import com.example.root.CaStatus
import com.example.xposed.XposedStatusSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class AppDetailUiState(
    val appInfo: InstalledAppInfo? = null,
    val appStats: AppMonitorStatsEntity? = null,
    val policy: AppInspectionPolicyEntity = AppInspectionPolicyEntity(uid = 0, packageName = ""),
    val domains: List<AppDomainStatsEntity> = emptyList(),
    val blockedDomainSet: Set<String> = emptySet(),
    val buckets: List<TrafficBucketEntity> = emptyList(),
    val flows: List<TrafficFlowEntity> = emptyList(),
    val isCaTrusted: Boolean = false,
    val seenGuides: Set<String> = emptySet(),
) {
    fun hasSeenGuide(guide: FeatureGuideId): Boolean = guide.name in seenGuides
}

class AppDetailViewModel(private val container: BigEyeContainer) : ViewModel() {

    private val dao = container.dao
    private val prefsRepo = container.prefsRepo
    private val appsRepo = container.appsRepo
    private val caManager = container.caManager
    private val xposedMonitor = container.xposedMonitor

    private val detailStates = ConcurrentHashMap<Int, StateFlow<AppDetailUiState>>()

    private val envFlow = combine(
        caManager.caStatus,
        xposedMonitor.status,
        prefsRepo.preferencesFlow,
    ) { ca, xp, prefs ->
        EnvGroup(ca, xp, prefs)
    }

    fun observeDetailState(uid: Int): StateFlow<AppDetailUiState> {
        return detailStates.getOrPut(uid) {
            val since24h = System.currentTimeMillis() - 86_400_000L
            val appInfoFlow = appsRepo.apps.map { list -> list.firstOrNull { it.uid == uid } }
            val metaFlow = combine(
                appInfoFlow,
                dao.observeAppStats(uid),
                dao.observePolicyForUid(uid),
                dao.observeDomainsForUid(uid),
            ) { appInfo, stats, policyState, domains ->
                MetaGroup(appInfo, stats, policyState, domains)
            }

            combine(
                metaFlow,
                dao.observeDomainRulesForUid(uid),
                dao.observeBucketsForUidSince(uid, since24h),
                dao.observeFlowsForUid(uid, 200),
                envFlow,
            ) { meta, domainRules, buckets, flows, env ->
                val resolvedPolicy = meta.policyState ?: AppInspectionPolicyEntity(
                    uid = uid,
                    packageName = meta.appInfo?.packageName ?: "uid.$uid",
                    inspectHttps = false,
                    dropQuic = true,
                    blockNetwork = false,
                    bypassPinningHint = false,
                )
                val blockedSet = domainRules
                    .filter { it.blockTraffic }
                    .map { it.domain.lowercase() }
                    .toSet()

                val caTrusted = env.ca.isReadyForMitm ||
                    (env.xp.isServiceBound && env.xp.caSyncedToLsposed && env.xp.scopedPackages.isNotEmpty())

                AppDetailUiState(
                    appInfo = meta.appInfo,
                    appStats = meta.stats,
                    policy = resolvedPolicy,
                    domains = meta.domains,
                    blockedDomainSet = blockedSet,
                    buckets = buckets,
                    flows = flows,
                    isCaTrusted = caTrusted,
                    seenGuides = env.prefs.seenGuides,
                )
            }.flowOn(Dispatchers.Default)
                .stateIn(
                    viewModelScope,
                    SharingStarted.WhileSubscribed(5000L),
                    AppDetailUiState(
                        policy = AppInspectionPolicyEntity(uid = uid, packageName = "uid.$uid")
                    ),
                )
        }
    }

    fun markGuideSeen(guide: FeatureGuideId) {
        viewModelScope.launch { prefsRepo.markGuideSeen(guide) }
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
            container.syncDaemonIfRunning()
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
                "Blocked all internet access for $packageName"
            } else {
                "Allowed internet access for $packageName"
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
                    "Deep Capture on for $packageName. Select it in LSPosed Manager to trust BigEye's certificate."
                } else {
                    "Deep Capture on for $packageName. Install the HTTPS certificate in Setup to read encrypted requests."
                }
            } else if (nextInspect) {
                "Deep Capture on for $packageName — reopen the app to see its requests"
            } else {
                "Deep Capture turned off for $packageName"
            }
            container.syncDaemonIfRunning()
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
                container.undoDomainEvent.value = UndoableDomainUnblock(existing, "Allowed $cleanDomain again")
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
            container.statusBanner.value = "Blocked $cleanDomain safely without affecting other websites"
        }
    }

    fun launchApp(packageName: String): Boolean = appsRepo.launchApp(packageName)

    private data class MetaGroup(
        val appInfo: InstalledAppInfo?,
        val stats: AppMonitorStatsEntity?,
        val policyState: AppInspectionPolicyEntity?,
        val domains: List<AppDomainStatsEntity>,
    )

    private data class EnvGroup(
        val ca: CaStatus,
        val xp: XposedStatusSnapshot,
        val prefs: UserPreferences,
    )
}
