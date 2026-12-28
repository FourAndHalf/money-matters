package com.moneymatters.app.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * Apple-design spring and fade presets for Money Matters.
 *
 * Pages and panels are critically damped, so they feel composed; [Momentum] overshoots slightly on gesture handoffs,
 * and [Bouncy] is kept for small elements that pop.
 */
@Immutable
data class MoneyMotion(
    val snappy: SpringSpec<Float> = Snappy,
    val fluid: SpringSpec<Float> = Fluid,
    val momentum: SpringSpec<Float> = Momentum,
    val navigation: SpringSpec<Float> = Navigation,
    val snappyDp: SpringSpec<Dp> = SnappyDp,
    val fluidDp: SpringSpec<Dp> = FluidDp,
    val momentumDp: SpringSpec<Dp> = MomentumDp,
    val navigationDp: SpringSpec<Dp> = NavigationDp,
    val snappyIntOffset: SpringSpec<IntOffset> = SnappyIntOffset,
    val fluidIntOffset: SpringSpec<IntOffset> = FluidIntOffset,
    val momentumIntOffset: SpringSpec<IntOffset> = MomentumIntOffset,
    val navigationIntOffset: SpringSpec<IntOffset> = NavigationIntOffset,
    val snappyIntSize: SpringSpec<IntSize> = SnappyIntSize,
    val fluidIntSize: SpringSpec<IntSize> = FluidIntSize,
    val snappyColor: SpringSpec<Color> = SnappyColor,
    val fluidColor: SpringSpec<Color> = FluidColor,
    val fastFade: TweenSpec<Float> = Companion.fastFade,
    val mediumFade: TweenSpec<Float> = Companion.mediumFade,
    val reducedFade: TweenSpec<Float> = Companion.reducedFade,
) {
    companion object {
        // Float springs
        val Snappy: SpringSpec<Float> = spring(dampingRatio = 0.92f, stiffness = 600f)
        val Fluid: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 380f)
        val Momentum: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 360f)
        val Navigation: SpringSpec<Float> = spring(dampingRatio = 1.0f, stiffness = 420f)

        /** Visible overshoot, for small things that pop: a pressed button letting go, a chosen icon, a toast. */
        val Bouncy: SpringSpec<Float> = spring(dampingRatio = 0.58f, stiffness = 520f)

        /** Quick off the mark, long settle: entrances, charts drawing in, rolling digits. */
        val Decelerate: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

        // The two edges of a sliding thumb: the leading one arrives first, so the thumb stretches on the way.
        val ThumbLeadDp: SpringSpec<Dp> = spring(dampingRatio = 0.78f, stiffness = 900f)
        val ThumbTrailDp: SpringSpec<Dp> = spring(dampingRatio = 0.86f, stiffness = 340f)

        // Dp springs
        val SnappyDp: SpringSpec<Dp> = spring(dampingRatio = 0.92f, stiffness = 600f)
        val FluidDp: SpringSpec<Dp> = spring(dampingRatio = 1.0f, stiffness = 380f)
        val MomentumDp: SpringSpec<Dp> = spring(dampingRatio = 0.82f, stiffness = 360f)
        val NavigationDp: SpringSpec<Dp> = spring(dampingRatio = 1.0f, stiffness = 420f)

        // IntOffset springs
        val SnappyIntOffset: SpringSpec<IntOffset> = spring(dampingRatio = 0.92f, stiffness = 600f)
        val FluidIntOffset: SpringSpec<IntOffset> = spring(dampingRatio = 1.0f, stiffness = 380f)
        val MomentumIntOffset: SpringSpec<IntOffset> = spring(dampingRatio = 0.82f, stiffness = 360f)
        val NavigationIntOffset: SpringSpec<IntOffset> = spring(dampingRatio = 1.0f, stiffness = 420f)

        // IntSize springs
        val SnappyIntSize: SpringSpec<IntSize> = spring(dampingRatio = 0.92f, stiffness = 600f)
        val FluidIntSize: SpringSpec<IntSize> = spring(dampingRatio = 1.0f, stiffness = 380f)

        // Color springs
        val SnappyColor: SpringSpec<Color> = spring(dampingRatio = 0.92f, stiffness = 600f)
        val FluidColor: SpringSpec<Color> = spring(dampingRatio = 1.0f, stiffness = 380f)

        // Fades
        val fastFade: TweenSpec<Float> = tween(durationMillis = 140)
        val mediumFade: TweenSpec<Float> = tween(durationMillis = 180)
        val reducedFade: TweenSpec<Float> = tween(durationMillis = 150)
    }
}

/** True when system animator duration scale is 0 (reduced motion / animations off). */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Active motion presets for Money Matters. */
val LocalMoneyMotion = staticCompositionLocalOf { MoneyMotion() }

/** Safely reads Android's animator duration scale; defaults to false if unavailable (e.g. Robolectric/Preview). */
@Composable
fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
            scale == 0f
        }.getOrDefault(false)
    }
}
