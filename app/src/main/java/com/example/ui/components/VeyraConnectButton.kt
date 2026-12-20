package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalVeyraColors
import com.example.vpn.ConnectionStatus
import kotlin.math.PI
import kotlin.math.cos

/**
 * Sculpted 3-layer squircle VPN power control inspired by Reference Images 1-3:
 * - Subtle phase-staggered breathing squircle halos when connected
 * - Translucent dark obsidian outer housing with rotating connecting sweep
 * - Luminous periwinkle-violet gradient inner squircle with crisp custom vector power icon
 *
 * Driven strictly by real ConnectionStatus + transient disconnecting state.
 */
@Composable
fun VeyraConnectButton(
    status: ConnectionStatus,
    isDisconnecting: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    var tapRippleTrigger by remember { mutableIntStateOf(0) }
    var errorShakeTrigger by remember { mutableIntStateOf(0) }

    val tapRipple = remember { Animatable(0f) }
    LaunchedEffect(tapRippleTrigger) {
        if (tapRippleTrigger > 0) {
            tapRipple.snapTo(0f)
            tapRipple.animateTo(1f, animationSpec = tween(520, easing = FastOutSlowInEasing))
        }
    }

    LaunchedEffect(status) {
        if (status == ConnectionStatus.ERROR) {
            errorShakeTrigger++
        }
    }

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "squirclePressScale"
    )

    val effectiveState = when {
        isDisconnecting -> OrbVisualState.DISCONNECTING
        status == ConnectionStatus.CONNECTED -> OrbVisualState.CONNECTED
        status == ConnectionStatus.CONNECTING || status == ConnectionStatus.RECONNECTING -> OrbVisualState.CONNECTING
        status == ConnectionStatus.ERROR -> OrbVisualState.ERROR
        else -> OrbVisualState.DISCONNECTED
    }

    val auraColor by animateColorAsState(
        targetValue = when (effectiveState) {
            OrbVisualState.CONNECTED -> ext.accentConnected
            OrbVisualState.CONNECTING -> ext.accentConnecting
            OrbVisualState.DISCONNECTING -> MaterialTheme.colorScheme.onSurfaceVariant
            OrbVisualState.ERROR -> ext.accentError
            OrbVisualState.DISCONNECTED -> ext.gradientAccentStart
        },
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "squircleAuraColor"
    )

    val coreStartColor by animateColorAsState(
        targetValue = when (effectiveState) {
            OrbVisualState.CONNECTED -> ext.gradientAccentEnd
            OrbVisualState.CONNECTING -> ext.accentConnecting
            OrbVisualState.DISCONNECTING -> Color(0xFF475569)
            OrbVisualState.ERROR -> ext.accentError
            OrbVisualState.DISCONNECTED -> ext.gradientAccentStart
        },
        animationSpec = tween(360),
        label = "coreStart"
    )

    val coreEndColor by animateColorAsState(
        targetValue = when (effectiveState) {
            OrbVisualState.CONNECTED -> ext.gradientAccentStart
            OrbVisualState.CONNECTING -> Color(0xFFD97706)
            OrbVisualState.DISCONNECTING -> Color(0xFF334155)
            OrbVisualState.ERROR -> Color(0xFFB91C1C)
            OrbVisualState.DISCONNECTED -> Color(0xFF4C44C9)
        },
        animationSpec = tween(360),
        label = "coreEnd"
    )

    val infinite = rememberInfiniteTransition(label = "squircleLoops")
    val sweepRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "squircleSweep"
    )
    val breathPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "squircleBreathPhase"
    )

    fun harmonic(offset: Float, minVal: Float, maxVal: Float): Float {
        val theta = ((breathPhase + offset) % 1f) * 2.0 * PI
        val wave = (0.5 - 0.5 * cos(theta)).toFloat()
        return minVal + (maxVal - minVal) * wave
    }

    val a11yLabel = when (effectiveState) {
        OrbVisualState.CONNECTED -> "Disconnect VPN"
        OrbVisualState.CONNECTING -> "Cancel VPN connection"
        OrbVisualState.DISCONNECTING -> "Disconnecting VPN"
        OrbVisualState.ERROR -> "Reconnect VPN"
        OrbVisualState.DISCONNECTED -> "Connect VPN"
    }

    Box(
        modifier = modifier
            .size(164.dp)
            .veyraErrorShake(errorShakeTrigger)
            .scale(pressScale),
        contentAlignment = Alignment.Center
    ) {
        // Layer 1: Atmospheric radial glow + breathing squircle halos + tap ripple + connecting sweep
        Canvas(modifier = Modifier.size(164.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)

            // Soft radial bloom beneath the dark housing
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraColor.copy(alpha = if (effectiveState == OrbVisualState.CONNECTED) 0.28f else 0.18f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.52f
                ),
                radius = size.minDimension * 0.52f,
                center = center
            )

            // Subtle breathing squircle rings when connected
            if (effectiveState == OrbVisualState.CONNECTED) {
                val s1 = harmonic(0f, 0.78f, 0.88f)
                val s2 = harmonic(0.32f, 0.86f, 0.98f)
                listOf(s1 to 0.24f, s2 to 0.12f).forEach { (sc, alpha) ->
                    val side = size.minDimension * sc
                    val cr = side * 0.28f
                    drawRoundRect(
                        color = auraColor.copy(alpha = alpha),
                        topLeft = Offset(center.x - side / 2f, center.y - side / 2f),
                        size = Size(side, side),
                        cornerRadius = CornerRadius(cr, cr),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }
            }

            // Tap ripple squircle burst
            if (tapRipple.value > 0f && tapRipple.value < 1f) {
                val side = size.minDimension * (0.68f + 0.30f * tapRipple.value)
                val cr = side * 0.28f
                drawRoundRect(
                    color = auraColor.copy(alpha = (1f - tapRipple.value) * 0.45f),
                    topLeft = Offset(center.x - side / 2f, center.y - side / 2f),
                    size = Size(side, side),
                    cornerRadius = CornerRadius(cr, cr),
                    style = Stroke(width = (2.2f * (1f - tapRipple.value)).dp.toPx())
                )
            }

            // Active sweep halo while connecting / disconnecting
            if (effectiveState == OrbVisualState.CONNECTING || effectiveState == OrbVisualState.DISCONNECTING) {
                val sweepDir = if (effectiveState == OrbVisualState.DISCONNECTING) -sweepRotation else sweepRotation
                rotate(degrees = sweepDir, pivot = center) {
                    val side = 122.dp.toPx()
                    val cr = 32.dp.toPx()
                    drawRoundRect(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Transparent,
                                auraColor.copy(alpha = 0.85f),
                                Color.Transparent
                            ),
                            center = center
                        ),
                        topLeft = Offset(center.x - side / 2f, center.y - side / 2f),
                        size = Size(side, side),
                        cornerRadius = CornerRadius(cr, cr),
                        style = Stroke(width = 2.6.dp.toPx())
                    )
                }
            }
        }

        // Layer 2: Sculpted dark translucent outer housing squircle (signature cradle in Images 1-3)
        val outerShape = RoundedCornerShape(32.dp)
        val housingColor = if (ext.isDark) Color(0xCC0D1218) else Color(0xE6FFFFFF)
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(outerShape)
                .background(housingColor)
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            if (ext.isDark) Color.White.copy(alpha = 0.14f) else Color.White,
                            auraColor.copy(alpha = if (effectiveState == OrbVisualState.CONNECTED) 0.36f else 0.14f)
                        )
                    ),
                    shape = outerShape
                ),
            contentAlignment = Alignment.Center
        ) {
            // Layer 3: Inner tactile gradient squircle button
            val innerShape = RoundedCornerShape(23.dp)
            Box(
                modifier = Modifier
                    .size(82.dp)
                    .clip(innerShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(coreStartColor, coreEndColor),
                            start = Offset(0f, 0f),
                            end = Offset(220f, 220f)
                        )
                    )
                    .border(
                        width = 1.2.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.38f),
                                Color.White.copy(alpha = 0.04f)
                            )
                        ),
                        shape = innerShape
                    )
                    .semantics { contentDescription = a11yLabel }
                    .clickable(
                        enabled = enabled && !isDisconnecting,
                        role = Role.Button,
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            tapRippleTrigger++
                            onClick()
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Crisp custom-drawn vector power symbol matching Reference Images 1-3
                Canvas(modifier = Modifier.size(34.dp)) {
                    val strokePx = 2.6.dp.toPx()
                    val r = size.minDimension * 0.38f
                    val c = Offset(size.width / 2f, size.height * 0.54f)
                    drawArc(
                        color = Color.White,
                        startAngle = -52f,
                        sweepAngle = 284f,
                        useCenter = false,
                        topLeft = Offset(c.x - r, c.y - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(c.x, size.height * 0.10f),
                        end = Offset(c.x, size.height * 0.44f),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

private enum class OrbVisualState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}
