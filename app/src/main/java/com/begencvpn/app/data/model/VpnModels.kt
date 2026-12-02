package com.begencvpn.app.data.model

import kotlinx.serialization.Serializable

@Serializable
data class ServerNode(
    val id: String,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val uuid: String = "",
    val security: String = "",
    val network: String = "tcp",
    val path: String = "",
    val sni: String = "",
    val alpn: String = "",
    val fingerprint: String = "",
    val publicKey: String = "",
    val shortId: String = "",
    val rawLink: String = "",
    val latencyMs: Long = -1L
)

@Serializable
data class SubscriptionPayload(
    val url: String,
    val name: String,
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireTimestamp: Long = 0L,
    val updateIntervalHours: Int = 12,
    val supportUrl: String = "",
    val nodes: List<ServerNode> = emptyList()
)

@Serializable
data class SubscriptionItem(
    val id: String,
    val url: String,
    val name: String,
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireTimestamp: Long = 0L,
    val updateIntervalHours: Int = 12,
    val supportUrl: String = "",
    val lastUpdatedEpochMs: Long = 0L,
    val nodes: List<ServerNode> = emptyList()
) {
    val usedBytes: Long
        get() = (uploadBytes + downloadBytes).coerceAtLeast(0L)
}

@Serializable
data class TunnelConfig(
    val node: ServerNode,
    val dns: String = "1.1.1.1",
    val fallbackDns: String = "8.8.8.8",
    val mtu: Int = 1500,
    val bypassLan: Boolean = true,
    val enableIpv6: Boolean = false,
    val allowInsecure: Boolean = false
)

@Serializable
data class AppSettings(
    val dnsServer: String = "1.1.1.1",
    val fallbackDns: String = "8.8.8.8",
    val mtu: Int = 1500,
    val bypassLan: Boolean = true,
    val enableIpv6: Boolean = false,
    val allowInsecure: Boolean = false,
    val autoConnectOnBoot: Boolean = false,
    val languageCode: String = "en"
)

enum class VpnStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

data class TrafficSnapshot(
    val txBytes: Long = 0L,
    val rxBytes: Long = 0L,
    val txSpeed: Long = 0L,
    val rxSpeed: Long = 0L,
    val activeConns: Int = 0,
    val uptimeSec: Long = 0L
)

data class VpnRuntimeState(
    val status: VpnStatus = VpnStatus.DISCONNECTED,
    val activeNode: ServerNode? = null,
    val txBytes: Long = 0L,
    val rxBytes: Long = 0L,
    val txSpeed: Long = 0L,
    val rxSpeed: Long = 0L,
    val activeConns: Int = 0,
    val uptimeSec: Long = 0L,
    val errorMessage: String? = null,
    val isGoCoreActive: Boolean = false
)

data class LogEntry(
    val timestamp: String,
    val level: String,
    val message: String
)
