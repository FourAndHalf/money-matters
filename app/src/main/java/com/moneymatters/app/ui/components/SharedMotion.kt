package com.moneymatters.app.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlin.math.hypot
import kotlin.math.max

/** Where a page sits in the app's shared transition. [origin] keeps two tabs showing the same entry apart. */
@OptIn(ExperimentalSharedTransitionApi::class)
class SharedRoute(val transition: SharedTransitionScope, val visibility: AnimatedVisibilityScope, val origin: Any)

val LocalSharedRoute = compositionLocalOf<SharedRoute?> { null }

/** On a row and on the hero of the page it opens, with the same [key]: the row grows into the hero, and back. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedContainer(key: String): Modifier {
    val route = LocalSharedRoute.current
    if (route == null || MoneyTheme.reducedMotion) return this
    return with(route.transition) {
        this@sharedContainer.sharedBounds(
            rememberSharedContentState("${route.origin}/$key"),
            route.visibility,
            boundsTransform = { _, _ -> spring(dampingRatio = 0.86f, stiffness = 340f) },
        )
    }
}

/** Opens a page as an ink circle growing out of the button at [origin] (root px), and closes it back into it. */
@Composable
fun AnimatedVisibilityScope.CircularReveal(origin: Offset, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val ink = MoneyTheme.colors.anchor
    val opened by transition.animateFloat(
        transitionSpec = { if (targetState == EnterExitState.Visible) spring(1f, 210f) else spring(1f, 420f) },
        label = "circularReveal",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    val path = remember { Path() }
    Box(
        modifier.drawWithContent {
            val t = opened
            if (t >= 0.999f) {
                drawContent()
            } else {
                val at = if (origin == Offset.Unspecified) Offset(size.width / 2, size.height) else origin
                val start = 28.dp.toPx()
                val reach = hypot(max(at.x, size.width - at.x), max(at.y, size.height - at.y))
                path.reset()
                path.addOval(Rect(at, start + (reach - start) * t.coerceAtLeast(0f)))
                clipPath(path) {
                    this@drawWithContent.drawContent()
                    drawRect(ink, alpha = (1f - t * 2.4f).coerceIn(0f, 1f))
                }
            }
        },
        content = content,
    )
}

private class LastEdge(var start: Dp)

/**
 * The start and end of a sliding selection thumb. The edge facing the way it moves leads and the other catches up, so
 * the thumb stretches with speed and gathers itself on arrival.
 */
@Composable
internal fun animateThumb(start: Dp, width: Dp): Pair<Dp, Dp> {
    val reducedMotion = MoneyTheme.reducedMotion
    val last = remember { LastEdge(start) }
    val forward = remember(start) { (start >= last.start).also { last.start = start } }
    val lead = if (reducedMotion) snap<Dp>() else MoneyMotion.ThumbLeadDp
    val trail = if (reducedMotion) snap<Dp>() else MoneyMotion.ThumbTrailDp
    val from by animateDpAsState(start, if (forward) trail else lead, label = "thumbStart")
    val to by animateDpAsState(start + width, if (forward) lead else trail, label = "thumbEnd")
    return from to (to - from).coerceAtLeast(0.dp)
}

/** A short side-to-side shake each time [trigger] rises above zero: something here needs fixing. */
@Composable
fun Modifier.shakeOn(trigger: Int): Modifier {
    if (MoneyTheme.reducedMotion) return this
    val x = remember { Animatable(0f) }
    LaunchedEffect(trigger) {
        if (trigger > 0) {
            x.animateTo(
                0f,
                keyframes {
                    durationMillis = 380
                    -9f at 50
                    8f at 120
                    -6f at 190
                    4f at 260
                    -2f at 320
                },
            )
        }
    }
    return graphicsLayer { translationX = x.value.dp.toPx() }
}
