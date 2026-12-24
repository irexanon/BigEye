package com.example.daemon

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DaemonRule(
    val id: Long,
    val name: String,
    val hostPattern: String,
    val pathPattern: String,
    val actionType: String,
    val matchKey: String,
    val targetValue: String,
)

@Serializable
data class DaemonDomainBlock(
    val uid: Int,
    val domain: String,
    val includeSubdomains: Boolean = true,
)

@Serializable
data class DaemonConfig(
    val proxyPort: Int = 18888,
    val dnsPort: Int = 18853,
    val appUid: Int = -1,
    val caCertPem: String = "",
    val caKeyPem: String = "",
    val globalCaptureAll: Boolean = false,
    val inspectedUids: Set<Int> = emptySet(),
    val blockedUids: Set<Int> = emptySet(),
    val blockedDomains: List<DaemonDomainBlock> = emptyList(),
    val rules: List<DaemonRule> = emptyList(),
)

@Serializable
sealed interface DaemonCommand {
    @Serializable
    @SerialName("auth")
    data class Auth(val token: String) : DaemonCommand

    @Serializable
    @SerialName("config")
    data class UpdateConfig(val config: DaemonConfig) : DaemonCommand

    @Serializable
    @SerialName("breakpoint")
    data class ResolveBreakpoint(
        val interceptId: String,
        val drop: Boolean = false,
        val method: String = "",
        val path: String = "",
        val statusCode: Int = 200,
        val headersJson: String = "{}",
        val body: String = "",
    ) : DaemonCommand

    @Serializable
    @SerialName("shutdown")
    data object Shutdown : DaemonCommand
}

@Serializable
sealed interface DaemonEvent {
    @Serializable
    @SerialName("heartbeat")
    data class Heartbeat(
        val pid: Int,
        val proxyPort: Int,
        val dnsPort: Int,
        val activeConnections: Int,
        val uptimeSec: Long,
    ) : DaemonEvent

    @Serializable
    @SerialName("flow")
    data class FlowCaptured(
        val uid: Int,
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
    ) : DaemonEvent

    @Serializable
    @SerialName("stats")
    data class NetStatsDelta(
        val uid: Int,
        val domain: String,
        val bytesSentDelta: Long,
        val bytesReceivedDelta: Long,
        val timestamp: Long,
    ) : DaemonEvent

    @Serializable
    @SerialName("conn")
    data class ConnectionObserved(
        val uid: Int,
        val domain: String,
        val remoteIp: String,
        val remotePort: Int,
        val protocol: String,
        val blocked: Boolean,
        val timestamp: Long,
    ) : DaemonEvent

    @Serializable
    @SerialName("dns_ips")
    data class DnsResolved(
        val uid: Int,
        val domain: String,
        val ips: List<String>,
        val blocked: Boolean,
        val timestamp: Long,
    ) : DaemonEvent

    @Serializable
    @SerialName("breakpoint")
    data class BreakpointPaused(
        val interceptId: String,
        val phase: String,
        val uid: Int,
        val method: String,
        val scheme: String,
        val host: String,
        val port: Int,
        val path: String,
        val statusCode: Int,
        val headersJson: String,
        val body: String,
    ) : DaemonEvent
}
