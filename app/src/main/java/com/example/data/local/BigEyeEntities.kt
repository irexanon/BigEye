package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "traffic_flows",
    indices = [
        Index(value = ["uid", "timestamp"]),
        Index(value = ["host"]),
        Index(value = ["timestamp"]),
    ],
)
data class TrafficFlowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: Int,
    val packageName: String,
    val appName: String,
    val protocol: String,
    val method: String,
    val scheme: String,
    val host: String,
    val port: Int,
    val path: String,
    val statusCode: Int,
    val requestHeadersJson: String,
    val requestBody: String,
    val responseHeadersJson: String,
    val responseBody: String,
    val contentType: String,
    val bytesSent: Long,
    val bytesReceived: Long,
    val durationMs: Long,
    val tlsStatus: String,
    val isPinnedError: Boolean,
    val isRewritten: Boolean,
    val isWebSocket: Boolean,
    val timestamp: Long,
    val isEncrypted: Boolean = true,
    val networkType: String = "UNKNOWN",
    val screenOn: Boolean = true,
    val isForeground: Boolean = true,
    val piiTagsCsv: String = "",
    val requestBodyFile: String = "",
    val responseBodyFile: String = "",
    val remoteIp: String = "",
)

@Entity(tableName = "app_monitor_stats")
data class AppMonitorStatsEntity(
    @PrimaryKey val uid: Int,
    val packageName: String,
    val appName: String,
    val bytesSent: Long,
    val bytesReceived: Long,
    val flowCount: Int,
    val domainCount: Int,
    val blockedCount: Int = 0,
    val lastDomain: String,
    val lastActiveAt: Long,
    val isSystem: Boolean,
    val backgroundTxBytes: Long = 0L,
    val backgroundRxBytes: Long = 0L,
    val screenOffTxBytes: Long = 0L,
)

@Entity(
    tableName = "app_domain_stats",
    indices = [Index(value = ["uid", "domain"], unique = true)],
)
data class AppDomainStatsEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: Int,
    val domain: String,
    val bytesSent: Long,
    val bytesReceived: Long,
    val hitCount: Int,
    val blockedCount: Int = 0,
    val lastSeenAt: Long,
    val countryCode: String = "",
    val lastProtocol: String = "",
)

@Entity(
    tableName = "traffic_buckets",
    indices = [
        Index(value = ["uid", "bucketStartMs"], unique = true),
        Index(value = ["bucketStartMs"]),
    ],
)
data class TrafficBucketEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: Int,
    val bucketStartMs: Long,
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val blockedCount: Int = 0,
    val screenOffTxBytes: Long = 0L,
    val screenOffRxBytes: Long = 0L,
    val backgroundTxBytes: Long = 0L,
    val backgroundRxBytes: Long = 0L,
)

@Entity(
    tableName = "hourly_traffic_buckets",
    indices = [
        Index(value = ["uid", "hourStartMs"], unique = true),
        Index(value = ["hourStartMs"]),
    ],
)
data class HourlyTrafficBucketEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: Int,
    val hourStartMs: Long,
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val blockedCount: Int = 0,
    val screenOffTxBytes: Long = 0L,
    val screenOffRxBytes: Long = 0L,
    val backgroundTxBytes: Long = 0L,
    val backgroundRxBytes: Long = 0L,
)

@Entity(
    tableName = "domain_rules",
    indices = [Index(value = ["uid", "domain"], unique = true)],
)
data class DomainRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: Int,
    val domain: String,
    val includeSubdomains: Boolean = true,
    val blockTraffic: Boolean = true,
    val resolvedIpsCsv: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "connection_events",
    indices = [
        Index(value = ["uid", "timestamp"]),
        Index(value = ["domain"]),
        Index(value = ["timestamp"]),
    ],
)
data class ConnectionEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: Int,
    val packageName: String,
    val appName: String,
    val domain: String,
    val remoteIp: String,
    val remotePort: Int,
    val protocol: String,
    val blocked: Boolean,
    val timestamp: Long,
    val bytesSent: Long = 0L,
    val bytesReceived: Long = 0L,
    val networkType: String = "UNKNOWN",
    val isEncrypted: Boolean = false,
    val screenOn: Boolean = true,
    val blockReason: String = "",
    val countryCode: String = "",
)

@Entity(tableName = "rewrite_rules")
data class RewriteRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val hostPattern: String,
    val pathPattern: String,
    val actionType: String,
    val matchKey: String,
    val targetValue: String,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "app_inspection_policies")
data class AppInspectionPolicyEntity(
    @PrimaryKey val uid: Int,
    val packageName: String,
    val inspectHttps: Boolean = false,
    val dropQuic: Boolean = true,
    val blockNetwork: Boolean = false,
    // Safety default: pinning bypass is strictly OFF until user confirms warning dialog
    val bypassPinningHint: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "security_alerts",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["dismissed"]),
    ],
)
data class SecurityAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: Int,
    val appName: String,
    val alertType: String,
    val title: String,
    val detail: String,
    val domain: String = "",
    val bytesCount: Long = 0L,
    val dismissed: Boolean = false,
    val timestamp: Long = System.currentTimeMillis(),
)
