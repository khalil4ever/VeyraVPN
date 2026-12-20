package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.AppUpdateDownloadStatus
import com.example.ui.AppUpdateUiState
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalVeyraColors
import com.example.ui.theme.VeyraMotion
import com.example.ui.theme.VeyraRadius
import com.khalil4ever.veyravpn.update.GitHubUpdateRepository
import com.khalil4ever.veyravpn.update.UpdateGracePeriodStore

/**
 * Multi-layered translucent glassmorphic surface with refractive gradient fill
 * and luminous diagonal specular rim border.
 */
@Composable
fun GodkiGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    accentColor: Color = LocalVeyraColors.current.accentCobalt,
    contentPadding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalVeyraColors.current
    val shape = RoundedCornerShape(cornerRadius)

    val fillBrush = if (ext.isDark) {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xF2151927),
                Color(0xEB0E111B),
                Color(0xF50A0C13)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xF7FFFFFF),
                Color(0xF0F4F6FC)
            )
        )
    }

    val rimBrush = Brush.linearGradient(
        colors = listOf(
            if (ext.isDark) Color.White.copy(alpha = 0.24f) else Color.White,
            accentColor.copy(alpha = 0.42f),
            if (ext.isDark) Color.White.copy(alpha = 0.06f) else accentColor.copy(alpha = 0.14f)
        ),
        start = Offset(0f, 0f),
        end = Offset(900f, 900f)
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(fillBrush, shape)
            .border(width = 1.2.dp, brush = rimBrush, shape = shape)
    ) {
        // Subtle ambient refractive inner bloom at top center
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (ext.isDark) 0.22f else 0.12f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, 0f),
                    radius = size.width * 0.72f
                ),
                radius = size.width * 0.72f,
                center = Offset(size.width * 0.5f, 0f)
            )
            // Specular glass highlight line along top rim
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = if (ext.isDark) 0.34f else 0.75f),
                        Color.Transparent
                    )
                ),
                start = Offset(size.width * 0.14f, 1.5f),
                end = Offset(size.width * 0.86f, 1.5f),
                strokeWidth = 2f
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

/**
 * Primary motion-interactive glass button with spring press physics, haptic feedback,
 * ambient sheen sweep, and directional icon micro-motion.
 */
@Composable
fun GodkiMotionButton(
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
        targetValue = if (pressed && enabled && !loading) 0.955f else 1f,
        animationSpec = VeyraMotion.tactileSpring(),
        label = "motionBtnScale"
    )
    val iconShift by animateFloatAsState(
        targetValue = if (pressed && enabled && !loading) 3f else 0f,
        animationSpec = VeyraMotion.snappySpring(),
        label = "motionBtnIconShift"
    )

    val sheenTransition = rememberInfiniteTransition(label = "btnSheen")
    val sheenProgress by sheenTransition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sheenProgress"
    )

    val cStart = startColor ?: ext.gradientAccentStart
    val cEnd = endColor ?: ext.gradientAccentEnd
    val shape = RoundedCornerShape(VeyraRadius.pill)

    Box(
        modifier = modifier
            .scale(scale)
            .height(54.dp)
            .clip(shape)
            .background(
                brush = if (enabled) {
                    Brush.horizontalGradient(listOf(cStart, cEnd))
                } else {
                    Brush.horizontalGradient(listOf(ext.surfaceElevated, ext.surfaceElevated))
                },
                shape = shape
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (enabled) 0.36f else 0.08f),
                        Color.White.copy(alpha = 0.04f)
                    )
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && !loading
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        // Subtle moving specular glass gleam across the button surface
        if (enabled && !loading) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val centerX = size.width * sheenProgress
                val bandWidth = size.width * 0.38f
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = if (pressed) 0.24f else 0.16f),
                            Color.Transparent
                        ),
                        start = Offset(centerX - bandWidth, 0f),
                        end = Offset(centerX + bandWidth, size.height)
                    )
                )
            }
        }

        AnimatedContent(
            targetState = loading,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "motionBtnContent"
        ) { isLoading ->
            if (isLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                        strokeWidth = 2.2.dp
                    )
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 20.dp)
                ) {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (enabled) Color.White else ext.textMuted,
                            modifier = Modifier
                                .size(19.dp)
                                .offset(x = iconShift.dp)
                        )
                    }
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.2.sp
                        ),
                        color = if (enabled) Color.White else ext.textMuted
                    )
                }
            }
        }
    }
}

