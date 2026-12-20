package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.AppUpdateDownloadStatus
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraMotion
import com.example.ui.theme.VeyraRadius
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Damped horizontal spring shake on validation error.
 */
fun Modifier.veyraErrorShake(triggerKey: Int): Modifier = composed {
    val offsetX = remember { Animatable(0f) }
    LaunchedEffect(triggerKey) {
        if (triggerKey > 0) {
            val keyframes = listOf(-14f, 12f, -9f, 6f, -3f, 0f)
            for (target in keyframes) {
                offsetX.animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = 52, easing = FastOutSlowInEasing)
                )
            }
        }
    }
    offset { IntOffset(offsetX.value.dp.roundToPx(), 0) }
}

/**
 * Morphing Copy button: clipboard icon morphs into a stroke-drawn checkmark
 * while label slides vertically from idle -> copied.
 */
@Composable
fun VeyraCopyMorphButton(
    idleLabel: String = "Copy",
    copiedLabel: String = "Copied",
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    val haptic = LocalHapticFeedback.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800L)
            copied = false
        }
    }

    val borderColor by animateColorAsState(
        targetValue = if (copied) ext.accentConnected.copy(alpha = 0.55f) else ext.borderSubtle,
        animationSpec = tween(250),
        label = "copyBorder"
    )
    val contentColor by animateColorAsState(
        targetValue = if (copied) ext.accentConnected else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(250),
        label = "copyColor"
    )
    val bgColor by animateColorAsState(
        targetValue = if (copied) ext.accentConnected.copy(alpha = 0.14f) else ext.surfaceElevated,
        animationSpec = tween(250),
        label = "copyBg"
    )
    val checkProgress by animateFloatAsState(
        targetValue = if (copied) 1f else 0f,
        animationSpec = tween(durationMillis = 340, easing = VeyraMotion.standardEase),
        label = "copyCheckDraw"
    )
    val clipScale by animateFloatAsState(
        targetValue = if (copied) 0.35f else 1f,
        animationSpec = VeyraMotion.snappySpring(),
        label = "clipScale"
    )

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(VeyraRadius.pill))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCopy()
                copied = true
            },
        shape = RoundedCornerShape(VeyraRadius.pill),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)
        ) {
            Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                if (checkProgress < 0.25f) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = idleLabel,
                        tint = contentColor,
                        modifier = Modifier
                            .size(15.dp)
                            .scale(clipScale)
                    )
                }
                if (checkProgress > 0.01f) {
                    Canvas(modifier = Modifier.size(16.dp)) {
                        drawAnimatedCheckmark(
                            progress = checkProgress,
                            color = ext.accentConnected,
                            strokeWidthPx = 2.1.dp.toPx()
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = copied,
                transitionSpec = {
                    (slideInVertically { it } + fadeIn(tween(180))) togetherWith
                        (slideOutVertically { -it } + fadeOut(tween(150)))
                },
                label = "copyLabelSwap"
            ) { isDone ->
                Text(
                    text = if (isDone) copiedLabel else idleLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = contentColor
                )
            }
        }
    }
}

/**
 * Width-morphing Download Ring CTA button for GitHub Releases updates.
 */
