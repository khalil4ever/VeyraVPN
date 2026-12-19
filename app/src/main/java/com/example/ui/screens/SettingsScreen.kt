package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.preferences.DnsProvider
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UdpForwardMode
import com.example.ui.VpnUiState
import com.example.ui.components.VeyraSectionLabel
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.theme.LocalVeyraColors
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    uiState: VpnUiState,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDnsProvider: (DnsProvider) -> Unit,
    onSetStrictRoute: (Boolean) -> Unit,
    onSetVerifyHandshake: (Boolean) -> Unit,
    onSetAutoReconnect: (Boolean) -> Unit,
    onSetReconnectOnNetworkChange: (Boolean) -> Unit,
    onSetKeepAlive: (Boolean) -> Unit,
    onSetReconnectMaxAttempts: (Int) -> Unit,
    onSetUdpForwardMode: (UdpForwardMode) -> Unit,
    onSetBlockQuicUdp: (Boolean) -> Unit,
    onSetUdpTimeoutSec: (Int) -> Unit,
    onSetUdpHelperEnabled: (Boolean) -> Unit,
    onSetUdpHelperAddress: (String) -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenAccount: () -> Unit,
    onOpenConnectionDetails: () -> Unit,
    onOpenPrivacySecurity: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val ext = LocalVeyraColors.current
    val prefs = uiState.preferences
    var timeoutSlider by remember(prefs.udpSessionTimeoutSec) {
        mutableFloatStateOf(prefs.udpSessionTimeoutSec.toFloat())
    }
    var helperAddrDraft by remember(prefs.udpHelperAddress) {
        mutableStateOf(prefs.udpHelperAddress)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        // Appearance
        VeyraSectionLabel("Appearance")
        VeyraSurfaceCard {
            Text(
                text = "Theme",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = prefs.themeMode == mode,
                        onClick = { onSetThemeMode(mode) },
                        label = { Text(mode.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ext.accentCobalt.copy(alpha = 0.18f),
                            selectedLabelColor = ext.accentCobalt
                        )
                    )
                }
            }
        }

        // DNS & Routing
        VeyraSectionLabel("DNS & Tunnel Routing")
        VeyraSurfaceCard {
            Text(
                text = "DNS Resolver",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DnsProvider.entries.forEach { provider ->
                    FilterChip(
                        selected = prefs.dnsProvider == provider,
                        onClick = { onSetDnsProvider(provider) },
                        label = { Text(provider.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ext.accentCobalt.copy(alpha = 0.18f),
                            selectedLabelColor = ext.accentCobalt
                        )
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingSwitchRow(
                title = "Strict Full-Device Routing",
                subtitle = "Route 0.0.0.0/0 exclusively through the encrypted TUN interface",
                checked = prefs.strictAllTrafficRoute,
                onCheckedChange = onSetStrictRoute
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingSwitchRow(
                title = "Verify Handshake on Connect",
                subtitle = "Validate live upstream tunnel reachability before reporting connected",
                checked = prefs.verifyHandshakeOnConnect,
                onCheckedChange = onSetVerifyHandshake
            )
        }

        // Resilience & Auto-Reconnect
        VeyraSectionLabel("Resilience & Keep-Alive")
        VeyraSurfaceCard {
            SettingSwitchRow(
                title = "Auto-Reconnect",
                subtitle = "Automatically recover dropped tunnel sessions with exponential backoff",
                checked = prefs.autoReconnectEnabled,
                onCheckedChange = onSetAutoReconnect
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingSwitchRow(
                title = "Reconnect on Network Change",
                subtitle = "Rebuild tunnel cleanly when switching between Wi-Fi and Mobile Data",
                checked = prefs.reconnectOnNetworkChange,
                onCheckedChange = onSetReconnectOnNetworkChange
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingSwitchRow(
                title = "Keep-Alive Health Probes",
                subtitle = "Periodically verify active V2Ray / SSH tunnel responsiveness",
                checked = prefs.keepAliveEnabled,
                onCheckedChange = onSetKeepAlive
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Max Reconnect Attempts",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3 to "3", 5 to "5", 10 to "10", 0 to "∞").forEach { (value, label) ->
                    FilterChip(
                        selected = prefs.reconnectMaxAttempts == value,
                        onClick = { onSetReconnectMaxAttempts(value) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ext.accentCobalt.copy(alpha = 0.18f),
                            selectedLabelColor = ext.accentCobalt
                        )
                    )
                }
            }
        }

        // UDP & Transport
        VeyraSectionLabel("UDP & Transport")
        VeyraSurfaceCard {
            Text(
                text = "UDP Forwarding Mode",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UdpForwardMode.entries.forEach { mode ->
                    FilterChip(
                        selected = prefs.udpForwardMode == mode,
                        onClick = { onSetUdpForwardMode(mode) },
                        label = { Text(mode.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ext.accentCobalt.copy(alpha = 0.18f),
                            selectedLabelColor = ext.accentCobalt
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingSwitchRow(
                title = "Block QUIC (UDP 443)",
                subtitle = "Force HTTP/3 apps over TCP for more reliable WebSocket tunneling",
                checked = prefs.blockQuicUdp,
                onCheckedChange = onSetBlockQuicUdp
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "UDP Session Timeout",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${timeoutSlider.roundToInt()}s",
                    style = MaterialTheme.typography.labelMedium,
                    color = ext.accentCobalt
                )
            }
            Slider(
                value = timeoutSlider,
                onValueChange = { timeoutSlider = it },
                onValueChangeFinished = { onSetUdpTimeoutSec(timeoutSlider.roundToInt()) },
                valueRange = 10f..120f
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingSwitchRow(
                title = "External UDP Helper",
                subtitle = "Optional custom UDP forwarder endpoint",
                checked = prefs.udpHelperEnabled,
                onCheckedChange = onSetUdpHelperEnabled
            )
            if (prefs.udpHelperEnabled) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = helperAddrDraft,
                    onValueChange = {
                        helperAddrDraft = it
                        onSetUdpHelperAddress(it)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("host:port") },
                    shape = RoundedCornerShape(12.dp)
                )
            }
        }

        // Application & Legal Navigation
        VeyraSectionLabel("Application & Security")
        VeyraSurfaceCard {
            SettingsNavRow(
                icon = Icons.Rounded.SystemUpdate,
                title = "Application Updates",
                subtitle = if (uiState.appUpdate.availableUpdate != null) {
                    "Update v${uiState.appUpdate.availableUpdate.versionName} available"
                } else {
                    "v${BuildConfig.VERSION_NAME} (Build #${BuildConfig.VERSION_CODE}) • GitHub Releases"
                },
                onClick = onOpenUpdates
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingsNavRow(
                icon = Icons.Rounded.VerifiedUser,
                title = "Account & License",
                subtitle = uiState.license.session?.keyHint ?: "Manage one-device license",
                onClick = onOpenAccount
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingsNavRow(
                icon = Icons.Rounded.MonitorHeart,
                title = "Connection Details & Logs",
                subtitle = "Live tunnel metrics and UTC diagnostics",
                onClick = onOpenConnectionDetails
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingsNavRow(
                icon = Icons.Rounded.Security,
                title = "Privacy & Security",
                subtitle = "Keystore vault, HTTPS enforcement & verification",
                onClick = onOpenPrivacySecurity
            )
            HorizontalDivider(color = ext.borderSubtle.copy(alpha = 0.55f))
            SettingsNavRow(
                icon = Icons.Rounded.Info,
                title = "About Veyra VPN",
                subtitle = "Version, engine attribution & open-source licenses",
                onClick = onOpenAbout
            )
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val ext = LocalVeyraColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ext.accentCobalt,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = ext.textMuted
        )
    }
}
