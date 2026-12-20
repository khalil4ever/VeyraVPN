package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraMotion
import com.example.ui.theme.VeyraRadius
import com.example.ui.theme.VeyraSpacing
import java.util.Locale

/**
 * Custom elevated obsidian/porcelain container with top-edge specular hairline highlight
 * matching the grouped card architecture in the visual references.
 */
@Composable
fun VeyraSurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderColor: Color? = null,
    containerColor: Color? = null,
    contentPadding: Dp = VeyraSpacing.md,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalVeyraColors.current
    val shape = RoundedCornerShape(VeyraRadius.lg)
    val bg = containerColor ?: ext.surfaceGlass

    val borderStroke = if (borderColor != null) {
        BorderStroke(1.dp, borderColor)
    } else {
        BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    if (ext.isDark) ext.borderHighlight.copy(alpha = 0.85f) else Color.White,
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
        tonalElevation = 0.dp,
        shadowElevation = if (ext.isDark) 0.dp else 3.dp
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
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
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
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
            color = ext.surfaceElevated.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, ext.borderSubtle),
            modifier = Modifier.size(38.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(19.dp)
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

/**
 * Custom full-pill gradient CTA button with tactile spring scale (replaces default Material Button).
 */
@Composable
fun VeyraGradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    startColor: Color? = null,
    endColor: Color? = null
) {
    val ext = LocalVeyraColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !loading) 0.97f else 1f,
        animationSpec = VeyraMotion.snappySpring(),
        label = "gradBtnScale"
    )

    val c1 = startColor ?: ext.gradientAccentStart
    val c2 = endColor ?: ext.gradientAccentEnd
    val shape = RoundedCornerShape(VeyraRadius.pill)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .scale(scale)
            .clip(shape)
            .background(
                brush = Brush.horizontalGradient(
                    colors = if (enabled) listOf(c1, c2) else listOf(ext.surfaceElevated, ext.surfaceElevated)
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (enabled) 0.28f else 0.05f),
                        Color.Transparent
                    )
                ),
                shape = shape
            )
            .clickable(
                enabled = enabled && !loading,
                interactionSource = interaction,
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) Color.White else ext.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) Color.White else ext.textMuted
            )
        }
    }
}

/**
 * Custom pill segmented control with spring-gliding periwinkle-violet gradient thumb
 * matching the "All / Stream & Game" switcher in Reference Images 1-2.
 */
