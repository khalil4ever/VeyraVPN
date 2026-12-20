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
    val borderHighlight: Color,
    val dividerHairline: Color,
    val textMuted: Color,
    val accentConnected: Color,
    val accentConnectedDeep: Color,
    val accentConnecting: Color,
    val accentError: Color,
    val accentCobalt: Color,
    val gradientAccentStart: Color,
    val gradientAccentEnd: Color,
    val heroGlowTop: Color,
    val heroGlowBottom: Color
)

val LocalVeyraColors = staticCompositionLocalOf {
    VeyraExtendedColors(
        isDark = true,
        surfaceGlass = VeyraDarkSurfaceGlass,
        surfaceElevated = VeyraDarkSurfaceElevated,
        borderSubtle = VeyraDarkBorder,
        borderHighlight = VeyraDarkBorderHighlight,
        dividerHairline = VeyraDarkDivider,
        textMuted = VeyraDarkTextMuted,
        accentConnected = VeyraEmeraldDark,
        accentConnectedDeep = VeyraEmeraldDeep,
        accentConnecting = VeyraAmberDark,
        accentError = VeyraCoralDark,
        accentCobalt = VeyraVioletDark,
        gradientAccentStart = VeyraVioletStart,
        gradientAccentEnd = VeyraVioletEnd,
        heroGlowTop = Color(0xFF0B1918),
        heroGlowBottom = VeyraDarkBackground
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = VeyraVioletDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1F1D4A),
    onPrimaryContainer = Color(0xFFE4E2FF),
    secondary = VeyraEmeraldDark,
    onSecondary = Color(0xFF03261C),
    secondaryContainer = Color(0xFF09382C),
    onSecondaryContainer = Color(0xFFCFFAEA),
    tertiary = Color(0xFFCBD5E1),
    onTertiary = Color(0xFF0E1118),
    background = VeyraDarkBackground,
    onBackground = VeyraDarkTextPrimary,
    surface = VeyraDarkSurface,
    onSurface = VeyraDarkTextPrimary,
    surfaceVariant = VeyraDarkSurfaceElevated,
    onSurfaceVariant = VeyraDarkTextSecondary,
    outline = VeyraDarkBorder,
    outlineVariant = VeyraDarkDivider,
    error = VeyraCoralDark,
    onError = Color.White,
    errorContainer = Color(0xFF341418),
    onErrorContainer = Color(0xFFFFD4D4)
)

private val LightColorScheme = lightColorScheme(
    primary = VeyraVioletLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7E5FF),
    onPrimaryContainer = Color(0xFF221B7A),
    secondary = VeyraEmeraldLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD4F6EA),
    onSecondaryContainer = Color(0xFF064C37),
    tertiary = Color(0xFF334155),
    onTertiary = Color.White,
    background = VeyraLightBackground,
    onBackground = VeyraLightTextPrimary,
    surface = VeyraLightSurface,
    onSurface = VeyraLightTextPrimary,
    surfaceVariant = VeyraLightSurfaceElevated,
    onSurfaceVariant = VeyraLightTextSecondary,
    outline = VeyraLightBorder,
    outlineVariant = VeyraLightDivider,
    error = VeyraCoralLight,
    onError = Color.White,
    errorContainer = Color(0xFFFEE4E4),
    onErrorContainer = Color(0xFF8C1D1E)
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
            borderHighlight = VeyraDarkBorderHighlight,
            dividerHairline = VeyraDarkDivider,
            textMuted = VeyraDarkTextMuted,
            accentConnected = VeyraEmeraldDark,
            accentConnectedDeep = VeyraEmeraldDeep,
            accentConnecting = VeyraAmberDark,
            accentError = VeyraCoralDark,
            accentCobalt = VeyraVioletDark,
            gradientAccentStart = VeyraVioletStart,
            gradientAccentEnd = VeyraVioletEnd,
            heroGlowTop = Color(0xFF0A1617),
            heroGlowBottom = VeyraDarkBackground
        )
    } else {
        VeyraExtendedColors(
            isDark = false,
            surfaceGlass = VeyraLightSurfaceGlass,
            surfaceElevated = VeyraLightSurfaceElevated,
            borderSubtle = VeyraLightBorder,
            borderHighlight = VeyraLightBorderHighlight,
            dividerHairline = VeyraLightDivider,
            textMuted = VeyraLightTextMuted,
            accentConnected = VeyraEmeraldLight,
            accentConnectedDeep = Color(0xFFB5ECDA),
            accentConnecting = VeyraAmberLight,
            accentError = VeyraCoralLight,
            accentCobalt = VeyraVioletLight,
            gradientAccentStart = VeyraVioletLight,
            gradientAccentEnd = Color(0xFF7D75FF),
            heroGlowTop = Color(0xFFE7F5F0),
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
