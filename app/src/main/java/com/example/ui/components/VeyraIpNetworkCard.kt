package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.PublicIpUiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraRadius
import com.example.ui.theme.VeyraSpacing
import com.example.vpn.ConnectionStatus
import com.example.vpn.MobileIpInfo

/**
 * IP Address & Network Status Card styled in Veyra VPN's Jet Obsidian + Periwinkle-Violet
 * & Emerald grouped card language.
 */
@Composable
fun VeyraIpNetworkCard(
    mobileIpInfo: MobileIpInfo,
    tunnelStatus: ConnectionStatus,
    publicIpState: PublicIpUiState,
    onRefreshIp: () -> Unit,
    onIpCopied: (String) -> Unit,
    isCurrentSaved: Boolean = false,
    canSaveCurrent: Boolean = false,
    onToggleSaveCurrent: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current

    val isVpnOnline = tunnelStatus == ConnectionStatus.CONNECTED
    val isVpnConnecting = tunnelStatus == ConnectionStatus.CONNECTING || tunnelStatus == ConnectionStatus.RECONNECTING

    val vpnBadgeLabel = if (isVpnOnline) "ONLINE" else "OFFLINE"
    val vpnBadgeColor by animateColorAsState(
        targetValue = when {
            isVpnOnline -> ext.accentConnected
            isVpnConnecting -> ext.accentConnecting
            else -> ext.textMuted
        },
        animationSpec = tween(320),
        label = "vpnOnlineBadgeColor"
    )

    val networkIcon = when {
        !mobileIpInfo.isConnected -> Icons.Rounded.WifiOff
        mobileIpInfo.networkType.equals("Wi-Fi", ignoreCase = true) -> Icons.Rounded.Wifi
        mobileIpInfo.networkType.equals("Cellular", ignoreCase = true) -> Icons.Rounded.SignalCellularAlt
        mobileIpInfo.networkType.equals("Ethernet", ignoreCase = true) -> Icons.Rounded.SettingsEthernet
        else -> Icons.Rounded.Public
    }

    val networkStatusTitle = when {
        !mobileIpInfo.isConnected -> "Network Disconnected"
        mobileIpInfo.networkType.equals("Wi-Fi", ignoreCase = true) -> "Wi-Fi Connected"
        mobileIpInfo.networkType.equals("Cellular", ignoreCase = true) -> "Cellular Connected"
        else -> "${mobileIpInfo.networkType} Connected"
    }

    val networkSubtitle = when {
        !mobileIpInfo.isConnected -> "Connect to Wi-Fi or Cellular data"
        isVpnOnline && publicIpState.viaVpnTunnel -> "Encrypted via Godki 5.0 VPN Exit"
        isVpnOnline -> "VPN active • Verifying exit IP"
        else -> "Direct ISP Connection"
    }

    val infinite = rememberInfiniteTransition(label = "ipCardMotion")
    val refreshSpin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(850, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "refreshSpin"
    )
    val onlinePulse by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "onlineDotPulse"
    )

    val resolvedIp = publicIpState.ipAddress?.takeIf { it.isNotBlank() }
    // Always show the last known IP, even offline / with no bundle;
    // it is labelled stale below until a fresh lookup replaces it.
    val displayIpText = when {
        resolvedIp != null -> resolvedIp
        !mobileIpInfo.isConnected -> "Offline"
        publicIpState.isLoading -> "Resolving…"
        !publicIpState.errorMessage.isNullOrBlank() -> "Unavailable"
        else -> "—"
    }

    VeyraSurfaceCard(
        modifier = modifier,
        borderColor = if (isVpnOnline) ext.accentConnected.copy(alpha = 0.34f) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        (when {
                            !mobileIpInfo.isConnected -> ext.accentError
                            isVpnOnline -> ext.accentConnected
                            else -> ext.accentCobalt
                        }).copy(alpha = 0.14f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = networkIcon,
                    contentDescription = mobileIpInfo.networkType,
                    tint = when {
                        !mobileIpInfo.isConnected -> ext.accentError
                        isVpnOnline -> ext.accentConnected
                        else -> ext.accentCobalt
                    },
                    modifier = Modifier.size(19.dp)
                )
            }

            Spacer(Modifier.width(VeyraSpacing.sm))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = networkStatusTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = networkSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(VeyraSpacing.xs))

            Surface(
                shape = RoundedCornerShape(VeyraRadius.pill),
                color = vpnBadgeColor.copy(alpha = 0.15f),
                border = BorderStroke(1.dp, vpnBadgeColor.copy(alpha = 0.40f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .alpha(if (isVpnOnline) onlinePulse else 1f)
                            .clip(CircleShape)
                            .background(vpnBadgeColor)
                    )
                    Text(
                        text = vpnBadgeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        ),
                        color = vpnBadgeColor
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = ext.dividerHairline)
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (isVpnOnline && publicIpState.viaVpnTunnel) {
                            Icons.Rounded.Shield
                        } else {
                            Icons.Rounded.Public
                        },
                        contentDescription = null,
                        tint = if (isVpnOnline && publicIpState.viaVpnTunnel) ext.accentConnected else ext.textMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = when {
                            publicIpState.isStale && publicIpState.viaVpnTunnel -> "LAST KNOWN VPN EXIT IP"
                            publicIpState.isStale -> "LAST KNOWN IP"
                            isVpnOnline && publicIpState.viaVpnTunnel -> "VPN EXIT IP"
                            else -> "PUBLIC IP ADDRESS"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isVpnOnline && publicIpState.viaVpnTunnel) ext.accentConnected else ext.textMuted
                    )
                }

                Spacer(Modifier.height(4.dp))

                AnimatedContent(
                    targetState = displayIpText,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                    label = "ipAddressSwap"
                ) { ipText ->
                    Text(
                        text = ipText,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.2.sp
                        ),
                        color = if (resolvedIp != null) MaterialTheme.colorScheme.onSurface else ext.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (publicIpState.isStale && resolvedIp != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Last known • tap Refresh",
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else if (!publicIpState.errorMessage.isNullOrBlank() && resolvedIp == null && mobileIpInfo.isConnected) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = publicIpState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.accentError,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (canSaveCurrent) {
                Surface(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleSaveCurrent()
                        },
                    shape = CircleShape,
                    color = if (isCurrentSaved) {
                        ext.accentConnecting.copy(alpha = 0.18f)
                    } else {
                        ext.surfaceElevated
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isCurrentSaved) ext.accentConnecting.copy(alpha = 0.55f) else ext.borderSubtle
                    )
                ) {
                    Icon(
                        imageVector = if (isCurrentSaved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (isCurrentSaved) {
                            "Remove from Saved Fast IPs"
                        } else {
                            "Save to Fast IPs"
                        },
                        tint = if (isCurrentSaved) ext.accentConnecting else ext.textMuted,
                        modifier = Modifier.padding(8.dp).size(18.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
            }

            if (!publicIpState.countryCode.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(VeyraRadius.pill),
                    color = ext.surfaceElevated,
                    border = BorderStroke(1.dp, ext.borderSubtle)
                ) {
                    Text(
                        text = publicIpState.countryCode,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (resolvedIp != null) {
                VeyraCopyMorphButton(
                    idleLabel = "Copy IP",
                    copiedLabel = "Copied",
                    onCopy = {
                        clipboard.setText(AnnotatedString(resolvedIp))
                        onIpCopied("Copied IP $resolvedIp")
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(VeyraRadius.pill),
                    color = ext.surfaceElevated.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, ext.borderSubtle.copy(alpha = 0.5f))
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Copy IP",
                            style = MaterialTheme.typography.labelMedium,
                            color = ext.textMuted.copy(alpha = 0.65f)
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(VeyraRadius.pill))
                    .clickable(enabled = !publicIpState.isLoading) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRefreshIp()
                    },
                shape = RoundedCornerShape(VeyraRadius.pill),
                color = ext.surfaceElevated,
                border = BorderStroke(
                    1.dp,
                    if (publicIpState.isLoading) ext.accentCobalt.copy(alpha = 0.5f) else ext.borderSubtle
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh IP address",
                        tint = if (publicIpState.isLoading) ext.accentCobalt else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .size(16.dp)
                            .rotate(if (publicIpState.isLoading) refreshSpin else 0f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (publicIpState.isLoading) "Refreshing…" else "Refresh",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (publicIpState.isLoading) ext.accentCobalt else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
