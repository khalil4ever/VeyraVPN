package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.preferences.DnsProvider
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UdpForwardMode
import com.example.ui.VpnUiState
import com.example.ui.components.VeyraSectionLabel
import com.example.ui.components.VeyraSegmentedControl
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.components.VeyraToggleSwitch
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraRadius
import com.example.ui.theme.VeyraSpacing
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
    onSetSmartIpDiscovery: (Boolean) -> Unit = {},
    onSetSmartRememberSuccessful: (Boolean) -> Unit = {},
    onSetSmartAutoReconnect: (Boolean) -> Unit = {},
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ext.gradientAccentStart.copy(alpha = if (ext.isDark) 0.12f else 0.08f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VeyraSpacing.lg, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )

            // Appearance
            VeyraSectionLabel("Appearance")
            VeyraSurfaceCard {
                Text(
                    text = "Interface Theme",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))
                VeyraSegmentedControl(
                    options = ThemeMode.entries.toList(),
                    selectedOption = prefs.themeMode,
                    labelFor = { it.label },
                    onSelect = onSetThemeMode
                )
            }

            // Smart Connect: endpoint discovery, history and reconnection.
            // Only existing authorized servers are tested/selected; the
            // carrier-assigned mobile IP itself cannot be forced.
            VeyraSectionLabel("Smart Connect")
            VeyraSurfaceCard {
                SettingSwitchRow(
                    title = "Smart IP Discovery",
                    subtitle = "Test and rank your existing servers, then auto-select a reachable endpoint",
                    checked = prefs.smartIpDiscoveryEnabled,
                    onCheckedChange = onSetSmartIpDiscovery
                )
                HorizontalDivider(color = ext.dividerHairline)
                SettingSwitchRow(
                    title = "Remember Successful Connections",
                    subtitle = "Prioritize endpoints that connected successfully on this network type",
                    checked = prefs.smartRememberSuccessfulEnabled,
                    onCheckedChange = onSetSmartRememberSuccessful
                )
                HorizontalDivider(color = ext.dividerHairline)
                SettingSwitchRow(
                    title = "Automatic Reconnection",
                    subtitle = "Retry other endpoints on failure and reconnect when the network returns",
                    checked = prefs.smartAutoReconnectEnabled,
                    onCheckedChange = onSetSmartAutoReconnect
                )
                HorizontalDivider(color = ext.dividerHairline)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Status: ${uiState.smartStatus.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // DNS & Routing
            VeyraSectionLabel("DNS & Tunnel Routing")
            VeyraSurfaceCard {
                Text(
                    text = "DNS Resolver",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))
                VeyraSegmentedControl(
                    options = DnsProvider.entries.toList(),
                    selectedOption = prefs.dnsProvider,
                    labelFor = { it.label.replace(" DNS", "") },
                    onSelect = onSetDnsProvider
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = ext.dividerHairline)
                SettingSwitchRow(
                    title = "Strict Full-Device Routing",
                    subtitle = "Route 0.0.0.0/0 exclusively through the encrypted TUN interface",
                    checked = prefs.strictAllTrafficRoute,
                    onCheckedChange = onSetStrictRoute
                )
                HorizontalDivider(color = ext.dividerHairline)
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
                HorizontalDivider(color = ext.dividerHairline)
                SettingSwitchRow(
                    title = "Reconnect on Network Change",
                    subtitle = "Rebuild tunnel cleanly when switching between Wi-Fi and Mobile Data",
                    checked = prefs.reconnectOnNetworkChange,
                    onCheckedChange = onSetReconnectOnNetworkChange
                )
                HorizontalDivider(color = ext.dividerHairline)
                SettingSwitchRow(
                    title = "Keep-Alive Health Probes",
                    subtitle = "Periodically verify active V2Ray / SSH tunnel responsiveness",
                    checked = prefs.keepAliveEnabled,
                    onCheckedChange = onSetKeepAlive
                )
                HorizontalDivider(color = ext.dividerHairline)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Max Reconnect Attempts",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                val attemptOptions = listOf(3, 5, 10, 0)
                VeyraSegmentedControl(
                    options = attemptOptions,
                    selectedOption = if (prefs.reconnectMaxAttempts in attemptOptions) prefs.reconnectMaxAttempts else 5,
                    labelFor = { if (it == 0) "∞" else it.toString() },
                    onSelect = onSetReconnectMaxAttempts
                )
            }

            // UDP & Transport
            VeyraSectionLabel("UDP & Transport")
            VeyraSurfaceCard {
                Text(
                    text = "UDP Forwarding Mode",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))
                VeyraSegmentedControl(
                    options = UdpForwardMode.entries.toList(),
                    selectedOption = prefs.udpForwardMode,
                    labelFor = { it.label },
                    onSelect = onSetUdpForwardMode
                )
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = ext.dividerHairline)
                SettingSwitchRow(
                    title = "Block QUIC (UDP 443)",
                    subtitle = "Force HTTP/3 apps over TCP for more reliable WebSocket tunneling",
                    checked = prefs.blockQuicUdp,
                    onCheckedChange = onSetBlockQuicUdp
                )
                HorizontalDivider(color = ext.dividerHairline)
                Spacer(Modifier.height(12.dp))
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
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = ext.accentCobalt
                    )
                }
                Slider(
                    value = timeoutSlider,
                    onValueChange = { timeoutSlider = it },
                    onValueChangeFinished = { onSetUdpTimeoutSec(timeoutSlider.roundToInt()) },
                    valueRange = 10f..120f,
                    colors = SliderDefaults.colors(
                        thumbColor = ext.accentCobalt,
                        activeTrackColor = ext.accentCobalt,
                        inactiveTrackColor = ext.surfaceElevated
                    )
                )
                HorizontalDivider(color = ext.dividerHairline)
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
                        shape = RoundedCornerShape(VeyraRadius.md),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ext.accentCobalt,
                            unfocusedBorderColor = ext.borderSubtle
                        )
                    )
                }
            }

            // Application & Security Navigation
            VeyraSectionLabel("Application & Security")
            VeyraSurfaceCard(contentPadding = 0.dp) {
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
                HorizontalDivider(color = ext.dividerHairline, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Rounded.VerifiedUser,
                    title = "Account & License",
                    subtitle = uiState.license.session?.keyHint ?: "Manage one-device license",
                    onClick = onOpenAccount
                )
                HorizontalDivider(color = ext.dividerHairline, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Rounded.MonitorHeart,
                    title = "Connection Details & Logs",
                    subtitle = "Live tunnel metrics and UTC diagnostics",
                    onClick = onOpenConnectionDetails
                )
                HorizontalDivider(color = ext.dividerHairline, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Rounded.Security,
                    title = "Privacy & Security",
                    subtitle = "Keystore vault, HTTPS enforcement & verification",
                    onClick = onOpenPrivacySecurity
                )
                HorizontalDivider(color = ext.dividerHairline, modifier = Modifier.padding(horizontal = 16.dp))
                SettingsNavRow(
                    icon = Icons.Rounded.Info,
                    title = "About Godki 5.0 VPN",
                    subtitle = "Version, engine attribution & open-source licenses",
                    onClick = onOpenAbout
                )
            }

            Spacer(Modifier.height(20.dp))
        }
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
            .padding(vertical = 11.dp),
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
        VeyraToggleSwitch(checked = checked, onCheckedChange = onCheckedChange)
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
            .padding(horizontal = 16.dp, vertical = 14.dp),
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
                imageVector = icon,
                contentDescription = null,
                tint = ext.accentCobalt,
                modifier = Modifier.size(18.dp)
            )
        }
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
