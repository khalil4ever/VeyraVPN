package com.example.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.dp

/**
 * Figma-aligned Design System Tokens for Veyra VPN.
 * Strict 4dp / 8dp spatial rhythm, unified corner radii, and motion curves
 * aligned with guanmo-ai/ui-moments spring physics.
 */
object VeyraSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
}

object VeyraRadius {
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 28.dp
    val pill = 999.dp
}

object VeyraMotion {
    /** Expressive tactile spring matching ui-moments --spring */
    fun <T> tactileSpring() = spring<T>(
        dampingRatio = 0.68f,
        stiffness = Spring.StiffnessMediumLow
    )

    /** Snappy micro-transition spring for icons, pills, and tab indicators */
    fun <T> snappySpring() = spring<T>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMedium
    )

    /** Smooth Figma/Apple-inspired decelerate ease */
    val standardEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
}
