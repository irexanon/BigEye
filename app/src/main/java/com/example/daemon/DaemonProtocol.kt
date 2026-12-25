package com.example.daemon

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object DaemonProtocolVersion {
    const val CURRENT = 2
    const val UNIX_SOCKET_NAME = "bigeye_daemon_ipc_v2"
}

@Serializable
data class HttpHeaderEntry(
    val name: String,
    val value: String,
)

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
    val protocolVersion: Int = DaemonProtocolVersion.CURRENT,
    val proxyPort: Int = 18888,
    val dnsPort: Int = 18853,
    val appUid: Int = -1,
    val caCertPem: String = "",
    val caKeyPem: String = "",
    val browserCaCertPem: String = "",
    val browserCaKeyPem: String = "",
    val browserUids: Set<Int> = emptySet(),
    val globalCaptureAll: Boolean = false,
    val inspectedUids: Set<Int> = emptySet(),
    val blockedUids: Set<Int> = emptySet(),
    val blockedDomains: List<DaemonDomainBlock> = emptyList(),
    val rules: List<DaemonRule> = emptyList(),
    val pcapOutputPath: String = "",
    val pcapEnabled: Boolean = false,
)

@Serializable
sealed interface DaemonCommand {
    @Serializable
    @SerialName("hello")
    data class Hello(
        val protocolVersion: Int = DaemonProtocolVersion.CURRENT,
        val clientUid: Int = -1,
    ) : DaemonCommand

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
        val headersJson: String = "[]",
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
        val protocolVersion: Int = DaemonProtocolVersion.CURRENT,
        val pid: Int,
        val proxyPort: Int,
        val dnsPort: Int,
        val activeConnections: Int,
        val uptimeSec: Long,
        val pcapActive: Boolean = false,
        val pcapMode: String = "OFF",
        val ipv6Bound: Boolean = false,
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
        val isEncrypted: Boolean = scheme.equals("https", true) || scheme.equals("wss", true),
        val remoteIp: String = "",
    ) : DaemonEvent

    @Serializable
    @SerialName("stats")
    data class NetStatsDelta(
        val uid: Int,
        val domain: String,
        val bytesSentDelta: Long,
        val bytesReceivedDelta: Long,
        val timestamp: Long,
        val isForeground: Boolean = true,
        val networkType: String = "UNKNOWN",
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
        val blockReason: String = "",
        val isEncrypted: Boolean = remotePort == 443 || protocol.equals("HTTPS", true),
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
