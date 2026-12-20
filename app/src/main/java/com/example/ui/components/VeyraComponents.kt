package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraRadius
import com.example.ui.theme.VeyraSpacing
import java.util.Locale

@Composable
fun VeyraSurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderColor: Color? = null,
    containerColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalVeyraColors.current
    val shape = RoundedCornerShape(VeyraRadius.lg)
    val bg = containerColor ?: ext.surfaceGlass

    // Figma-grade subtle top specular rim highlight on elevated cards
    val borderStroke = if (borderColor != null) {
        BorderStroke(1.dp, borderColor)
    } else {
        BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    if (ext.isDark) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.85f),
                    ext.borderSubtle
                )
            )
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = bg,
        border = borderStroke,
        tonalElevation = if (ext.isDark) 0.dp else 1.dp,
        shadowElevation = if (ext.isDark) 0.dp else 2.dp
    ) {
        Column(
            modifier = Modifier.padding(VeyraSpacing.md),
            content = content
        )
    }
}

@Composable
fun VeyraSectionLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text.uppercase(Locale.US),
        style = MaterialTheme.typography.labelSmall,
        color = LocalVeyraColors.current.textMuted,
        modifier = modifier.padding(horizontal = VeyraSpacing.xxs, vertical = VeyraSpacing.xxs)
    )
}

@Composable
fun VeyraSubScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    val ext = LocalVeyraColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VeyraSpacing.sm, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = CircleShape,
            color = ext.surfaceElevated,
            border = BorderStroke(1.dp, ext.borderSubtle),
            modifier = Modifier.size(40.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun VeyraProtocolPill(
    label: String,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(VeyraRadius.xs),
        color = ext.surfaceElevated,
        border = BorderStroke(1.dp, ext.borderSubtle)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            maxLines = 1
        )
    }
}

@Composable
fun VeyraLatencyBadge(
    latencyMs: Int?,
    reachable: Boolean?,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    val (dotColor, text) = when {
        reachable == false -> ext.accentError to "Offline"
        latencyMs == null -> ext.textMuted to "—"
        latencyMs < 140 -> ext.accentConnected to "${latencyMs} ms"
        latencyMs < 300 -> ext.accentConnecting to "${latencyMs} ms"
        else -> ext.accentError to "${latencyMs} ms"
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(VeyraRadius.xs))
            .background(dotColor.copy(alpha = 0.13f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium
            ),
            color = dotColor
        )
    }
}

fun formatTrafficBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatDurationHms(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hrs = safe / 3600L
    val mins = (safe % 3600L) / 60L
    val secs = safe % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
}

fun shortProtocolName(protocol: String, protocolLabel: String): String {
    val p = protocol.lowercase(Locale.ROOT)
    return when {
        p.contains("vless") -> "VLESS"
        p.contains("vmess") -> "VMess"
        p.contains("ssh") -> "SSH-WS"
        p.contains("trojan") -> "Trojan"
        protocolLabel.isNotBlank() -> protocolLabel.take(12)
        else -> protocol.uppercase(Locale.ROOT).ifBlank { "VPN" }
    }
}
