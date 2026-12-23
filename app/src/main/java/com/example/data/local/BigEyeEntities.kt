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
    val lastDomain: String,
    val lastActiveAt: Long,
    val isSystem: Boolean,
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
    val lastSeenAt: Long,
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
    val bypassPinningHint: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
)
