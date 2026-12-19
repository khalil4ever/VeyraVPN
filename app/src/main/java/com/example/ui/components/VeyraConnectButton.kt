package com.example.ui.components

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalVeyraColors
import com.example.vpn.ConnectionStatus

/**
 * Hero animated Veyra VPN Connect / Disconnect control.
 * Driven exclusively by real ConnectionStatus + transient disconnecting state.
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
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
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

    val infinite = rememberInfiniteTransition(label = "orbLoops")
    val sweepRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweepAngle"
    )
    val breathScale by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "connectedPulse"
    )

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
            .size(216.dp)
            .scale(pressScale),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(216.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = size.minDimension / 2f

            // Subtle ambient radial halo (restrained, refined depth)
            val haloAlpha = when (effectiveState) {
                OrbVisualState.CONNECTED -> 0.16f
                OrbVisualState.CONNECTING -> 0.14f
                OrbVisualState.ERROR -> 0.14f
                else -> 0.08f
            }
            val haloRadius = if (effectiveState == OrbVisualState.CONNECTED) {
                maxRadius * breathScale
            } else {
                maxRadius * 0.96f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accentColor.copy(alpha = haloAlpha), Color.Transparent),
                    center = center,
                    radius = haloRadius
                ),
                radius = haloRadius,
                center = center
            )

            // Outer precision track ring
            val trackRadius = maxRadius * 0.80f
            drawCircle(
                color = ext.borderSubtle.copy(alpha = 0.7f),
                radius = trackRadius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // State-specific active ring geometry
            val arcTopLeft = Offset(center.x - trackRadius, center.y - trackRadius)
            val arcSize = Size(trackRadius * 2f, trackRadius * 2f)
            when (effectiveState) {
                OrbVisualState.CONNECTING -> {
                    drawArc(
                        color = accentColor,
                        startAngle = sweepRotation,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = accentColor.copy(alpha = 0.35f),
                        startAngle = sweepRotation + 180f,
                        sweepAngle = 70f,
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
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                OrbVisualState.CONNECTED -> {
                    drawCircle(
                        color = accentColor.copy(alpha = 0.88f),
                        radius = trackRadius,
                        center = center,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }

                OrbVisualState.ERROR -> {
                    drawCircle(
                        color = accentColor.copy(alpha = 0.75f),
                        radius = trackRadius,
                        center = center,
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                }

                OrbVisualState.DISCONNECTED -> Unit
            }
        }

        // Tactile inner button core
        val coreBrush = Brush.verticalGradient(
            colors = if (ext.isDark) {
                listOf(Color(0xFF1A253B), Color(0xFF0E1525))
            } else {
                listOf(Color(0xFFFFFFFF), Color(0xFFF1F5FB))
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
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            // Subtle inner metallic rim
            Canvas(modifier = Modifier.size(144.dp)) {
                drawCircle(
                    color = accentColor.copy(alpha = if (effectiveState == OrbVisualState.CONNECTED) 0.55f else 0.25f),
                    style = Stroke(width = 1.5.dp.toPx())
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
