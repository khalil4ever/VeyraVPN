package com.example.vpn

import com.example.data.api.VpnServerDto

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    RECONNECTING,
    CONNECTED,
    ERROR,
}

data class VpnTunnelState(
    val status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val activeServer: VpnServerDto? = null,
    val connectedSinceEpochMs: Long? = null,
    val txBytes: Long = 0L,
    val rxBytes: Long = 0L,
    val txPackets: Long = 0L,
    val rxPackets: Long = 0L,
    val dnsQueriesRelayed: Long = 0L,
    val udpPacketsForwarded: Long = 0L,
    val udpHelperForwarded: Long = 0L,
    val lastLatencyMs: Int? = null,
    val handshakeStatus: String = "Idle",
    val activeDnsIp: String = "1.1.1.1",
    val strictAllTraffic: Boolean = false,
    val reconnectAttempt: Int = 0,
    val reconnectMaxAttempts: Int = 5,
    val nextReconnectInSec: Int? = null,
    val reconnectReason: String? = null,
    val trialRemainingSec: Int? = null,
    val diagnosticLogs: List<String> = emptyList(),
    val errorMessage: String? = null,
    val errorEventId: Long = 0L,
)
