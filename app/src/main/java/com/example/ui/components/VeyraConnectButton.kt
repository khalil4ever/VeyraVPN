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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalVeyraColors
import com.example.vpn.ConnectionStatus
import kotlin.math.PI
import kotlin.math.sin

/**
 * Hero Veyra VPN Connect / Disconnect orb enhanced with the "Breath Orb" phase-staggered
 * concentric ring motion from guanmo-ai/ui-moments plus haptic press feedback and ripple pulse.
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
            tapRipple.animateTo(1f, animationSpec = tween(560, easing = FastOutSlowInEasing))
        }
    }

    LaunchedEffect(status) {
        if (status == ConnectionStatus.ERROR) {
            errorShakeTrigger++
        }
    }

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "orbPressScale"
    )

    val effectiveState = when {
        isDisconnecting -> OrbVisualState.DISCONNECTING
        status == ConnectionStatus.CONNECTED -> OrbVisualState.CONNECTED
        status == ConnectionStatus.CONNECTING || status == ConnectionStatus.RECONNECTING -> OrbVisualState.CONNECTING
        status == ConnectionStatus.ERROR -> OrbVisualState.ERROR
        else -> OrbVisualState.DISCONNECTED
    }

    val accentColor by animateColorAsState(
        targetValue = when (effectiveState) {
            OrbVisualState.CONNECTED -> ext.accentConnected
            OrbVisualState.CONNECTING -> ext.accentConnecting
            OrbVisualState.DISCONNECTING -> MaterialTheme.colorScheme.onSurfaceVariant
            OrbVisualState.ERROR -> ext.accentError
            OrbVisualState.DISCONNECTED -> ext.accentCobalt
        },
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "orbAccent"
    )

    val infinite = rememberInfiniteTransition(label = "breathOrbLoops")
    val sweepRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweepAngle"
    )
    // Continuous normalized phase [0..1] for ui-moments Breath Orb staggered concentric rings
    val breathPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(5600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "breathPhase"
    )

    fun harmonicScale(phaseOffset: Float, minScale: Float, maxScale: Float): Float {
        val theta = ((breathPhase + phaseOffset) % 1f) * 2.0 * PI
        val wave = (0.5 - 0.5 * kotlin.math.cos(theta)).toFloat()
        return minScale + (maxScale - minScale) * wave
    }

    val actionLabel = when (effectiveState) {
        OrbVisualState.CONNECTED -> "CONNECTED"
        OrbVisualState.CONNECTING -> if (status == ConnectionStatus.RECONNECTING) "RECONNECTING" else "CONNECTING"
        OrbVisualState.DISCONNECTING -> "DISCONNECTING"
        OrbVisualState.ERROR -> "RETRY"
        OrbVisualState.DISCONNECTED -> "CONNECT"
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
            .size(236.dp)
            .veyraErrorShake(errorShakeTrigger)
            .scale(pressScale),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(236.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f

            // Staggered Breath Orb harmonic scales (faithful to ui-moments -.25 and -.50 delays)
            val coreBreath = if (effectiveState == OrbVisualState.CONNECTED) {
                harmonicScale(0f, 0.90f, 1.0f)
            } else {
                harmonicScale(0f, 0.95f, 1.0f)
            }
            val ring1Scale = harmonicScale(0.18f, 0.78f, 0.94f)
            val ring2Scale = harmonicScale(0.36f, 0.84f, 1.02f)

            // Soft radial atmospheric aura
            val auraAlpha = when (effectiveState) {
                OrbVisualState.CONNECTED -> 0.19f
                OrbVisualState.CONNECTING -> 0.15f
                OrbVisualState.ERROR -> 0.15f
                else -> 0.09f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accentColor.copy(alpha = auraAlpha), Color.Transparent),
                    center = center,
                    radius = maxRadius * coreBreath
                ),
                radius = maxRadius * coreBreath,
                center = center
            )

            // Breath Orb Outer Ring 2 (phase-delayed -0.36)
            val outerAlpha = when (effectiveState) {
                OrbVisualState.CONNECTED -> 0.22f
                OrbVisualState.CONNECTING -> 0.16f
                else -> 0.11f
            }
            drawCircle(
                color = accentColor.copy(alpha = outerAlpha),
                radius = maxRadius * 0.95f * ring2Scale,
                center = center,
                style = Stroke(width = 1.4.dp.toPx())
            )

            // Breath Orb Inner Ring 1 (phase-delayed -0.18)
            val midAlpha = when (effectiveState) {
                OrbVisualState.CONNECTED -> 0.42f
                OrbVisualState.CONNECTING -> 0.28f
                else -> 0.18f
            }
            drawCircle(
                color = accentColor.copy(alpha = midAlpha),
                radius = maxRadius * 0.84f * ring1Scale,
                center = center,
                style = Stroke(width = 1.6.dp.toPx())
            )

            // Precision stationary instrument track ring
            val trackRadius = maxRadius * 0.73f
            drawCircle(
                color = ext.borderSubtle.copy(alpha = 0.72f),
                radius = trackRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // Tap ripple pulse (ui-moments Ripple feedback)
            if (tapRipple.value > 0f && tapRipple.value < 1f) {
                val r = trackRadius + (maxRadius - trackRadius) * tapRipple.value
                drawCircle(
                    color = accentColor.copy(alpha = (1f - tapRipple.value) * 0.45f),
                    radius = r,
                    center = center,
                    style = Stroke(width = (2.5f * (1f - tapRipple.value)).dp.toPx())
                )
            }

            // State-specific active track arcs
            val arcTopLeft = Offset(center.x - trackRadius, center.y - trackRadius)
            val arcSize = Size(trackRadius * 2f, trackRadius * 2f)
            when (effectiveState) {
                OrbVisualState.CONNECTING -> {
                    drawArc(
                        color = accentColor,
                        startAngle = sweepRotation,
                        sweepAngle = 112f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = accentColor.copy(alpha = 0.35f),
                        startAngle = sweepRotation + 180f,
                        sweepAngle = 68f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                OrbVisualState.DISCONNECTING -> {
                    drawArc(
                        color = accentColor,
                        startAngle = -sweepRotation,
                        sweepAngle = 88f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                OrbVisualState.CONNECTED -> {
                    drawCircle(
                        color = accentColor.copy(alpha = 0.92f),
                        radius = trackRadius,
                        center = center,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }

                OrbVisualState.ERROR -> {
                    drawCircle(
                        color = accentColor.copy(alpha = 0.78f),
                        radius = trackRadius,
                        center = center,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }

                OrbVisualState.DISCONNECTED -> {
                    // Subtle top specular arc for tactile depth
                    drawArc(
                        color = accentColor.copy(alpha = 0.35f),
                        startAngle = -140f,
                        sweepAngle = 100f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }

        // Tactile inner button core with Figma-grade top specular bevel
        val coreBrush = Brush.verticalGradient(
            colors = if (ext.isDark) {
                listOf(Color(0xFF1D2A42), Color(0xFF0D1424))
            } else {
                listOf(Color(0xFFFFFFFF), Color(0xFFEDF2FA))
            }
        )

        Box(
            modifier = Modifier
                .size(144.dp)
                .clip(CircleShape)
                .background(coreBrush)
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
            Canvas(modifier = Modifier.size(144.dp)) {
                drawCircle(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (effectiveState == OrbVisualState.CONNECTED) 0.72f else 0.36f),
                            accentColor.copy(alpha = 0.12f)
                        )
                    ),
                    style = Stroke(width = 1.6.dp.toPx())
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = when (effectiveState) {
                        OrbVisualState.CONNECTED -> Icons.Rounded.Shield
                        OrbVisualState.ERROR -> Icons.Rounded.Refresh
                        else -> Icons.Rounded.PowerSettingsNew
                    },
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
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
