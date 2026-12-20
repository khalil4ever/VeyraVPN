package com.example.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.dp

/**
 * Unified Design System Tokens for Veyra VPN.
 * Consistent 4dp / 8dp spatial grid, sculpted corner radii, and tactile spring curves.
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
    val lg = 22.dp
    val xl = 28.dp
    val pill = 999.dp
}

object VeyraMotion {
    fun <T> tactileSpring() = spring<T>(
        dampingRatio = 0.70f,
        stiffness = Spring.StiffnessMediumLow
    )

    fun <T> snappySpring() = spring<T>(
        dampingRatio = 0.80f,
        stiffness = Spring.StiffnessMedium
    )

    val standardEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
}