@Composable
fun VeyraDownloadRingButton(
    status: AppUpdateDownloadStatus,
    progress: Float,
    onStartDownload: () -> Unit,
    onInstallVerified: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    val haptic = LocalHapticFeedback.current
    val isDownloading = status == AppUpdateDownloadStatus.DOWNLOADING
    val isReady = status == AppUpdateDownloadStatus.VERIFIED_READY

    val borderColor by animateColorAsState(
        targetValue = when {
            isReady -> ext.accentConnected
            isDownloading -> ext.accentCobalt.copy(alpha = 0.50f)
            else -> Color.White.copy(alpha = 0.20f)
        },
        animationSpec = tween(320),
        label = "dlBorderColor"
    )

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "dlRingProgress"
    )
    val checkProgress by animateFloatAsState(
        targetValue = if (isReady) 1f else 0f,
        animationSpec = tween(420, easing = VeyraMotion.standardEase),
        label = "dlCheckDraw"
    )
    val infinite = rememberInfiniteTransition(label = "dlVerifySpin")
    val spinAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dlSpinAngle"
    )

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val targetWidth by animateDpAsState(
            targetValue = if (isDownloading) 58.dp else maxWidth,
            animationSpec = VeyraMotion.tactileSpring(),
            label = "dlMorphWidth"
        )
        val targetHeight by animateDpAsState(
            targetValue = if (isDownloading) 58.dp else 52.dp,
            animationSpec = VeyraMotion.tactileSpring(),
            label = "dlMorphHeight"
        )
        val shape = RoundedCornerShape(VeyraRadius.pill)

        val bgBrush = when {
            isReady -> Brush.horizontalGradient(listOf(ext.accentConnected, Color(0xFF159E76)))
            isDownloading -> Brush.horizontalGradient(listOf(ext.surfaceElevated, ext.surfaceElevated))
            else -> Brush.horizontalGradient(listOf(ext.gradientAccentStart, ext.gradientAccentEnd))
        }

        Surface(
            modifier = Modifier
                .width(targetWidth)
                .height(targetHeight)
                .clip(shape)
                .clickable(enabled = !isDownloading) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (isReady) onInstallVerified() else onStartDownload()
                },
            shape = shape,
            color = Color.Transparent,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(bgBrush),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isDownloading -> {
                        val isVerifyingPhase = animatedProgress >= 0.99f
                        Canvas(modifier = Modifier.size(38.dp)) {
                            val strokePx = 3.2.dp.toPx()
                            val inset = strokePx / 2f
                            val arcSize = Size(size.width - strokePx, size.height - strokePx)
                            drawCircle(
                                color = ext.borderSubtle.copy(alpha = 0.7f),
                                radius = (size.minDimension - strokePx) / 2f,
                                style = Stroke(width = strokePx)
                            )
                            if (isVerifyingPhase) {
                                drawArc(
                                    color = ext.accentConnected,
                                    startAngle = spinAngle,
                                    sweepAngle = 120f,
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                )
                            } else {
                                drawArc(
                                    color = ext.accentCobalt,
                                    startAngle = -90f,
                                    sweepAngle = (animatedProgress * 360f).coerceAtLeast(18f),
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                )
                            }
                        }
                        if (animatedProgress < 0.99f && animatedProgress > 0f) {
                            Text(
                                text = "${(animatedProgress * 100).roundToInt()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    isReady -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Canvas(modifier = Modifier.size(20.dp)) {
                                drawAnimatedCheckmark(
                                    progress = checkProgress,
                                    color = Color.White,
                                    strokeWidthPx = 2.4.dp.toPx()
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Rounded.InstallMobile,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Install Verified Update",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }

                    else -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Download & Verify APK",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

data class VeyraNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

/**
 * Minimalist architectural bottom navigation bar inspired by Reference Images 1 & 3:
 * pure obsidian dock, hairline top divider, crisp periwinkle-violet active icon & subtle glow.
 */
@Composable
fun VeyraFloatingNavBar(
    items: List<VeyraNavItem>,
    currentRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalVeyraColors.current
    val haptic = LocalHapticFeedback.current
    val selectedIndex = items.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(color = ext.dividerHairline, thickness = 0.8.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { idx, item ->
                val selected = idx == selectedIndex
                val tint by animateColorAsState(
                    targetValue = if (selected) ext.accentCobalt else ext.textMuted,
                    animationSpec = tween(220),
                    label = "navItemTint"
                )
                val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.08f else 0.96f,
                    animationSpec = VeyraMotion.snappySpring(),
                    label = "navItemScale"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!selected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(item.route)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .width(26.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(ext.gradientAccentStart, ext.gradientAccentEnd)
                                    )
                                )
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier
                                .size(22.dp)
                                .scale(iconScale)
                        )
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                letterSpacing = 0.1.sp
                            ),
                            color = tint,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAnimatedCheckmark(
    progress: Float,
    color: Color,
    strokeWidthPx: Float
) {
    val fullPath = Path().apply {
        moveTo(size.width * 0.18f, size.height * 0.52f)
        lineTo(size.width * 0.42f, size.height * 0.76f)
        lineTo(size.width * 0.84f, size.height * 0.28f)
    }
    val measure = PathMeasure()
    measure.setPath(fullPath, false)
    val partial = Path()
    measure.getSegment(0f, measure.length * progress.coerceIn(0f, 1f), partial, true)
    drawPath(
        path = partial,
        color = color,
        style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}
