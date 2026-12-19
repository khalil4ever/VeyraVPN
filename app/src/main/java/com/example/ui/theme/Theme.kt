package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.data.preferences.ThemeMode

@Immutable
data class VeyraExtendedColors(
    val isDark: Boolean,
    val surfaceGlass: Color,
    val surfaceElevated: Color,
    val borderSubtle: Color,
    val textMuted: Color,
    val accentConnected: Color,
    val accentConnecting: Color,
    val accentError: Color,
    val accentCobalt: Color,
    val heroGlowTop: Color,
    val heroGlowBottom: Color
)

val LocalVeyraColors = staticCompositionLocalOf {
    VeyraExtendedColors(
        isDark = true,
        surfaceGlass = VeyraDarkSurfaceGlass,
        surfaceElevated = VeyraDarkSurfaceElevated,
        borderSubtle = VeyraDarkBorder,
        textMuted = VeyraDarkTextMuted,
        accentConnected = VeyraEmeraldDark,
        accentConnecting = VeyraAmberDark,
        accentError = VeyraCoralDark,
        accentCobalt = VeyraCobaltDark,
        heroGlowTop = Color(0xFF131D31),
        heroGlowBottom = VeyraDarkBackground
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = VeyraCobaltDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF172B4D),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = VeyraEmeraldDark,
    onSecondary = Color(0xFF022C22),
    secondaryContainer = Color(0xFF064E3B),
    onSecondaryContainer = Color(0xFFD1FAE5),
    tertiary = VeyraTitanium,
    onTertiary = Color(0xFF0F172A),
    background = VeyraDarkBackground,
    onBackground = VeyraDarkTextPrimary,
    surface = VeyraDarkSurface,
    onSurface = VeyraDarkTextPrimary,
    surfaceVariant = VeyraDarkSurfaceElevated,
    onSurfaceVariant = VeyraDarkTextSecondary,
    outline = VeyraDarkBorder,
    outlineVariant = Color(0xFF1E293B),
    error = VeyraCoralDark,
    onError = Color.White,
    errorContainer = Color(0xFF45141A),
    onErrorContainer = Color(0xFFFECACA)
)

private val LightColorScheme = lightColorScheme(
    primary = VeyraCobaltLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = VeyraEmeraldLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF065F46),
    tertiary = Color(0xFF334155),
    onTertiary = Color.White,
    background = VeyraLightBackground,
    onBackground = VeyraLightTextPrimary,
    surface = VeyraLightSurface,
    onSurface = VeyraLightTextPrimary,
    surfaceVariant = VeyraLightSurfaceElevated,
    onSurfaceVariant = VeyraLightTextSecondary,
    outline = VeyraLightBorder,
    outlineVariant = Color(0xFFE2E8F0),
    error = VeyraCoralLight,
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF991B1B)
)

@Composable
fun VeyraVpnTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extended = if (darkTheme) {
        VeyraExtendedColors(
            isDark = true,
            surfaceGlass = VeyraDarkSurfaceGlass,
            surfaceElevated = VeyraDarkSurfaceElevated,
            borderSubtle = VeyraDarkBorder,
            textMuted = VeyraDarkTextMuted,
            accentConnected = VeyraEmeraldDark,
            accentConnecting = VeyraAmberDark,
            accentError = VeyraCoralDark,
            accentCobalt = VeyraCobaltDark,
            heroGlowTop = Color(0xFF131D31),
            heroGlowBottom = VeyraDarkBackground
        )
    } else {
        VeyraExtendedColors(
            isDark = false,
            surfaceGlass = VeyraLightSurfaceGlass,
            surfaceElevated = VeyraLightSurfaceElevated,
            borderSubtle = VeyraLightBorder,
            textMuted = VeyraLightTextMuted,
            accentConnected = VeyraEmeraldLight,
            accentConnecting = VeyraAmberLight,
            accentError = VeyraCoralLight,
            accentCobalt = VeyraCobaltLight,
            heroGlowTop = Color(0xFFE8EEF8),
            heroGlowBottom = VeyraLightBackground
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalVeyraColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VeyraTypography,
            content = content
        )
    }
}
