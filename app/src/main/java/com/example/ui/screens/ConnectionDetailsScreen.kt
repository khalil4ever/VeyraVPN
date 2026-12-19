package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.ui.VpnUiState
import com.example.ui.components.VeyraSectionLabel
import com.example.ui.components.VeyraSubScreenHeader
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.components.formatTrafficBytes
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors

@Composable
fun ConnectionDetailsScreen(
    uiState: VpnUiState,
    onBack: () -> Unit,
    onCopyLogs: (String) -> Unit
) {
    val ext = LocalVeyraColors.current
    val tunnel = uiState.tunnelState
    val server = tunnel.activeServer ?: uiState.selectedServer
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        VeyraSubScreenHeader(
            title = "Connection Details",
            subtitle = tunnel.status.name,
            onBack = onBack,
            trailing = {
                IconButton(
                    onClick = {
                        val logDump = tunnel.diagnosticLogs.joinToString("\n").ifBlank { "No diagnostic entries yet." }
                        clipboard.setText(AnnotatedString(logDump))
                        onCopyLogs("Diagnostic logs copied to clipboard.")
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy diagnostic logs",
                        tint = ext.accentCobalt
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            VeyraSectionLabel("Active Tunnel")
            VeyraSurfaceCard {
                DetailRow("Status", tunnel.status.name)
                DetailRow("Handshake", tunnel.handshakeStatus)
                DetailRow("Server Profile", server?.profileName?.ifBlank { "None" } ?: "None")
                DetailRow("Region", server?.regionName?.ifBlank { server.regionCode } ?: "—")
                DetailRow("Protocol", server?.protocolLabel?.ifBlank { server.protocol } ?: "—")
                DetailRow("Transport", server?.transport?.uppercase()?.ifBlank { "WS" } ?: "—")
                DetailRow("TLS Protection", if (server?.isTlsEnabled == true) "Enabled (TLS)" else "WebSocket Tunnel")
                DetailRow("Measured Latency", tunnel.lastLatencyMs?.let { "$it ms" } ?: "—")
                DetailRow("DNS Resolver", "${uiState.preferences.dnsProvider.label} (${tunnel.activeDnsIp})")
                DetailRow("Routing Policy", if (tunnel.strictAllTraffic) "Strict Full-Device (0.0.0.0/0)" else "Standard")
                DetailRow(
                    "Underlying Network",
                    "${uiState.mobileIpInfo.networkType} (${uiState.mobileIpInfo.ipAddress.orEmpty().ifBlank { "Offline" }})",
                    isLast = true
                )
            }

            VeyraSectionLabel("Real-Time Counters")
            VeyraSurfaceCard {
                DetailRow("Received (RX)", "${formatTrafficBytes(tunnel.rxBytes)} (${tunnel.rxPackets} packets)")
                DetailRow("Transmitted (TX)", "${formatTrafficBytes(tunnel.txBytes)} (${tunnel.txPackets} packets)")
                DetailRow("DNS Queries Relayed", tunnel.dnsQueriesRelayed.toString())
                DetailRow("UDP Packets Forwarded", tunnel.udpPacketsForwarded.toString(), isLast = true)
            }

            VeyraSectionLabel("Tunnel Diagnostic Log (UTC)")
            VeyraSurfaceCard {
                if (tunnel.diagnosticLogs.isEmpty()) {
                    Text(
                        text = "Connect to a server to inspect live tunnel handshake and routing diagnostics.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.surfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            tunnel.diagnosticLogs.asReversed().forEach { entry ->
                                Text(
                                    text = entry,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    isLast: Boolean = false
) {
    val ext = LocalVeyraColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
    if (!isLast) {
        HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
    }
}
