package com.example.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.privacy.OfflineCountryLookup
import kotlinx.coroutines.flow.Flow

data class TrafficTotals(
    val totalSent: Long,
    val totalReceived: Long,
    val blockedCount: Int,
    val totalFlows: Int,
    val pinningErrors: Int,
    val screenOffSent: Long = 0L,
    val backgroundSent: Long = 0L,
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

    @Query("SELECT * FROM traffic_flows ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentFlows(limit: Int = 500): List<TrafficFlowEntity>

    @Query(
        """
        SELECT * FROM traffic_flows
        WHERE (
            :filterMode = 'ALL'
            OR (:filterMode = 'HTTPS' AND isEncrypted = 1)
            OR (:filterMode = 'UNENCRYPTED' AND isEncrypted = 0)
            OR (:filterMode = 'PII' AND piiTagsCsv != '')
            OR (:filterMode = 'WEBSOCKET' AND isWebSocket = 1)
            OR (:filterMode = 'ERRORS' AND (statusCode >= 400 OR isPinnedError = 1))
            OR (:filterMode = 'PINNING' AND isPinnedError = 1)
            OR (:filterMode = 'REWRITTEN' AND isRewritten = 1)
        )
        AND (
            :query = ''
            OR host LIKE '%' || :query || '%'
            OR path LIKE '%' || :query || '%'
            OR appName LIKE '%' || :query || '%'
            OR packageName LIKE '%' || :query || '%'
            OR piiTagsCsv LIKE '%' || :query || '%'
        )
        ORDER BY timestamp DESC
        """
    )
    fun pagingFlows(filterMode: String, query: String): PagingSource<Int, TrafficFlowEntity>

    @Query("SELECT requestBodyFile FROM traffic_flows WHERE requestBodyFile != '' UNION SELECT responseBodyFile FROM traffic_flows WHERE responseBodyFile != ''")
    suspend fun getReferencedBodyFiles(): List<String>

    @Query("SELECT COUNT(*) FROM traffic_flows")
    suspend fun countFlows(): Int

    @Query("DELETE FROM traffic_flows WHERE id IN (SELECT id FROM traffic_flows ORDER BY timestamp ASC LIMIT :limit)")
    suspend fun deleteOldestFlows(limit: Int)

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
            (SELECT COALESCE(SUM(CASE WHEN isPinnedError = 1 THEN 1 ELSE 0 END), 0) FROM traffic_flows WHERE timestamp >= :sinceMs) AS pinningErrors,
            (SELECT COALESCE(SUM(screenOffTxBytes), 0) FROM traffic_buckets WHERE bucketStartMs >= :sinceMs) AS screenOffSent,
            (SELECT COALESCE(SUM(backgroundTxBytes), 0) FROM traffic_buckets WHERE bucketStartMs >= :sinceMs) AS backgroundSent
        """
    )
    fun observeTrafficTotalsSince(sinceMs: Long): Flow<TrafficTotals>

    @Query("SELECT * FROM traffic_flows WHERE timestamp >= :sinceMs ORDER BY timestamp ASC")
    fun observeFlowsSince(sinceMs: Long): Flow<List<TrafficFlowEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFlow(flow: TrafficFlowEntity): Long

    @Query("DELETE FROM traffic_flows")
    suspend fun clearFlows()

    @Query("DELETE FROM traffic_flows WHERE timestamp < :cutoffMs")
    suspend fun deleteFlowsOlderThan(cutoffMs: Long)

    // Passive 5-minute buckets
    @Query("SELECT * FROM traffic_buckets WHERE bucketStartMs >= :sinceMs ORDER BY bucketStartMs ASC")
    fun observeBucketsSince(sinceMs: Long): Flow<List<TrafficBucketEntity>>

    @Query("SELECT * FROM traffic_buckets WHERE uid = :uid AND bucketStartMs >= :sinceMs ORDER BY bucketStartMs ASC")
    fun observeBucketsForUidSince(uid: Int, sinceMs: Long): Flow<List<TrafficBucketEntity>>

    @Query("SELECT * FROM traffic_buckets WHERE uid = :uid AND bucketStartMs = :bucketStartMs LIMIT 1")
    suspend fun getBucket(uid: Int, bucketStartMs: Long): TrafficBucketEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBucket(bucket: TrafficBucketEntity)

    @Query("SELECT COUNT(*) FROM traffic_buckets WHERE bucketStartMs >= :sinceMs")
    suspend fun countBucketsSince(sinceMs: Long): Int

    @Query("DELETE FROM traffic_buckets")
    suspend fun clearBuckets()

    @Query("DELETE FROM traffic_buckets WHERE bucketStartMs < :cutoffMs")
    suspend fun deleteBucketsOlderThan(cutoffMs: Long)

    // Hourly rollup buckets (for 7d / 30d views)
    @Query("SELECT * FROM hourly_traffic_buckets WHERE hourStartMs >= :sinceMs ORDER BY hourStartMs ASC")
    fun observeHourlyBucketsSince(sinceMs: Long): Flow<List<HourlyTrafficBucketEntity>>

    @Query("SELECT * FROM hourly_traffic_buckets WHERE uid = :uid AND hourStartMs >= :sinceMs ORDER BY hourStartMs ASC")
    fun observeHourlyBucketsForUidSince(uid: Int, sinceMs: Long): Flow<List<HourlyTrafficBucketEntity>>

    @Query("SELECT * FROM hourly_traffic_buckets WHERE uid = :uid AND hourStartMs = :hourStartMs LIMIT 1")
    suspend fun getHourlyBucket(uid: Int, hourStartMs: Long): HourlyTrafficBucketEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourlyBucket(bucket: HourlyTrafficBucketEntity)

    @Query("DELETE FROM hourly_traffic_buckets")
    suspend fun clearHourlyBuckets()

    @Query("DELETE FROM hourly_traffic_buckets WHERE hourStartMs < :cutoffMs")
    suspend fun deleteHourlyBucketsOlderThan(cutoffMs: Long)

    // Connection & DNS events
    @Query("SELECT * FROM connection_events ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentConnections(limit: Int = 500): Flow<List<ConnectionEventEntity>>

    @Query(
        """
        SELECT * FROM connection_events
        WHERE (
            :filterMode = 'ALL'
            OR (:filterMode = 'UPLOADS' AND bytesSent > 0)
            OR (:filterMode = 'UNENCRYPTED' AND isEncrypted = 0)
            OR (:filterMode = 'BLOCKED' AND blocked = 1)
            OR (:filterMode = 'DNS' AND (protocol = 'DNS' OR remotePort = 53))
        )
        AND (
            :query = ''
            OR domain LIKE '%' || :query || '%'
            OR remoteIp LIKE '%' || :query || '%'
            OR appName LIKE '%' || :query || '%'
            OR packageName LIKE '%' || :query || '%'
        )
        ORDER BY timestamp DESC
        """
    )
    fun pagingConnections(filterMode: String, query: String): PagingSource<Int, ConnectionEventEntity>

    @Query("SELECT * FROM connection_events ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentConnections(limit: Int = 500): List<ConnectionEventEntity>

    @Query("SELECT * FROM connection_events WHERE uid = :uid ORDER BY timestamp DESC LIMIT :limit")
    fun observeConnectionsForUid(uid: Int, limit: Int = 300): Flow<List<ConnectionEventEntity>>

    @Query("SELECT DISTINCT domain FROM connection_events WHERE remoteIp IN (:ips) AND domain != ''")
    suspend fun findDomainsSharingIps(ips: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConnectionEvent(event: ConnectionEventEntity): Long

    @Query("DELETE FROM connection_events")
    suspend fun clearConnectionEvents()

    @Query("DELETE FROM connection_events WHERE timestamp < :cutoffMs")
    suspend fun deleteConnectionsOlderThan(cutoffMs: Long)

    @Query("SELECT COUNT(*) FROM connection_events")
    suspend fun countConnections(): Int

    @Query("DELETE FROM connection_events WHERE id IN (SELECT id FROM connection_events ORDER BY timestamp ASC LIMIT :limit)")
    suspend fun deleteOldestConnections(limit: Int)

    @Query("UPDATE connection_events SET domain = :host WHERE remoteIp = :ip AND (domain = '' OR domain = :ip)")
    suspend fun backfillConnectionDomainForIp(ip: String, host: String)

    // Security & Privacy Alerts
    @Query("SELECT * FROM security_alerts WHERE dismissed = 0 ORDER BY timestamp DESC LIMIT :limit")
    fun observeActiveAlerts(limit: Int = 20): Flow<List<SecurityAlertEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlert(alert: SecurityAlertEntity): Long

    @Query("UPDATE security_alerts SET dismissed = 1 WHERE id = :id")
    suspend fun dismissAlert(id: Long)

    @Query("UPDATE security_alerts SET dismissed = 1 WHERE dismissed = 0")
    suspend fun dismissAllAlerts()

    @Query("UPDATE security_alerts SET dismissed = 1 WHERE dismissed = 0 AND alertType = 'NEW_DESTINATION' AND (domain GLOB '[0-9]*.[0-9]*.[0-9]*.[0-9]*' OR domain LIKE '%:%')")
    suspend fun dismissRawIpNewDestinationAlerts()

    @Query(
        """
        UPDATE security_alerts SET dismissed = 1
        WHERE dismissed = 0 AND alertType = 'NEW_DESTINATION' AND (
            appName LIKE 'UID %'
            OR domain GLOB '[0-9]*.[0-9]*.[0-9]*.[0-9]*'
            OR domain LIKE '%:%'
            OR domain LIKE '%-%-%'
            OR domain LIKE '%.1e100.net'
            OR domain LIKE '%.cloudfront.net'
            OR domain LIKE '%.akamaiedge.net'
            OR domain LIKE '%.googleapis.com'
            OR domain LIKE '%.gstatic.com'
            OR domain LIKE '%.googlevideo.com'
            OR domain LIKE '%.fbcdn.net'
            OR domain LIKE '%.tiktokcdn.com'
            OR domain LIKE '%.whatsapp.net'
        )
        """
    )
    suspend fun dismissNoisyNewDestinationAlerts()

    @Query("DELETE FROM security_alerts")
    suspend fun clearAlerts()

    @Query("DELETE FROM security_alerts WHERE timestamp < :cutoffMs")
    suspend fun deleteAlertsOlderThan(cutoffMs: Long)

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
    suspend fun pruneOlderThan(cutoffMs: Long) {
        deleteFlowsOlderThan(cutoffMs)
        deleteBucketsOlderThan(cutoffMs)
        deleteHourlyBucketsOlderThan(cutoffMs)
        deleteConnectionsOlderThan(cutoffMs)
        deleteAlertsOlderThan(cutoffMs)
    }

    @Transaction
    suspend fun trimOldestBatch(flowsToDelete: Int, connectionsToDelete: Int) {
        if (flowsToDelete > 0) deleteOldestFlows(flowsToDelete)
        if (connectionsToDelete > 0) deleteOldestConnections(connectionsToDelete)
    }

    @Transaction
    suspend fun recordFlowWithAggregates(flow: TrafficFlowEntity, isSystem: Boolean): Boolean {
        insertFlow(flow)
        val cleanDomain = flow.host.ifBlank { "unknown" }
        val existingDomain = getDomainStats(flow.uid, cleanDomain)
        val isNewDomain = existingDomain == null
        val country = OfflineCountryLookup.lookupCode(cleanDomain)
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
                    countryCode = country,
                    lastProtocol = flow.protocol,
                )
            } else {
                existingDomain.copy(
                    bytesSent = existingDomain.bytesSent + flow.bytesSent,
                    bytesReceived = existingDomain.bytesReceived + flow.bytesReceived,
                    hitCount = existingDomain.hitCount + 1,
                    lastSeenAt = maxOf(existingDomain.lastSeenAt, flow.timestamp),
                    countryCode = existingDomain.countryCode.ifBlank { country },
                    lastProtocol = flow.protocol.ifBlank { existingDomain.lastProtocol },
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
                    backgroundTxBytes = if (!flow.isForeground) flow.bytesSent else 0L,
                    backgroundRxBytes = if (!flow.isForeground) flow.bytesReceived else 0L,
                    screenOffTxBytes = if (!flow.screenOn) flow.bytesSent else 0L,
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
        return isNewDomain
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
        screenOn: Boolean = true,
        isForeground: Boolean = true,
    ) {
        val sent = bytesSentDelta.coerceAtLeast(0L)
        val recv = bytesReceivedDelta.coerceAtLeast(0L)
        if (sent <= 0L && recv <= 0L && domain.isBlank()) return

        val screenOffSent = if (!screenOn) sent else 0L
        val screenOffRecv = if (!screenOn) recv else 0L
        val bgSent = if (!isForeground) sent else 0L
        val bgRecv = if (!isForeground) recv else 0L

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
                        screenOffTxBytes = screenOffSent,
                        screenOffRxBytes = screenOffRecv,
                        backgroundTxBytes = bgSent,
                        backgroundRxBytes = bgRecv,
                    )
                } else {
                    existingBucket.copy(
                        rxBytes = existingBucket.rxBytes + recv,
                        txBytes = existingBucket.txBytes + sent,
                        screenOffTxBytes = existingBucket.screenOffTxBytes + screenOffSent,
                        screenOffRxBytes = existingBucket.screenOffRxBytes + screenOffRecv,
                        backgroundTxBytes = existingBucket.backgroundTxBytes + bgSent,
                        backgroundRxBytes = existingBucket.backgroundRxBytes + bgRecv,
                    )
                }
            )
            val hourStart = (timestamp / BUCKET_HOUR_MS) * BUCKET_HOUR_MS
            val existingHour = getHourlyBucket(uid, hourStart)
            upsertHourlyBucket(
                if (existingHour == null) {
                    HourlyTrafficBucketEntity(
                        uid = uid,
                        hourStartMs = hourStart,
                        rxBytes = recv,
                        txBytes = sent,
                        blockedCount = 0,
                        screenOffTxBytes = screenOffSent,
                        screenOffRxBytes = screenOffRecv,
                        backgroundTxBytes = bgSent,
                        backgroundRxBytes = bgRecv,
                    )
                } else {
                    existingHour.copy(
                        rxBytes = existingHour.rxBytes + recv,
                        txBytes = existingHour.txBytes + sent,
                        screenOffTxBytes = existingHour.screenOffTxBytes + screenOffSent,
                        screenOffRxBytes = existingHour.screenOffRxBytes + screenOffRecv,
                        backgroundTxBytes = existingHour.backgroundTxBytes + bgSent,
                        backgroundRxBytes = existingHour.backgroundRxBytes + bgRecv,
                    )
                }
            )
        }

        if (domain.isNotBlank()) {
            val existingDomain = getDomainStats(uid, domain)
            val country = OfflineCountryLookup.lookupCode(domain)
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
                        countryCode = country,
                    )
                } else {
                    existingDomain.copy(
                        bytesSent = existingDomain.bytesSent + sent,
                        bytesReceived = existingDomain.bytesReceived + recv,
                        hitCount = existingDomain.hitCount + 1,
                        lastSeenAt = maxOf(existingDomain.lastSeenAt, timestamp),
                        countryCode = existingDomain.countryCode.ifBlank { country },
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
                    backgroundTxBytes = bgSent,
                    backgroundRxBytes = bgRecv,
                    screenOffTxBytes = screenOffSent,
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
                    backgroundTxBytes = existingApp.backgroundTxBytes + bgSent,
                    backgroundRxBytes = existingApp.backgroundRxBytes + bgRecv,
                    screenOffTxBytes = existingApp.screenOffTxBytes + screenOffSent,
                )
            }
        )
    }

    @Transaction
    suspend fun recordConnectionWithAggregates(
        event: ConnectionEventEntity,
        isSystem: Boolean,
    ): Boolean {
        insertConnectionEvent(event)
        val cleanDomain = event.domain.ifBlank { event.remoteIp }
        var isNewDomain = false
        if (cleanDomain.isNotBlank()) {
            val existingDomain = getDomainStats(event.uid, cleanDomain)
            isNewDomain = existingDomain == null
            val country = event.countryCode.ifBlank { OfflineCountryLookup.lookupCode(cleanDomain, event.remoteIp) }
            upsertDomainStats(
                if (existingDomain == null) {
                    AppDomainStatsEntity(
                        uid = event.uid,
                        domain = cleanDomain,
                        bytesSent = event.bytesSent,
                        bytesReceived = event.bytesReceived,
                        hitCount = 1,
                        blockedCount = if (event.blocked) 1 else 0,
                        lastSeenAt = event.timestamp,
                        countryCode = country,
                        lastProtocol = event.protocol,
                    )
                } else {
                    existingDomain.copy(
                        hitCount = existingDomain.hitCount + 1,
                        blockedCount = existingDomain.blockedCount + if (event.blocked) 1 else 0,
                        lastSeenAt = maxOf(existingDomain.lastSeenAt, event.timestamp),
                        countryCode = existingDomain.countryCode.ifBlank { country },
                        lastProtocol = event.protocol.ifBlank { existingDomain.lastProtocol },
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
            val hourStart = (event.timestamp / BUCKET_HOUR_MS) * BUCKET_HOUR_MS
            val existingHour = getHourlyBucket(event.uid, hourStart)
            upsertHourlyBucket(
                if (existingHour == null) {
                    HourlyTrafficBucketEntity(
                        uid = event.uid,
                        hourStartMs = hourStart,
                        rxBytes = 0L,
                        txBytes = 0L,
                        blockedCount = 1,
                    )
                } else {
                    existingHour.copy(blockedCount = existingHour.blockedCount + 1)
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
                    bytesSent = event.bytesSent,
                    bytesReceived = event.bytesReceived,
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
        return isNewDomain
    }

    data class PendingConnectionInsert(
        val event: ConnectionEventEntity,
        val isSystem: Boolean,
    )

    data class RecordedConnectionResult(
        val event: ConnectionEventEntity,
        val existingDomainCountBefore: Int,
        val isNewDomain: Boolean,
    )

    @Transaction
    suspend fun recordConnectionsBatch(
        items: List<PendingConnectionInsert>,
    ): List<RecordedConnectionResult> {
        if (items.isEmpty()) return emptyList()
        val results = ArrayList<RecordedConnectionResult>(items.size)
        for (item in items) {
            val countBefore = countDomainsForUid(item.event.uid)
            val isNew = recordConnectionWithAggregates(item.event, item.isSystem)
            results.add(
                RecordedConnectionResult(
                    event = item.event,
                    existingDomainCountBefore = countBefore,
                    isNewDomain = isNew,
                )
            )
        }
        return results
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
        const val BUCKET_HOUR_MS = 3_600_000L // 1-hour rollup buckets
    }
}
