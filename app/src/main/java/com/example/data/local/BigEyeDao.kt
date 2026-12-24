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
    val blockedCount: Int,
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
            CASE WHEN (SELECT COALESCE(SUM(rxBytes + txBytes), 0) FROM traffic_buckets WHERE bucketStartMs >= :sinceMs) > 0
                 THEN (SELECT COALESCE(SUM(txBytes), 0) FROM traffic_buckets WHERE bucketStartMs >= :sinceMs)
                 ELSE (SELECT COALESCE(SUM(bytesSent), 0) FROM traffic_flows WHERE timestamp >= :sinceMs)
            END AS totalSent,
            CASE WHEN (SELECT COALESCE(SUM(rxBytes + txBytes), 0) FROM traffic_buckets WHERE bucketStartMs >= :sinceMs) > 0
                 THEN (SELECT COALESCE(SUM(rxBytes), 0) FROM traffic_buckets WHERE bucketStartMs >= :sinceMs)
                 ELSE (SELECT COALESCE(SUM(bytesReceived), 0) FROM traffic_flows WHERE timestamp >= :sinceMs)
            END AS totalReceived,
            (SELECT COALESCE(SUM(blockedCount), 0) FROM traffic_buckets WHERE bucketStartMs >= :sinceMs) AS blockedCount,
            (SELECT COUNT(*) FROM traffic_flows WHERE timestamp >= :sinceMs) AS totalFlows,
            (SELECT COALESCE(SUM(CASE WHEN isPinnedError = 1 THEN 1 ELSE 0 END), 0) FROM traffic_flows WHERE timestamp >= :sinceMs) AS pinningErrors
        """
    )
    fun observeTrafficTotalsSince(sinceMs: Long): Flow<TrafficTotals>

    @Query("SELECT * FROM traffic_flows WHERE timestamp >= :sinceMs ORDER BY timestamp ASC")
    fun observeFlowsSince(sinceMs: Long): Flow<List<TrafficFlowEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFlow(flow: TrafficFlowEntity): Long

    @Query("DELETE FROM traffic_flows")
    suspend fun clearFlows()

    // Passive 5-minute buckets
    @Query("SELECT * FROM traffic_buckets WHERE bucketStartMs >= :sinceMs ORDER BY bucketStartMs ASC")
    fun observeBucketsSince(sinceMs: Long): Flow<List<TrafficBucketEntity>>

    @Query("SELECT * FROM traffic_buckets WHERE uid = :uid AND bucketStartMs >= :sinceMs ORDER BY bucketStartMs ASC")
    fun observeBucketsForUidSince(uid: Int, sinceMs: Long): Flow<List<TrafficBucketEntity>>

    @Query("SELECT * FROM traffic_buckets WHERE uid = :uid AND bucketStartMs = :bucketStartMs LIMIT 1")
    suspend fun getBucket(uid: Int, bucketStartMs: Long): TrafficBucketEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBucket(bucket: TrafficBucketEntity)

    @Query("DELETE FROM traffic_buckets")
    suspend fun clearBuckets()

    // Connection & DNS events
    @Query("SELECT * FROM connection_events ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentConnections(limit: Int = 500): Flow<List<ConnectionEventEntity>>

    @Query("SELECT * FROM connection_events WHERE uid = :uid ORDER BY timestamp DESC LIMIT :limit")
    fun observeConnectionsForUid(uid: Int, limit: Int = 300): Flow<List<ConnectionEventEntity>>

    @Query("SELECT DISTINCT domain FROM connection_events WHERE remoteIp IN (:ips) AND domain != ''")
    suspend fun findDomainsSharingIps(ips: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConnectionEvent(event: ConnectionEventEntity): Long

    @Query("DELETE FROM connection_events")
    suspend fun clearConnectionEvents()

    // Per-app aggregates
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

    // Domain aggregates
    @Query("SELECT * FROM app_domain_stats WHERE uid = :uid ORDER BY (bytesSent + bytesReceived + blockedCount * 4096) DESC")
    fun observeDomainsForUid(uid: Int): Flow<List<AppDomainStatsEntity>>

    @Query("SELECT * FROM app_domain_stats WHERE uid = :uid AND domain = :domain LIMIT 1")
    suspend fun getDomainStats(uid: Int, domain: String): AppDomainStatsEntity?

    @Query("SELECT COUNT(*) FROM app_domain_stats WHERE uid = :uid")
    suspend fun countDomainsForUid(uid: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDomainStats(domainStats: AppDomainStatsEntity)

    @Query("DELETE FROM app_domain_stats")
    suspend fun clearDomainStats()

    // Domain firewall rules
    @Query("SELECT * FROM domain_rules ORDER BY createdAt DESC")
    fun observeAllDomainRules(): Flow<List<DomainRuleEntity>>

    @Query("SELECT * FROM domain_rules")
    suspend fun getAllDomainRules(): List<DomainRuleEntity>

    @Query("SELECT * FROM domain_rules WHERE uid = :uid ORDER BY createdAt DESC")
    fun observeDomainRulesForUid(uid: Int): Flow<List<DomainRuleEntity>>

    @Query("SELECT * FROM domain_rules WHERE uid = :uid AND domain = :domain LIMIT 1")
    suspend fun getDomainRule(uid: Int, domain: String): DomainRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDomainRule(rule: DomainRuleEntity): Long

    @Query("DELETE FROM domain_rules WHERE id = :id")
    suspend fun deleteDomainRule(id: Long)

    @Query("DELETE FROM domain_rules WHERE uid = :uid AND domain = :domain")
    suspend fun deleteDomainRuleByKey(uid: Int, domain: String)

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
                    blockedCount = 0,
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
                    blockedCount = 0,
                    lastDomain = cleanDomain,
                    lastActiveAt = flow.timestamp,
                    isSystem = isSystem,
                )
            } else {
                existingApp.copy(
                    packageName = flow.packageName,
                    appName = flow.appName,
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
        val sent = bytesSentDelta.coerceAtLeast(0L)
        val recv = bytesReceivedDelta.coerceAtLeast(0L)
        if (sent <= 0L && recv <= 0L && domain.isBlank()) return

        if (sent > 0L || recv > 0L) {
            val bucketStart = (timestamp / BUCKET_SIZE_MS) * BUCKET_SIZE_MS
            val existingBucket = getBucket(uid, bucketStart)
            upsertBucket(
                if (existingBucket == null) {
                    TrafficBucketEntity(
                        uid = uid,
                        bucketStartMs = bucketStart,
                        rxBytes = recv,
                        txBytes = sent,
                        blockedCount = 0,
                    )
                } else {
                    existingBucket.copy(
                        rxBytes = existingBucket.rxBytes + recv,
                        txBytes = existingBucket.txBytes + sent,
                    )
                }
            )
        }

        if (domain.isNotBlank()) {
            val existingDomain = getDomainStats(uid, domain)
            upsertDomainStats(
                if (existingDomain == null) {
                    AppDomainStatsEntity(
                        uid = uid,
                        domain = domain,
                        bytesSent = sent,
                        bytesReceived = recv,
                        hitCount = 1,
                        blockedCount = 0,
                        lastSeenAt = timestamp,
                    )
                } else {
                    existingDomain.copy(
                        bytesSent = existingDomain.bytesSent + sent,
                        bytesReceived = existingDomain.bytesReceived + recv,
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
                    bytesSent = sent,
                    bytesReceived = recv,
                    flowCount = 0,
                    domainCount = domainCount,
                    blockedCount = 0,
                    lastDomain = domain,
                    lastActiveAt = timestamp,
                    isSystem = isSystem,
                )
            } else {
                existingApp.copy(
                    packageName = packageName,
                    appName = appName,
                    bytesSent = existingApp.bytesSent + sent,
                    bytesReceived = existingApp.bytesReceived + recv,
                    domainCount = domainCount,
                    lastDomain = domain.ifBlank { existingApp.lastDomain },
                    lastActiveAt = maxOf(existingApp.lastActiveAt, timestamp),
                    isSystem = isSystem,
                )
            }
        )
    }

    @Transaction
    suspend fun recordConnectionWithAggregates(
        event: ConnectionEventEntity,
        isSystem: Boolean,
    ) {
        insertConnectionEvent(event)
        val cleanDomain = event.domain.ifBlank { event.remoteIp }
        if (cleanDomain.isNotBlank()) {
            val existingDomain = getDomainStats(event.uid, cleanDomain)
            upsertDomainStats(
                if (existingDomain == null) {
                    AppDomainStatsEntity(
                        uid = event.uid,
                        domain = cleanDomain,
                        bytesSent = 0L,
                        bytesReceived = 0L,
                        hitCount = 1,
                        blockedCount = if (event.blocked) 1 else 0,
                        lastSeenAt = event.timestamp,
                    )
                } else {
                    existingDomain.copy(
                        hitCount = existingDomain.hitCount + 1,
                        blockedCount = existingDomain.blockedCount + if (event.blocked) 1 else 0,
                        lastSeenAt = maxOf(existingDomain.lastSeenAt, event.timestamp),
                    )
                }
            )
        }

        if (event.blocked) {
            val bucketStart = (event.timestamp / BUCKET_SIZE_MS) * BUCKET_SIZE_MS
            val existingBucket = getBucket(event.uid, bucketStart)
            upsertBucket(
                if (existingBucket == null) {
                    TrafficBucketEntity(
                        uid = event.uid,
                        bucketStartMs = bucketStart,
                        rxBytes = 0L,
                        txBytes = 0L,
                        blockedCount = 1,
                    )
                } else {
                    existingBucket.copy(blockedCount = existingBucket.blockedCount + 1)
                }
            )
        }

        val domainCount = countDomainsForUid(event.uid)
        val existingApp = getAppStats(event.uid)
        upsertAppStats(
            if (existingApp == null) {
                AppMonitorStatsEntity(
                    uid = event.uid,
                    packageName = event.packageName,
                    appName = event.appName,
                    bytesSent = 0L,
                    bytesReceived = 0L,
                    flowCount = 0,
                    domainCount = domainCount,
                    blockedCount = if (event.blocked) 1 else 0,
                    lastDomain = cleanDomain,
                    lastActiveAt = event.timestamp,
                    isSystem = isSystem,
                )
            } else {
                existingApp.copy(
                    packageName = event.packageName,
                    appName = event.appName,
                    domainCount = domainCount,
                    blockedCount = existingApp.blockedCount + if (event.blocked) 1 else 0,
                    lastDomain = cleanDomain.ifBlank { existingApp.lastDomain },
                    lastActiveAt = maxOf(existingApp.lastActiveAt, event.timestamp),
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

    companion object {
        const val BUCKET_SIZE_MS = 300_000L // 5-minute buckets
    }
}
