package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.api.VpnServerDto
import com.example.data.repository.ProbeResult
import com.example.ui.VpnUiState
import com.example.ui.components.VeyraLatencyBadge
import com.example.ui.components.VeyraProtocolPill
import com.example.ui.components.VeyraSurfaceCard
import com.example.ui.components.shortProtocolName
import com.example.ui.theme.LocalVeyraColors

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(14.dp))

        // Header + Sync / Benchmark Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Servers",
                    style = MaterialTheme.typography.headlineMedium,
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

            IconButton(
                onClick = onBenchmarkAll,
                enabled = !uiState.isBenchmarking && uiState.servers.isNotEmpty()
            ) {
                if (uiState.isBenchmarking) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = "Benchmark all servers",
                        tint = ext.accentCobalt
                    )
                }
            }

            IconButton(
                onClick = onRefreshFeed,
                enabled = !uiState.isCheckingConfigUpdate
            ) {
                if (uiState.isCheckingConfigUpdate) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CloudSync,
                        contentDescription = "Sync servers",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Search Field
        OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = {
                Text(
                    text = "Search country, server, or protocol…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ext.textMuted
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = ext.textMuted
                )
            },
            trailingIcon = {
                if (uiState.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = ext.textMuted
                        )
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ext.accentCobalt,
                unfocusedBorderColor = ext.borderSubtle,
                focusedContainerColor = ext.surfaceGlass,
                unfocusedContainerColor = ext.surfaceGlass
            )
        )

        if (uiState.categories.size > 1) {
            Spacer(Modifier.height(10.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(uiState.categories) { category ->
                    val selected = category == uiState.selectedCategory
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectCategory(category) },
                        label = { Text(category, style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ext.accentCobalt.copy(alpha = 0.18f),
                            selectedLabelColor = ext.accentCobalt
                        )
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (uiState.isFeedLoading && uiState.servers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = ext.accentCobalt)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Decrypting server list…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (servers.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                VeyraSurfaceCard {
                    Text(
                        text = uiState.feedError ?: "No servers match your filter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(servers, key = { it.id }) { server ->
                    val isSelected = server.id == uiState.selectedServer?.id
                    val probe = uiState.latencyMap[server.id]
                    ServerItemCard(
                        server = server,
                        isSelected = isSelected,
                        probe = probe,
                        onSelect = { onSelectServer(server) },
                        onPing = { onPingServer(server) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerItemCard(
    server: VpnServerDto,
    isSelected: Boolean,
    probe: ProbeResult?,
    onSelect: () -> Unit,
    onPing: () -> Unit
) {
    val ext = LocalVeyraColors.current
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) ext.accentCobalt else ext.borderSubtle,
        label = "serverBorder"
    )
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) ext.accentCobalt.copy(alpha = 0.08f) else ext.surfaceGlass,
        label = "serverBg"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(18.dp),
        color = bgColor,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ext.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (server.regionFlag.isNotBlank()) {
                    Text(text = server.regionFlag, style = MaterialTheme.typography.titleLarge)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = server.profileName.ifBlank { server.regionName },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Selected",
                            tint = ext.accentCobalt,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = server.regionName.ifBlank { server.regionCode },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    VeyraProtocolPill(
                        label = shortProtocolName(server.protocol, server.protocolLabel)
                    )
                    if (server.isTlsEnabled) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "TLS enabled",
                            tint = ext.accentConnected,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            Column(horizontalAlignment = Alignment.End) {
                VeyraLatencyBadge(
                    latencyMs = probe?.latencyMs,
                    reachable = probe?.reachable
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onPing)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NetworkPing,
                            contentDescription = "Measure latency",
                            tint = ext.textMuted,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Ping",
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.textMuted
                        )
                    }
                }
            }
        }
    }
}
