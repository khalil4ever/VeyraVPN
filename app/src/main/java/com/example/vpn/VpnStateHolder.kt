package com.example.vpn

import com.example.data.api.VpnServerDto
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object VpnStateHolder {
    private val _state = MutableStateFlow(VpnTunnelState())
    val state: StateFlow<VpnTunnelState> = _state.asStateFlow()

    fun onServerSelected(server: VpnServerDto) {
        _state.update { current ->
            when (current.status) {
                ConnectionStatus.DISCONNECTED,
                ConnectionStatus.ERROR -> current.copy(
                    status = ConnectionStatus.DISCONNECTED,
                    activeServer = server,
                    handshakeStatus = "Idle",
                    reconnectAttempt = 0,
                    nextReconnectInSec = null,
                    reconnectReason = null,
                    errorMessage = null,
                )

                ConnectionStatus.CONNECTED,
                ConnectionStatus.CONNECTING,
                ConnectionStatus.RECONNECTING -> current
            }
        }
    }

    fun setConnecting(
        server: VpnServerDto,
        dnsIp: String,
        strictAllTraffic: Boolean,
        reconnectAttempt: Int = 0,
        reconnectMaxAttempts: Int = 5,
    ) {
        val protocol = server.protocolLabel.ifBlank { server.protocol }
        val statusEntry = if (reconnectAttempt > 0) {
            val maxStr = if (reconnectMaxAttempts <= 0) "∞" else reconnectMaxAttempts.toString()
            "Reconnecting ($reconnectAttempt/$maxStr) • Protocol: $protocol"
        } else {
            "Connecting • Protocol: $protocol"
        }

        _state.update {
            VpnTunnelState(
                status = ConnectionStatus.CONNECTING,
                activeServer = server,
                handshakeStatus = if (reconnectAttempt > 0) {
                    "Reconnecting ($reconnectAttempt)…"
                } else {
                    "Protocol: $protocol"
                },
                activeDnsIp = dnsIp,
                strictAllTraffic = strictAllTraffic,
                reconnectAttempt = reconnectAttempt,
                reconnectMaxAttempts = reconnectMaxAttempts,
                diagnosticLogs = appendLog(emptyList(), statusEntry),
            )
        }
    }

    fun updateConnectingStatus(
        handshakeStatus: String,
        diagnostic: String? = null,
    ) {
        _state.update { current ->
            if (current.status != ConnectionStatus.CONNECTING) {
                current
            } else {
                val logs = if (!diagnostic.isNullOrBlank()) {
                    appendLog(current.diagnosticLogs, diagnostic)
                } else {
                    current.diagnosticLogs
                }
                current.copy(
                    handshakeStatus = handshakeStatus,
                    diagnosticLogs = logs,
                )
            }
        }
    }

    fun setReconnecting(
        server: VpnServerDto,
        attempt: Int,
        maxAttempts: Int,
        nextInSec: Int,
        reason: String,
        dnsIp: String,
        strictAllTraffic: Boolean,
    ) {
        val maxStr = if (maxAttempts <= 0) "∞" else maxAttempts.toString()
        _state.update { current ->
            current.copy(
                status = ConnectionStatus.RECONNECTING,
                activeServer = server,
                connectedSinceEpochMs = null,
                handshakeStatus = "Reconnecting ($attempt/$maxStr) in ${nextInSec}s",
                activeDnsIp = dnsIp,
                strictAllTraffic = strictAllTraffic,
                reconnectAttempt = attempt,
                reconnectMaxAttempts = maxAttempts,
                nextReconnectInSec = nextInSec,
                reconnectReason = reason,
                diagnosticLogs = appendLog(
                    current.diagnosticLogs,
                    "$reason • Retry $attempt/$maxStr in ${nextInSec}s",
                ),
                errorMessage = null,
            )
        }
    }

    fun updateReconnectCountdown(nextInSec: Int) {
        _state.update { current ->
            if (current.status == ConnectionStatus.RECONNECTING) {
                val maxStr = if (current.reconnectMaxAttempts <= 0) {
                    "∞"
                } else {
                    current.reconnectMaxAttempts.toString()
                }
                current.copy(
                    handshakeStatus = "Reconnecting (${current.reconnectAttempt}/$maxStr) in ${nextInSec}s",
                    nextReconnectInSec = nextInSec,
                )
            } else {
                current
            }
        }
    }

    fun setConnected(
        server: VpnServerDto,
        latencyMs: Int?,
        handshakeStatus: String,
        dnsIp: String,
        strictAllTraffic: Boolean,
    ) {
        val protocol = server.protocolLabel.ifBlank { server.protocol }
        _state.update { current ->
            current.copy(
                status = ConnectionStatus.CONNECTED,
                activeServer = server,
                connectedSinceEpochMs = System.currentTimeMillis(),
                lastLatencyMs = latencyMs,
                handshakeStatus = handshakeStatus,
                activeDnsIp = dnsIp,
                strictAllTraffic = strictAllTraffic,
                reconnectAttempt = 0,
                nextReconnectInSec = null,
                reconnectReason = null,
                trialRemainingSec = null,
                diagnosticLogs = appendLog(current.diagnosticLogs, "Connected • Protocol: $protocol"),
                errorMessage = null,
            )
        }
    }

    fun updateTrialRemainingSeconds(remainingSec: Int?) {
        _state.update { current ->
            if (current.status == ConnectionStatus.CONNECTED) {
                current.copy(trialRemainingSec = remainingSec)
            } else {
                current
            }
        }
    }

    fun setDisconnected(reason: String = "Disconnected") {
        _state.update { current ->
            current.copy(
                status = ConnectionStatus.DISCONNECTED,
                connectedSinceEpochMs = null,
                handshakeStatus = "Idle",
                reconnectAttempt = 0,
                nextReconnectInSec = null,
                reconnectReason = null,
                trialRemainingSec = null,
                diagnosticLogs = appendLog(current.diagnosticLogs, reason),
                errorMessage = null,
            )
        }
    }

    fun setError(server: VpnServerDto?, message: String) {
        val protocolSuffix = server?.protocolLabel?.takeIf { it.isNotBlank() }?.let {
            " • Protocol: $it"
        } ?: ""
        _state.update { current ->
            current.copy(
                status = ConnectionStatus.ERROR,
                activeServer = server ?: current.activeServer,
                connectedSinceEpochMs = null,
                handshakeStatus = "Not Connected",
                reconnectAttempt = 0,
                nextReconnectInSec = null,
                reconnectReason = null,
                trialRemainingSec = null,
                diagnosticLogs = appendLog(current.diagnosticLogs, "Not connected$protocolSuffix"),
                errorMessage = message,
                errorEventId = System.nanoTime(),
            )
        }
    }

    fun appendDiagnostic(message: String) {
        _state.update { current ->
            current.copy(diagnosticLogs = appendLog(current.diagnosticLogs, message))
        }
    }

    fun recordTx(bytes: Int) {
        if (bytes <= 0) return
        _state.update { current ->
            current.copy(
                txBytes = current.txBytes + bytes.toLong(),
                txPackets = current.txPackets + 1L,
            )
        }
    }

    fun recordRx(bytes: Int, dnsRelayed: Boolean = false) {
        if (bytes <= 0) return
        _state.update { current ->
            current.copy(
                rxBytes = current.rxBytes + bytes.toLong(),
                rxPackets = current.rxPackets + 1L,
                dnsQueriesRelayed = if (dnsRelayed) current.dnsQueriesRelayed + 1L else current.dnsQueriesRelayed,
            )
        }
    }

    fun recordUdpForwarded(helperRedirect: Boolean) {
        _state.update { current ->
            current.copy(
                udpPacketsForwarded = current.udpPacketsForwarded + 1L,
                udpHelperForwarded = if (helperRedirect) current.udpHelperForwarded + 1L else current.udpHelperForwarded,
            )
        }
    }

    private fun appendLog(existing: List<String>, entry: String): List<String> {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        return (existing + "[$stamp] $entry").takeLast(40)
    }
}