@Composable
fun <T> VeyraSegmentedControl(
    options: List<T>,
    selectedOption: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty()) return
    val ext = LocalVeyraColors.current
    val haptic = LocalHapticFeedback.current
    val selectedIndex = options.indexOf(selectedOption).coerceAtLeast(0)
    val shape = RoundedCornerShape(VeyraRadius.pill)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp),
        shape = shape,
        color = ext.surfaceElevated,
        border = BorderStroke(1.dp, ext.borderSubtle)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
        ) {
            val slotWidth = maxWidth / options.size
            val thumbOffset by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = VeyraMotion.tactileSpring(),
                label = "segThumbOffset"
            )

            // Gradient sliding pill thumb
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(ext.gradientAccentStart, ext.gradientAccentEnd)
                        )
                    )
                    .border(
                        width = 0.8.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.25f), Color.Transparent)
                        ),
                        shape = shape
                    )
            )

            Row(modifier = Modifier.fillMaxSize()) {
                options.forEachIndexed { idx, item ->
                    val isSelected = idx == selectedIndex
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(200),
                        label = "segTextColor"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(shape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (!isSelected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(item)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = labelFor(item),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Custom full-pill transparent search input matching the Search bar in Reference Images 1-2.
 */
@Composable
fun VeyraSearchPill(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = RoundedCornerShape(VeyraRadius.pill),
        color = ext.surfaceGlass,
        border = BorderStroke(1.dp, ext.borderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = ext.textMuted,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ext.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(ext.accentCobalt),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (value.isNotEmpty()) {
                IconButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = ext.textMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Custom animated toggle switch with periwinkle-violet gradient track (replaces default Material Switch).
 */
@Composable
fun VeyraToggleSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    val haptic = LocalHapticFeedback.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = VeyraMotion.snappySpring(),
        label = "toggleThumbOffset"
    )
    val trackShape = RoundedCornerShape(VeyraRadius.pill)

    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .clip(trackShape)
            .background(
                brush = if (checked) {
                    Brush.horizontalGradient(listOf(ext.gradientAccentStart, ext.gradientAccentEnd))
                } else {
                    Brush.horizontalGradient(listOf(ext.surfaceElevated, ext.surfaceElevated))
                }
            )
            .border(
                width = 1.dp,
                color = if (checked) Color.White.copy(alpha = 0.20f) else ext.borderSubtle,
                shape = trackShape
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .clip(CircleShape)
                .background(if (checked) Color.White else ext.textMuted)
        )
    }
}

/**
 * Custom 3-bar ascending signal strength glyph + crisp latency readout
 * matching Reference Images 1-2 (`40ms |||`, `96ms ||`, `115ms |`).
 */
@Composable
fun VeyraSignalBars(
    latencyMs: Int?,
    reachable: Boolean?,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    val (activeBars, barColor, labelText) = when {
        reachable == false -> Triple(0, ext.accentError, "Off")
        latencyMs == null -> Triple(0, ext.textMuted, "—")
        latencyMs < 140 -> Triple(3, ext.accentConnected, "${latencyMs}ms")
        latencyMs < 300 -> Triple(2, ext.accentConnecting, "${latencyMs}ms")
        else -> Triple(1, ext.accentError, "${latencyMs}ms")
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium
            ),
            color = if (latencyMs != null) MaterialTheme.colorScheme.onSurfaceVariant else ext.textMuted
        )
        Canvas(modifier = Modifier.size(width = 14.dp, height = 12.dp)) {
            val barWidth = 2.6.dp.toPx()
            val gap = (size.width - barWidth * 3f) / 2f
            val heights = listOf(size.height * 0.40f, size.height * 0.70f, size.height)
            heights.forEachIndexed { idx, h ->
                val filled = idx < activeBars
                drawRoundRect(
                    color = if (filled) barColor else ext.borderHighlight.copy(alpha = 0.65f),
                    topLeft = Offset(idx * (barWidth + gap), size.height - h),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                )
            }
        }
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
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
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
    VeyraSignalBars(latencyMs = latencyMs, reachable = reachable, modifier = modifier)
}

/**
 * Custom architectural hero stage backdrop matching Reference Images 1-3:
 * subtle micro-grid, dotted stylized world-map dot matrix, radial status glow,
 * and sculpted concave valley wave dipping seamlessly into the lower canvas.
 */
@Composable
fun VeyraHeroStageBackdrop(
    glowColor: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // 1. Subtle architectural micro-grid in upper hero
        val gridStep = 26.dp.toPx()
        val gridColor = if (ext.isDark) Color.White.copy(alpha = 0.032f) else Color.Black.copy(alpha = 0.032f)
        var gx = 0f
        while (gx < w) {
            drawLine(gridColor, Offset(gx, 0f), Offset(gx, h * 0.90f), strokeWidth = 0.8.dp.toPx())
            gx += gridStep
        }
        var gy = 0f
        while (gy < h * 0.90f) {
            drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 0.8.dp.toPx())
            gy += gridStep
        }

        // 2. Ambient top status glow
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(glowColor.copy(alpha = if (ext.isDark) 0.16f else 0.14f), Color.Transparent),
                center = Offset(w * 0.5f, h * 0.06f),
                radius = w * 0.72f
            )
        )

        // 3. Soft radial horizon glow cradling the power squircle
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    glowColor.copy(alpha = if (ext.isDark) 0.36f else 0.24f),
                    glowColor.copy(alpha = if (ext.isDark) 0.14f else 0.09f),
                    Color.Transparent
                ),
                center = Offset(w * 0.5f, h * 0.82f),
                radius = w * 0.68f
            )
        )

        // 4. Stylized dotted world-map dot matrix (centered behind hero button)
        val dotColor = if (ext.isDark) Color.White.copy(alpha = 0.15f) else glowColor.copy(alpha = 0.22f)
        val dotRadius = 1.25.dp.toPx()
        val mapTop = h * 0.44f
        val mapHeight = h * 0.36f
        val cols = 42
        val rows = 15
        for (r in 0 until rows) {
            val ny = r.toFloat() / (rows - 1)
            for (c in 0 until cols) {
                val nx = c.toFloat() / (cols - 1)
                if (isWorldMapContinentDot(nx, ny)) {
                    val x = w * (0.06f + nx * 0.88f)
                    val y = mapTop + ny * mapHeight
                    val distFromCenter = kotlin.math.hypot((nx - 0.5f) * 1.4f, (ny - 0.5f) * 1.6f)
                    val fade = (1f - distFromCenter * 0.78f).coerceIn(0.18f, 1f)
                    drawCircle(
                        color = dotColor.copy(alpha = dotColor.alpha * fade),
                        radius = dotRadius,
                        center = Offset(x, y)
                    )
                }
            }
        }

        // 5. Sculpted concave valley cutout at the bottom of the hero stage (signature curve in Images 1-3)
        val valleyBaseY = h * 0.86f
        val valleyDipY = h * 0.99f
        val valleyPath = Path().apply {
            moveTo(0f, valleyBaseY)
            cubicTo(
                w * 0.22f, valleyBaseY,
                w * 0.32f, valleyBaseY + (valleyDipY - valleyBaseY) * 0.95f,
                w * 0.50f, valleyDipY
            )
            cubicTo(
                w * 0.68f, valleyBaseY + (valleyDipY - valleyBaseY) * 0.95f,
                w * 0.78f, valleyBaseY,
                w, valleyBaseY
            )
            lineTo(w, h + 4f)
            lineTo(0f, h + 4f)
            close()
        }

        // Subtle luminous rim right along the concave valley crest
        val rimPath = Path().apply {
            moveTo(0f, valleyBaseY)
            cubicTo(
                w * 0.22f, valleyBaseY,
                w * 0.32f, valleyBaseY + (valleyDipY - valleyBaseY) * 0.95f,
                w * 0.50f, valleyDipY
            )
            cubicTo(
                w * 0.68f, valleyBaseY + (valleyDipY - valleyBaseY) * 0.95f,
                w * 0.78f, valleyBaseY,
                w, valleyBaseY
            )
        }
        drawPath(path = valleyPath, color = backgroundColor)
        drawPath(
            path = rimPath,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    glowColor.copy(alpha = 0.42f),
                    glowColor.copy(alpha = 0.65f),
                    glowColor.copy(alpha = 0.42f),
                    Color.Transparent
                )
            ),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2.dp.toPx())
        )
    }
}

/** Lightweight procedural continent mask for the stylized dotted world map matrix. */
private fun isWorldMapContinentDot(nx: Float, ny: Float): Boolean {
    val inNorthAmerica = nx in 0.08f..0.30f && ny in 0.14f..0.46f && (nx + ny * 0.4f) < 0.46f
    val inSouthAmerica = nx in 0.22f..0.34f && ny in 0.52f..0.88f && (nx - ny * 0.12f) > 0.13f
    val inEurope = nx in 0.43f..0.58f && ny in 0.14f..0.38f
    val inAfrica = nx in 0.44f..0.60f && ny in 0.40f..0.80f && !(nx > 0.55f && ny > 0.65f)
    val inAsia = nx in 0.57f..0.88f && ny in 0.12f..0.56f && !(nx > 0.80f && ny < 0.20f)
    val inAustralia = nx in 0.76f..0.90f && ny in 0.66f..0.86f
    return inNorthAmerica || inSouthAmerica || inEurope || inAfrica || inAsia || inAustralia
}

fun formatTrafficBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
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
