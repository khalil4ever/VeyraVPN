package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.api.VpnServerDto
import com.example.data.repository.ProbeResult
import com.example.ui.VpnUiState
import com.example.ui.components.VeyraSearchPill
import com.example.ui.components.VeyraSectionLabel
import com.example.ui.components.VeyraSegmentedControl
import com.example.ui.components.VeyraSignalBars
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.components.shortProtocolName
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraRadius
import com.example.ui.theme.VeyraSpacing

@Composable
fun ServersScreen(
    uiState: VpnUiState,
    onSelectServer: (VpnServerDto) -> Unit,
    onPingServer: (VpnServerDto) -> Unit,
    onBenchmarkAll: () -> Unit,
    onRefreshFeed: () -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (String) -> Unit
) {
    val ext = LocalVeyraColors.current
    val servers = uiState.filteredServers

    // Group servers by region for clean Reference-Image-style grouped containers
    val groupedServers = remember(servers) {
        servers.groupBy { srv ->
            srv.regionName.ifBlank { srv.regionCode.ifBlank { "Global Nodes" } }
        }.entries.toList()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Subtle atmospheric top glow matching Reference Images 1-2
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            ext.accentConnected.copy(alpha = if (ext.isDark) 0.11f else 0.08f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = VeyraSpacing.lg)
        ) {
            Spacer(Modifier.height(14.dp))

            // Clean Header + Benchmark / Sync Circular Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Server List",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val meta = uiState.feedMetadata
                    Text(
                        text = buildString {
                            append("${uiState.servers.size} live nodes")
                            if (meta != null) append(" • Config #${meta.versionCode}")
                            if (uiState.feedFromCache) append(" (Cached)")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = ext.surfaceElevated.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, ext.borderSubtle),
                    modifier = Modifier.size(38.dp)
                ) {
                    IconButton(
                        onClick = onBenchmarkAll,
                        enabled = !uiState.isBenchmarking && uiState.servers.isNotEmpty()
                    ) {
                        if (uiState.isBenchmarking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = ext.accentCobalt
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = "Benchmark all servers",
                                tint = ext.accentCobalt,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                Surface(
                    shape = CircleShape,
                    color = ext.surfaceElevated.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, ext.borderSubtle),
                    modifier = Modifier.size(38.dp)
                ) {
                    IconButton(
                        onClick = onRefreshFeed,
                        enabled = !uiState.isCheckingConfigUpdate
                    ) {
                        if (uiState.isCheckingConfigUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CloudSync,
                                contentDescription = "Sync servers",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Full-pill Search Bar (matching Reference Images 1-2)
            VeyraSearchPill(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                placeholder = "Search country, server, protocol…"
            )

            // Custom Sliding Gradient Segmented Pill Control for Categories
            if (uiState.categories.size > 1) {
                Spacer(Modifier.height(12.dp))
                VeyraSegmentedControl(
                    options = uiState.categories.take(3),
                    selectedOption = uiState.selectedCategory,
                    labelFor = { it },
                    onSelect = onSelectCategory
                )
            }

            Spacer(Modifier.height(14.dp))

            if (uiState.isFeedLoading && uiState.servers.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = ext.accentCobalt)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Decrypting server configurations…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (groupedServers.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    VeyraSurfaceCard {
                        Text(
                            text = uiState.feedError ?: "No servers match your search.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    groupedServers.forEach { (regionTitle, regionNodes) ->
                        item(key = "group_$regionTitle") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                VeyraSectionLabel(text = regionTitle)
                                VeyraSurfaceCard(contentPadding = 0.dp) {
                                    regionNodes.forEachIndexed { idx, server ->
                                        val isSelected = server.id == uiState.selectedServer?.id
                                        val probe = uiState.latencyMap[server.id]
                                        GroupedServerRow(
                                            server = server,
                                            isSelected = isSelected,
                                            probe = probe,
                                            onSelect = { onSelectServer(server) },
                                            onPing = { onPingServer(server) }
                                        )
                                        if (idx < regionNodes.lastIndex) {
                                            HorizontalDivider(
                                                color = ext.dividerHairline,
                                                modifier = Modifier.padding(horizontal = 16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupedServerRow(
    server: VpnServerDto,
    isSelected: Boolean,
    probe: ProbeResult?,
    onSelect: () -> Unit,
    onPing: () -> Unit
) {
    val ext = LocalVeyraColors.current
    val rowBg by animateColorAsState(
        targetValue = if (isSelected) ext.accentCobalt.copy(alpha = 0.09f) else Color.Transparent,
        label = "serverRowBg"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Circular flag / emblem avatar matching Reference Images 1-2
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(ext.surfaceElevated)
                .border(
                    width = if (isSelected) 1.4.dp else 1.dp,
                    color = if (isSelected) ext.accentCobalt else ext.borderSubtle,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (server.regionFlag.isNotBlank()) {
                Text(text = server.regionFlag, fontSize = 19.sp)
            } else {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = ext.accentCobalt,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = server.profileName.ifBlank { server.regionName },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${server.regionName.ifBlank { server.regionCode }} • ${shortProtocolName(server.protocol, server.protocolLabel)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        if (server.isTlsEnabled) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "TLS protected",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(10.dp))
        }

        // Tapping signal bars triggers single-server latency probe
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(VeyraRadius.xs))
                .clickable(onClick = onPing)
                .padding(horizontal = 4.dp, vertical = 4.dp)
        ) {
            VeyraSignalBars(
                latencyMs = probe?.latencyMs,
                reachable = probe?.reachable
            )
        }

        Spacer(Modifier.width(10.dp))

        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = if (isSelected) "Selected" else "Select server",
            tint = if (isSelected) ext.accentCobalt else ext.borderHighlight.copy(alpha = 0.7f),
            modifier = Modifier.size(20.dp)
        )
    }
}
