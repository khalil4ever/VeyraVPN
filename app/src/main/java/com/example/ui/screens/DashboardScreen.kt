package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.VpnUiState
import com.example.ui.components.VeyraConnectButton
import com.example.ui.components.VeyraIpNetworkCard
import com.example.ui.components.VeyraLatencyBadge
import com.example.ui.components.VeyraProtocolPill
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.components.formatDurationHms
import com.example.ui.components.formatTrafficBytes
import com.example.ui.components.shortProtocolName
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors
import com.example.vpn.ConnectionStatus
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(
    uiState: VpnUiState,
    onConnectToggle: () -> Unit,
    onReconnect: () -> Unit,
    onRefreshPublicIp: () -> Unit,
    onPublicIpCopied: (String) -> Unit,
    onOpenServers: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenConnectionDetails: () -> Unit,
    onOpenUpdates: () -> Unit
) {
    val ext = LocalVeyraColors.current
    val tunnel = uiState.tunnelState
    val displayedServer = tunnel.activeServer ?: uiState.selectedServer
    val latencyProbe = displayedServer?.let { uiState.latencyMap[it.id] }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tunnel.status, tunnel.connectedSinceEpochMs) {
        if (tunnel.status == ConnectionStatus.CONNECTED && tunnel.connectedSinceEpochMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val durationSec = if (tunnel.status == ConnectionStatus.CONNECTED && tunnel.connectedSinceEpochMs != null) {
        ((nowMs - tunnel.connectedSinceEpochMs) / 1000L).coerceAtLeast(0L)
    } else 0L

    val statusColor = when {
        uiState.isDisconnecting -> MaterialTheme.colorScheme.onSurfaceVariant
        tunnel.status == ConnectionStatus.CONNECTED -> ext.accentConnected
        tunnel.status == ConnectionStatus.CONNECTING || tunnel.status == ConnectionStatus.RECONNECTING -> ext.accentConnecting
        tunnel.status == ConnectionStatus.ERROR -> ext.accentError
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val statusHeadline = when {
        uiState.isDisconnecting -> "Disconnecting…"
        tunnel.status == ConnectionStatus.CONNECTED -> "Encrypted & Protected"
        tunnel.status == ConnectionStatus.CONNECTING -> "Establishing Tunnel…"
        tunnel.status == ConnectionStatus.RECONNECTING -> "Reconnecting Tunnel…"
        tunnel.status == ConnectionStatus.ERROR -> "Connection Failed"
        else -> "Not Protected"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ext.heroGlowTop, MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background)
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Brand & Quick Actions Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_veyra_emblem),
                contentDescription = "Veyra VPN",
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Veyra VPN",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (uiState.license.verifiedOnline) "Licensed • 1 Device" else "Licensed • Offline Grace",
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.accentConnected
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ext.surfaceElevated,
                border = BorderStroke(1.dp, ext.borderSubtle),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenAccount)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = "License",
                        tint = ext.accentConnected,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = uiState.license.session?.keyHint?.takeLast(4)?.let { "••$it" } ?: "PRO",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(Modifier.width(6.dp))

            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        // GitHub Release Update Alert Banner (if newer versionCode detected)
        AnimatedVisibility(visible = uiState.appUpdate.availableUpdate != null) {
            val upd = uiState.appUpdate.availableUpdate
            if (upd != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ext.accentCobalt.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ext.accentCobalt.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenUpdates)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = ext.accentCobalt,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Update v${upd.versionName} Available",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "Signed GitHub Release • Tap to review & install",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = ext.accentCobalt
                        )
                    }
                }
            }
        }

        // Hero Status & Connect Button Area
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = statusHeadline,
                    style = MaterialTheme.typography.titleMedium,
                    color = statusColor
                )
            }

            Spacer(Modifier.height(4.dp))

            Text(
                text = when (tunnel.status) {
                    ConnectionStatus.CONNECTED -> formatDurationHms(durationSec)
                    ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING -> tunnel.handshakeStatus
                    ConnectionStatus.ERROR -> "Tunnel unavailable"
                    ConnectionStatus.DISCONNECTED -> "Tap the shield to establish a secure tunnel"
                },
                style = if (tunnel.status == ConnectionStatus.CONNECTED) {
                    MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = if (tunnel.status == ConnectionStatus.CONNECTED) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(14.dp))

            VeyraConnectButton(
                status = tunnel.status,
                isDisconnecting = uiState.isDisconnecting,
                enabled = !uiState.isFeedLoading || uiState.servers.isNotEmpty(),
                onClick = onConnectToggle
            )
        }

        // Connection Error Card with Reconnect CTA
        AnimatedVisibility(visible = tunnel.status == ConnectionStatus.ERROR && !tunnel.errorMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, ext.accentError.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = ext.accentError,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = tunnel.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onReconnect,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.accentError,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Reconnect", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // IP Address & Network Status Card
        VeyraIpNetworkCard(
            mobileIpInfo = uiState.mobileIpInfo,
            tunnelStatus = tunnel.status,
            publicIpState = uiState.publicIp,
            onRefreshIp = onRefreshPublicIp,
            onIpCopied = onPublicIpCopied
        )

        // Selected Server Shortcut Card
        VeyraSurfaceCard(onClick = onOpenServers) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ext.surfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    val flag = displayedServer?.regionFlag.orEmpty()
                    if (flag.isNotBlank()) {
                        Text(text = flag, style = MaterialTheme.typography.titleLarge)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = ext.accentCobalt
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayedServer?.profileName?.ifBlank { displayedServer.regionName }
                            ?: if (uiState.isFeedLoading) "Syncing servers…" else "Select Server",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (displayedServer != null) {
                            Text(
                                text = displayedServer.regionName.ifBlank { displayedServer.regionCode },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            VeyraProtocolPill(
                                label = shortProtocolName(displayedServer.protocol, displayedServer.protocolLabel)
                            )
                        } else {
                            Text(
                                text = uiState.feedError ?: "Tap to choose a server",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    VeyraLatencyBadge(
                        latencyMs = if (tunnel.status == ConnectionStatus.CONNECTED && tunnel.lastLatencyMs != null) {
                            tunnel.lastLatencyMs
                        } else {
                            latencyProbe?.latencyMs
                        },
                        reachable = latencyProbe?.reachable
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Change",
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.accentCobalt
                    )
                }
            }
        }

        // Upload & Download Real Traffic Statistics Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VeyraSurfaceCard(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = null,
                        tint = ext.accentConnected,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "DOWNLOAD",
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = formatTrafficBytes(tunnel.rxBytes),
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${tunnel.rxPackets} pkts",
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
            }

            VeyraSurfaceCard(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = null,
                        tint = ext.accentCobalt,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "UPLOAD",
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.textMuted
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = formatTrafficBytes(tunnel.txBytes),
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${tunnel.txPackets} pkts",
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.textMuted
                )
            }
        }

        // Network & Connection Details Shortcut Card
        VeyraSurfaceCard(onClick = onOpenConnectionDetails) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = ext.accentCobalt,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${uiState.mobileIpInfo.networkType} • ${uiState.mobileIpInfo.ipAddress.orEmpty().ifBlank { "No IP" }}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = ext.textMuted,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "DNS ${uiState.preferences.dnsProvider.label} (${uiState.preferences.dnsProvider.primaryIp}) • ${uiState.servers.size} nodes",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "Connection details",
                    tint = ext.textMuted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = ext.textMuted
                )
            }
        }

        Spacer(Modifier.height(6.dp))
    }
}
