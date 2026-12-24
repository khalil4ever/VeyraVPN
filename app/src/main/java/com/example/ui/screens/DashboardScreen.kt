package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.api.VpnServerDto
import com.example.data.preferences.SavedFastIp
import com.example.ui.VpnUiState
import com.example.ui.components.VeyraConnectButton
import com.example.ui.components.VeyraGradientButton
import com.example.ui.components.VeyraHeroStageBackdrop
import com.example.ui.components.VeyraIpNetworkCard
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.components.formatDurationHms
import com.example.ui.components.formatTrafficBytes
import com.example.ui.components.shortProtocolName
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraMotion
import com.example.ui.theme.VeyraRadius
import com.example.ui.theme.VeyraSpacing
import com.example.vpn.ConnectionStatus
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(
    uiState: VpnUiState,
    onConnectToggle: () -> Unit,
    onReconnect: () -> Unit,
    onQuickSelectServer: (VpnServerDto) -> Unit,
    onRefreshPublicIp: () -> Unit,
    onPublicIpCopied: (String) -> Unit,
    onToggleSaveCurrent: () -> Unit = {},
    onConnectSavedFastIp: (SavedFastIp) -> Unit = {},
    onRemoveSavedFastIp: (String) -> Unit = {},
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

    val heroGlowColor by animateColorAsState(
        targetValue = when {
            uiState.isDisconnecting -> ext.textMuted
            tunnel.status == ConnectionStatus.CONNECTED -> ext.accentConnected
            tunnel.status == ConnectionStatus.CONNECTING || tunnel.status == ConnectionStatus.RECONNECTING -> ext.accentConnecting
            tunnel.status == ConnectionStatus.ERROR -> ext.accentError
            else -> ext.gradientAccentStart
        },
        animationSpec = tween(480),
        label = "heroGlowColor"
    )

    val statusPillText = when {
        uiState.isDisconnecting -> "Disconnecting"
        tunnel.status == ConnectionStatus.CONNECTED -> "Protected"
        tunnel.status == ConnectionStatus.CONNECTING -> "Connecting…"
        tunnel.status == ConnectionStatus.RECONNECTING -> "Reconnecting…"
        tunnel.status == ConnectionStatus.ERROR -> "Not Connected"
        else -> "Unprotected"
    }

    val liveLatencyMs = if (tunnel.status == ConnectionStatus.CONNECTED && tunnel.lastLatencyMs != null) {
        tunnel.lastLatencyMs
    } else {
        latencyProbe?.latencyMs
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
    ) {
        // =====================================================================
        // HERO STAGE: Micro-grid + dotted world map + curved valley + squircle
        // =====================================================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(438.dp)
        ) {
            VeyraHeroStageBackdrop(
                glowColor = heroGlowColor,
                backgroundColor = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = VeyraSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(14.dp))

                // Top Brand Header + Gradient Licensed Pill + Settings Icon
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_veyra_emblem),
                        contentDescription = "Godki 5.0 VPN",
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Godki 5.0 VPN",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )

                    // Signature periwinkle-violet gradient pill badge (opens Account/License)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(VeyraRadius.pill))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(ext.gradientAccentStart, ext.gradientAccentEnd)
                                )
                            )
                            .border(
                                width = 0.8.dp,
                                color = Color.White.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(VeyraRadius.pill)
                            )
                            .clickable(onClick = onOpenAccount)
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = "License",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (uiState.license.verifiedOnline) "Licensed" else "Active",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White
                            )
                        }
                    }

                    Spacer(Modifier.width(4.dp))

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(Modifier.height(24.dp))

                // Centered Status Pill Badge ("Protected" emerald pill when connected)
                val pillFilled = tunnel.status == ConnectionStatus.CONNECTED
                Surface(
                    shape = RoundedCornerShape(VeyraRadius.pill),
                    color = if (pillFilled) ext.accentConnected else ext.surfaceElevated.copy(alpha = 0.85f),
                    border = if (pillFilled) null else BorderStroke(1.dp, heroGlowColor.copy(alpha = 0.42f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = if (pillFilled) Color(0xFF042219) else heroGlowColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = statusPillText,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (pillFilled) Color(0xFF042219) else MaterialTheme.colorScheme.onSurface
                        )
                        if (tunnel.status == ConnectionStatus.CONNECTED) {
                            Text(
                                text = "• ${formatDurationHms(durationSec)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = Color(0xFF042219).copy(alpha = 0.85f)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                // Airy 3-Column Live Telemetry Strip (matching Reference Images 1-2)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeroTelemetryStat(
                        icon = Icons.Rounded.ArrowDownward,
                        iconTint = ext.accentConnected,
                        value = formatTrafficBytes(tunnel.rxBytes)
                    )
                    HeroTelemetryStat(
                        icon = Icons.Rounded.ArrowUpward,
                        iconTint = ext.accentError,
                        value = formatTrafficBytes(tunnel.txBytes)
                    )
                    HeroTelemetryStat(
                        icon = Icons.Rounded.SignalCellularAlt,
                        iconTint = ext.accentCobalt,
                        value = liveLatencyMs?.let { "$it ms" } ?: "—"
                    )
                }

                // Handshake status subtitle while connecting / reconnecting
                if (tunnel.status == ConnectionStatus.CONNECTING || tunnel.status == ConnectionStatus.RECONNECTING) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = tunnel.handshakeStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.accentConnecting,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.weight(1f))

                // Hero 3-Layer Gradient Power Squircle nestled cleanly over the valley crest
                VeyraConnectButton(
                    status = tunnel.status,
                    isDisconnecting = uiState.isDisconnecting,
                    enabled = !uiState.isFeedLoading || uiState.servers.isNotEmpty(),
                    onClick = onConnectToggle
                )

                Spacer(Modifier.height(10.dp))
            }
        }

        // =====================================================================
        // LOWER OBSIDIAN STAGE: Server Flag Carousel, Selector Pill, IP Card
        // =====================================================================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VeyraSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Interactive Circular Server/Region Flag Strip (unique regions from live feed)
            val regionHighlights = remember(uiState.servers, displayedServer?.id) {
                if (uiState.servers.isEmpty()) {
                    emptyList()
                } else {
                    val distinctByRegion = uiState.servers
                        .groupBy { it.regionCode.ifBlank { it.id } }
                        .values
                        .map { group ->
                            group.firstOrNull { it.id == displayedServer?.id } ?: group.first()
                        }
                    distinctByRegion
                }
            }

            if (regionHighlights.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(regionHighlights, key = { it.id }) { srv ->
                        val isSelected = srv.regionCode.isNotBlank() &&
                            srv.regionCode == displayedServer?.regionCode ||
                            srv.id == displayedServer?.id
                        val scale by animateFloatAsState(
                            targetValue = if (isSelected) 1.14f else 0.90f,
                            animationSpec = VeyraMotion.snappySpring(),
                            label = "flagScale"
                        )
                        val alpha by animateFloatAsState(
                            targetValue = if (isSelected) 1f else 0.48f,
                            animationSpec = tween(220),
                            label = "flagAlpha"
                        )

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .scale(scale)
                                .alpha(alpha)
                                .clip(CircleShape)
                                .background(ext.surfaceElevated)
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) ext.borderHighlight else ext.borderSubtle,
                                    shape = CircleShape
                                )
                                .clickable { onQuickSelectServer(srv) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (srv.regionFlag.isNotBlank()) {
                                Text(text = srv.regionFlag, fontSize = 22.sp)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Public,
                                    contentDescription = srv.regionName,
                                    tint = ext.accentCobalt,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Sleek Outlined Selected Server Capsule Pill (opens full ServersScreen)
            Surface(
                shape = RoundedCornerShape(VeyraRadius.pill),
                color = ext.surfaceGlass,
                border = BorderStroke(1.dp, ext.borderSubtle),
                modifier = Modifier
                    .clip(RoundedCornerShape(VeyraRadius.pill))
                    .clickable(onClick = onOpenServers)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = displayedServer?.let { srv ->
                            val region = srv.regionName.ifBlank { srv.profileName }
                            val proto = shortProtocolName(srv.protocol, srv.protocolLabel)
                            "$region • $proto"
                        } ?: if (uiState.isFeedLoading) "Syncing Servers…" else "Select Server",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Choose server",
                        tint = ext.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Connection Error Alert (when tunnel fails)
            AnimatedVisibility(visible = tunnel.status == ConnectionStatus.ERROR && !tunnel.errorMessage.isNullOrBlank()) {
                VeyraSurfaceCard(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    borderColor = ext.accentError.copy(alpha = 0.45f)
                ) {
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
                    Spacer(Modifier.height(12.dp))
                    VeyraGradientButton(
                        text = "Reconnect Tunnel",
                        onClick = onReconnect,
                        startColor = ext.accentError,
                        endColor = Color(0xFFC62828)
                    )
                }
            }

            // GitHub Releases Update Alert Banner (if newer versionCode detected)
            AnimatedVisibility(visible = uiState.appUpdate.availableUpdate != null) {
                val upd = uiState.appUpdate.availableUpdate
                if (upd != null) {
                    VeyraSurfaceCard(
                        onClick = onOpenUpdates,
                        borderColor = ext.accentCobalt.copy(alpha = 0.45f)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(ext.accentCobalt.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = ext.accentCobalt,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Update v${upd.versionName} Available",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Signed GitHub Release • Tap to review",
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

            // Polished IP Address & Network Status Card
            val savableServerId = if (tunnel.status == ConnectionStatus.CONNECTED) {
                tunnel.activeServer?.id
            } else {
                uiState.preferences.lastSuccessfulServerId
                    ?.takeIf { id -> uiState.servers.any { it.id == id } }
            }
            VeyraIpNetworkCard(
                mobileIpInfo = uiState.mobileIpInfo,
                tunnelStatus = tunnel.status,
                publicIpState = uiState.publicIp,
                onRefreshIp = onRefreshPublicIp,
                onIpCopied = onPublicIpCopied,
                isCurrentSaved = savableServerId != null &&
                    uiState.preferences.savedFastIps.any { it.serverId == savableServerId },
                canSaveCurrent = savableServerId != null,
                onToggleSaveCurrent = onToggleSaveCurrent
            )

            // Saved Fast IPs: tap a row to reconnect that exact server/IP
            if (uiState.preferences.savedFastIps.isNotEmpty()) {
                VeyraSurfaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = ext.accentConnecting,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Saved Fast IPs",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    uiState.preferences.savedFastIps.forEach { fav ->
                        val available = uiState.servers.any { it.id == fav.serverId && it.enabled }
                        val isActive = tunnel.status == ConnectionStatus.CONNECTED &&
                            tunnel.activeServer?.id == fav.serverId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(VeyraRadius.pill))
                                .background(ext.surfaceElevated.copy(alpha = if (available) 1f else 0.5f))
                                .clickable(enabled = available) { onConnectSavedFastIp(fav) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fav.exitIp.ifBlank { "Saved server" },
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = if (available) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        ext.textMuted
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        !available -> "${fav.label} • Unavailable"
                                        isActive -> "${fav.label} • Connected"
                                        else -> "${fav.label} • Tap to connect"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isActive) ext.accentConnected else ext.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = "Remove from Saved Fast IPs",
                                tint = ext.accentConnecting,
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .clickable { onRemoveSavedFastIp(fav.serverId) }
                                    .padding(2.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            // Compact Connection Details & DNS Shortcut Row
            VeyraSurfaceCard(onClick = onOpenConnectionDetails) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(ext.surfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dns,
                            contentDescription = null,
                            tint = ext.accentCobalt,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tunnel Telemetry & Logs",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "DNS ${uiState.preferences.dnsProvider.label} (${uiState.preferences.dnsProvider.primaryIp}) • ${uiState.servers.size} live nodes",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "Connection details",
                        tint = ext.textMuted
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun HeroTelemetryStat(
    icon: ImageVector,
    iconTint: Color,
    value: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1
        )
    }
}