/**
 * Secondary frosted glass motion-interactive button (used for "Update Later", secondary actions).
 */
@Composable
fun GodkiGlassOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val ext = LocalVeyraColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = VeyraMotion.tactileSpring(),
        label = "glassOutlineScale"
    )
    val shape = RoundedCornerShape(VeyraRadius.pill)

    Box(
        modifier = modifier
            .scale(scale)
            .height(50.dp)
            .clip(shape)
            .background(
                color = if (pressed) {
                    ext.surfaceElevated.copy(alpha = 0.92f)
                } else {
                    ext.surfaceElevated.copy(alpha = 0.56f)
                },
                shape = shape
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (ext.isDark) 0.20f else 0.7f),
                        ext.borderSubtle
                    )
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 18.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) contentColor else ext.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = if (enabled) contentColor else ext.textMuted
            )
        }
    }
}

/**
 * Automatic Glassmorphic Update Pop-Up Modal with 2-Day (48-Hour) Grace Countdown.
 *
 * - During the 2-day grace period: shows "Update Now" and "Update Later" (cancelable) with live timer.
 * - After 2 days expire (or if release is flagged mandatory): hides "Update Later" and close controls,
 *   blocks back-press and outside-tap dismissal, requiring the user to update before continuing.
 */
@Composable
fun GodkiUpdateModalDialog(
    updateState: AppUpdateUiState,
    onUpdateNow: () -> Unit,
    onInstallVerified: () -> Unit,
    onCancelDownload: () -> Unit,
    onUpdateLater: () -> Unit
) {
    val update = updateState.availableUpdate ?: return
    val ext = LocalVeyraColors.current
    val isMandatory = updateState.isMandatoryEnforced
    val isDownloading = updateState.downloadStatus == AppUpdateDownloadStatus.DOWNLOADING
    val isVerifiedReady = updateState.downloadStatus == AppUpdateDownloadStatus.VERIFIED_READY
    val isFailed = updateState.downloadStatus == AppUpdateDownloadStatus.FAILED

    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    val auraTransition = rememberInfiniteTransition(label = "updateOrbAura")
    val orbPulse by auraTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbPulse"
    )
    val graceFraction = (updateState.remainingGraceMillis.toFloat() / UpdateGracePeriodStore.GRACE_PERIOD_MILLIS.toFloat())
        .coerceIn(0f, 1f)

    val accentColor = if (isMandatory) Color(0xFFF97316) else ext.gradientAccentStart
    val accentEnd = if (isMandatory) Color(0xFFEF4444) else ext.gradientAccentEnd

    Dialog(
        onDismissRequest = {
            if (!isMandatory && !isDownloading) {
                onUpdateLater()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = !isMandatory && !isDownloading,
            dismissOnClickOutside = !isMandatory && !isDownloading,
            usePlatformDefaultWidth = false
        )
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(240)) + scaleIn(
                initialScale = 0.91f,
                animationSpec = VeyraMotion.tactileSpring()
            ),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.94f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                GodkiGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 28.dp,
                    accentColor = accentColor,
                    contentPadding = 22.dp
                ) {
                    // Top bar: Mandatory/Optional status badge + optional close X (hidden when mandatory)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(VeyraRadius.pill),
                            color = accentColor.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.42f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isMandatory) Icons.Rounded.Lock else Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (isMandatory) "MANDATORY UPDATE" else "NEW UPDATE AVAILABLE",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.7.sp
                                    ),
                                    color = accentColor
                                )
                            }
                        }

                        if (!isMandatory && !isDownloading) {
                            IconButton(
                                onClick = onUpdateLater,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(ext.surfaceElevated.copy(alpha = 0.7f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    // Animated Glass Crest + Headline
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                modifier = Modifier
                                    .size(78.dp)
                                    .scale(orbPulse)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.radialGradient(
                                            listOf(
                                                accentColor.copy(alpha = 0.36f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Brush.linearGradient(listOf(accentColor, accentEnd)))
                                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isVerifiedReady) Icons.Rounded.VerifiedUser else Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        Text(
                            text = if (isMandatory) "Update Required to Continue" else "Godki 5.0 VPN v${update.versionName}",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(6.dp))

                        // Version comparison pill
                        Surface(
                            shape = RoundedCornerShape(VeyraRadius.pill),
                            color = ext.surfaceElevated.copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, ext.borderSubtle)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "v${updateState.currentVersionName}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    color = ext.textMuted
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "v${update.versionName}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = accentColor
                                )
                                if (update.apkSizeBytes > 0L) {
                                    Text(
                                        text = "• ${GitHubUpdateRepository.formatBytes(update.apkSizeBytes)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = ext.textMuted
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // 2-Day Grace Countdown / Enforcement Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isMandatory) {
                            Color(0x26EF4444)
                        } else {
                            ext.surfaceElevated.copy(alpha = 0.65f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isMandatory) Color(0x66EF4444) else ext.borderSubtle
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isMandatory) Icons.Rounded.Lock else Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        tint = if (isMandatory) Color(0xFFEF4444) else Color(0xFFF59E0B),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = if (isMandatory) "2-Day Grace Expired" else "Mandatory in",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isMandatory) Color(0xFFFCA5A5) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = updateState.formattedGraceCountdown.ifBlank {
                                        if (isMandatory) "Required now" else "48h 00m"
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (isMandatory) Color(0xFFEF4444) else Color(0xFFF59E0B)
                                )
                            }

                            if (!isMandatory) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { graceFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = if (graceFraction < 0.25f) Color(0xFFF97316) else Color(0xFFF59E0B),
                                    trackColor = ext.borderSubtle.copy(alpha = 0.55f),
                                    strokeCap = StrokeCap.Round
                                )
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = "You can skip for now. After 2 days, updating becomes mandatory to continue using Godki 5.0 VPN.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.textMuted
                                )
                            } else {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Your 2-day grace period has ended. Please install v${update.versionName} now to continue using Godki 5.0 VPN.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFECACA)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Release Notes Box
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ext.surfaceElevated.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, ext.borderSubtle.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 124.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "WHAT'S NEW",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.6.sp
                                ),
                                color = ext.textMuted
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = update.releaseNotes.ifBlank {
                                    "Security hardening, faster updates, and UI refinements for Godki 5.0 VPN."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Live Download / Verification Progress
                    if (isDownloading) {
                        Spacer(Modifier.height(14.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = ext.surfaceElevated.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = updateState.downloadStage.ifBlank { "Downloading verified APK…" },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${(updateState.downloadProgress * 100f).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = accentColor
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { updateState.downloadProgress.coerceIn(0.03f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = accentColor,
                                    trackColor = ext.borderSubtle,
                                    strokeCap = StrokeCap.Round
                                )
                                if (updateState.totalBytes > 0L) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "${GitHubUpdateRepository.formatBytes(updateState.downloadedBytes)} / ${GitHubUpdateRepository.formatBytes(updateState.totalBytes)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = ext.textMuted
                                    )
                                }
                            }
                        }
                    }

                    // Verified Ready Banner
                    if (isVerifiedReady) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ext.accentConnected.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, ext.accentConnected.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = ext.accentConnected,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "APK SHA-256 & signing certificate verified. Ready to install.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.accentConnected
                                )
                            }
                        }
                    }

                    // Error Banner (download or install permission error)
                    val activeError = updateState.installError ?: updateState.downloadError?.takeIf { isFailed }
                    if (!activeError.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, ext.accentError.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = ext.accentError,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = activeError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    // Action Buttons
                    when {
                        isVerifiedReady -> {
                            GodkiMotionButton(
                                text = "Install Update Now",
                                icon = Icons.Rounded.InstallMobile,
                                startColor = ext.accentConnected,
                                endColor = Color(0xFF10B981),
                                onClick = onInstallVerified,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        isDownloading -> {
                            GodkiMotionButton(
                                text = "Downloading & Verifying…",
                                loading = true,
                                enabled = false,
                                startColor = accentColor,
                                endColor = accentEnd,
                                onClick = {},
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (!isMandatory) {
                                Spacer(Modifier.height(10.dp))
                                GodkiGlassOutlineButton(
                                    text = "Cancel Download",
                                    icon = Icons.Rounded.Close,
                                    onClick = onCancelDownload,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        else -> {
                            GodkiMotionButton(
                                text = if (isFailed) "Retry Update Now" else "Update Now",
                                icon = Icons.Rounded.Download,
                                startColor = accentColor,
                                endColor = accentEnd,
                                onClick = onUpdateNow,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (!isMandatory) {
                                Spacer(Modifier.height(10.dp))
                                GodkiGlassOutlineButton(
                                    text = "Update Later",
                                    onClick = onUpdateLater,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
