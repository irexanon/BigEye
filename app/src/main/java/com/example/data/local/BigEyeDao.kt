package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class TrafficTotals(
    val totalSent: Long,
    val totalReceived: Long,
    val totalFlows: Int,
    val pinningErrors: Int,
)

@Dao
interface BigEyeDao {

    @Query("SELECT * FROM traffic_flows ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentFlows(limit: Int = 500): Flow<List<TrafficFlowEntity>>

    @Query("SELECT * FROM traffic_flows WHERE uid = :uid ORDER BY timestamp DESC LIMIT :limit")
    fun observeFlowsForUid(uid: Int, limit: Int = 200): Flow<List<TrafficFlowEntity>>

    @Query("SELECT * FROM traffic_flows WHERE id = :flowId")
    fun observeFlowById(flowId: Long): Flow<TrafficFlowEntity?>

    @Query("SELECT * FROM traffic_flows WHERE id = :flowId")
    suspend fun getFlowById(flowId: Long): TrafficFlowEntity?

    @Query(
        """
        SELECT 
            COALESCE(SUM(bytesSent), 0) AS totalSent,
            COALESCE(SUM(bytesReceived), 0) AS totalReceived,
            COUNT(*) AS totalFlows,
            COALESCE(SUM(CASE WHEN isPinnedError = 1 THEN 1 ELSE 0 END), 0) AS pinningErrors
        FROM traffic_flows
        WHERE timestamp >= :sinceMs
        """
    )
    fun observeTrafficTotalsSince(sinceMs: Long): Flow<TrafficTotals>

    @Query("SELECT * FROM traffic_flows WHERE timestamp >= :sinceMs ORDER BY timestamp ASC")
    fun observeFlowsSince(sinceMs: Long): Flow<List<TrafficFlowEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFlow(flow: TrafficFlowEntity): Long

    @Query("DELETE FROM traffic_flows")
    suspend fun clearFlows()

    @Query("SELECT * FROM app_monitor_stats ORDER BY (bytesSent + bytesReceived) DESC")
    fun observeAllAppStats(): Flow<List<AppMonitorStatsEntity>>

    @Query("SELECT * FROM app_monitor_stats WHERE uid = :uid")
    fun observeAppStats(uid: Int): Flow<AppMonitorStatsEntity?>

    @Query("SELECT * FROM app_monitor_stats WHERE uid = :uid")
    suspend fun getAppStats(uid: Int): AppMonitorStatsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppStats(stats: AppMonitorStatsEntity)

    @Query("DELETE FROM app_monitor_stats")
    suspend fun clearAppStats()

    @Query("SELECT * FROM app_domain_stats WHERE uid = :uid ORDER BY (bytesSent + bytesReceived) DESC")
    fun observeDomainsForUid(uid: Int): Flow<List<AppDomainStatsEntity>>

    @Query("SELECT * FROM app_domain_stats WHERE uid = :uid AND domain = :domain LIMIT 1")
    suspend fun getDomainStats(uid: Int, domain: String): AppDomainStatsEntity?

    @Query("SELECT COUNT(*) FROM app_domain_stats WHERE uid = :uid")
    suspend fun countDomainsForUid(uid: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDomainStats(domainStats: AppDomainStatsEntity)

    @Query("DELETE FROM app_domain_stats")
    suspend fun clearDomainStats()

    @Transaction
    suspend fun recordFlowWithAggregates(flow: TrafficFlowEntity, isSystem: Boolean) {
        insertFlow(flow)
        val cleanDomain = flow.host.ifBlank { "unknown" }
        val existingDomain = getDomainStats(flow.uid, cleanDomain)
        upsertDomainStats(
            if (existingDomain == null) {
                AppDomainStatsEntity(
                    uid = flow.uid,
                    domain = cleanDomain,
                    bytesSent = flow.bytesSent,
                    bytesReceived = flow.bytesReceived,
                    hitCount = 1,
                    lastSeenAt = flow.timestamp,
                )
            } else {
                existingDomain.copy(
                    bytesSent = existingDomain.bytesSent + flow.bytesSent,
                    bytesReceived = existingDomain.bytesReceived + flow.bytesReceived,
                    hitCount = existingDomain.hitCount + 1,
                    lastSeenAt = maxOf(existingDomain.lastSeenAt, flow.timestamp),
                )
            }
        )
        val domainCount = countDomainsForUid(flow.uid)
        val existingApp = getAppStats(flow.uid)
        upsertAppStats(
            if (existingApp == null) {
                AppMonitorStatsEntity(
                    uid = flow.uid,
                    packageName = flow.packageName,
                    appName = flow.appName,
                    bytesSent = flow.bytesSent,
                    bytesReceived = flow.bytesReceived,
                    flowCount = 1,
                    domainCount = domainCount,
                    lastDomain = cleanDomain,
                    lastActiveAt = flow.timestamp,
                    isSystem = isSystem,
                )
            } else {
                existingApp.copy(
                    packageName = flow.packageName,
                    appName = flow.appName,
                    bytesSent = existingApp.bytesSent + flow.bytesSent,
                    bytesReceived = existingApp.bytesReceived + flow.bytesReceived,
                    flowCount = existingApp.flowCount + 1,
                    domainCount = domainCount,
                    lastDomain = cleanDomain,
                    lastActiveAt = maxOf(existingApp.lastActiveAt, flow.timestamp),
                    isSystem = isSystem,
                )
            }
        )
    }

    @Transaction
    suspend fun mergeSocketDelta(
        uid: Int,
        packageName: String,
        appName: String,
        domain: String,
        bytesSentDelta: Long,
        bytesReceivedDelta: Long,
        timestamp: Long,
        isSystem: Boolean,
    ) {
        if (bytesSentDelta <= 0L && bytesReceivedDelta <= 0L && domain.isBlank()) return
        if (domain.isNotBlank()) {
            val existingDomain = getDomainStats(uid, domain)
            upsertDomainStats(
                if (existingDomain == null) {
                    AppDomainStatsEntity(
                        uid = uid,
                        domain = domain,
                        bytesSent = bytesSentDelta.coerceAtLeast(0L),
                        bytesReceived = bytesReceivedDelta.coerceAtLeast(0L),
                        hitCount = 1,
                        lastSeenAt = timestamp,
                    )
                } else {
                    existingDomain.copy(
                        bytesSent = existingDomain.bytesSent + bytesSentDelta.coerceAtLeast(0L),
                        bytesReceived = existingDomain.bytesReceived + bytesReceivedDelta.coerceAtLeast(0L),
                        hitCount = existingDomain.hitCount + 1,
                        lastSeenAt = maxOf(existingDomain.lastSeenAt, timestamp),
                    )
                }
            )
        }
        val domainCount = countDomainsForUid(uid)
        val existingApp = getAppStats(uid)
        upsertAppStats(
            if (existingApp == null) {
                AppMonitorStatsEntity(
                    uid = uid,
                    packageName = packageName,
                    appName = appName,
                    bytesSent = bytesSentDelta.coerceAtLeast(0L),
                    bytesReceived = bytesReceivedDelta.coerceAtLeast(0L),
                    flowCount = 0,
                    domainCount = domainCount,
                    lastDomain = domain.ifBlank { existingApp?.lastDomain ?: "" },
                    lastActiveAt = timestamp,
                    isSystem = isSystem,
                )
            } else {
                existingApp.copy(
                    packageName = packageName,
                    appName = appName,
                    bytesSent = existingApp.bytesSent + bytesSentDelta.coerceAtLeast(0L),
                    bytesReceived = existingApp.bytesReceived + bytesReceivedDelta.coerceAtLeast(0L),
                    domainCount = domainCount,
                    lastDomain = domain.ifBlank { existingApp.lastDomain },
                    lastActiveAt = maxOf(existingApp.lastActiveAt, timestamp),
                    isSystem = isSystem,
                )
            }
        )
    }

    @Query("SELECT * FROM rewrite_rules ORDER BY createdAt DESC")
    fun observeRules(): Flow<List<RewriteRuleEntity>>

    @Query("SELECT * FROM rewrite_rules WHERE enabled = 1 ORDER BY createdAt ASC")
    suspend fun getEnabledRules(): List<RewriteRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: RewriteRuleEntity): Long

    @Query("DELETE FROM rewrite_rules WHERE id = :id")
    suspend fun deleteRule(id: Long)

    @Query("UPDATE rewrite_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setRuleEnabled(id: Long, enabled: Boolean)

    @Query("SELECT * FROM app_inspection_policies")
    fun observeAllPolicies(): Flow<List<AppInspectionPolicyEntity>>

    @Query("SELECT * FROM app_inspection_policies")
    suspend fun getAllPolicies(): List<AppInspectionPolicyEntity>

    @Query("SELECT * FROM app_inspection_policies WHERE uid = :uid")
    fun observePolicyForUid(uid: Int): Flow<AppInspectionPolicyEntity?>

    @Query("SELECT * FROM app_inspection_policies WHERE uid = :uid")
    suspend fun getPolicyForUid(uid: Int): AppInspectionPolicyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPolicy(policy: AppInspectionPolicyEntity)
}
