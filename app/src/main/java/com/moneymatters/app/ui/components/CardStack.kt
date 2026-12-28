package com.moneymatters.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationEndReason
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlin.math.abs
import kotlinx.coroutines.launch

private val PeekStep = 14.dp
private const val ScaleStep = 0.06f
private const val VisibleBehind = 2
private val SwipeThreshold = 70.dp

/**
 * Samsung Wallet–style deck (design/DESIGN.md → Account card stack).
 *
 * - Cards behind the front sit [PeekStep] higher and 6% smaller; at most two show.
 * - Swipe left brings the next card forward, right brings the previous one back.
 * - Tapping the peeking edge brings that card forward; arrow keys and TalkBack actions work too.
 * - The deck fans out of the front card when it first appears.
 * - The front card follows the finger with a slight rotation (dx / 22 degrees), turns away in depth while a
 *   band of light crosses it, and has interruptible
 *   momentum springs so cards can be caught mid-flight.
 */
@Composable
fun <T> CardStack(
    items: List<T>,
    frontIndex: Int,
    onFrontIndexChange: (Int) -> Unit,
    cardLabel: (T) -> String,
    modifier: Modifier = Modifier,
    cardHeight: Dp = 200.dp,
    onOpen: ((T) -> Unit)? = null,
    card: @Composable BoxScope.(T) -> Unit,
) {
    val n = items.size
    if (n == 0) return
    val density = LocalDensity.current
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    val scope = rememberCoroutineScope()
    val dragX = remember { Animatable(0f) }
    var widthPx by remember { mutableIntStateOf(0) }
    val front by rememberUpdatedState(frontIndex)
    val onChange by rememberUpdatedState(onFrontIndexChange)
    val openFront by rememberUpdatedState(onOpen?.let { open -> { open(items[frontIndex]) } })
    val fan by rememberReveal(durationMillis = 700)
    val headroom = PeekStep * VisibleBehind + 2.dp

    fun next(initialVelocity: Float = 0f) {
        if (n <= 1) {
            scope.launch {
                dragX.animateTo(0f, if (reducedMotion) snap() else motion.momentum, initialVelocity = initialVelocity)
            }
            return
        }
        scope.launch {
            if (reducedMotion || widthPx <= 0) {
                onChange((front + 1) % n)
                haptics.tick()
                dragX.snapTo(0f)
            } else {
                val result = dragX.animateTo(
                    targetValue = -widthPx * 1.15f,
                    animationSpec = motion.momentum,
                    initialVelocity = initialVelocity.coerceAtMost(0f),
                )
                if (result.endReason == AnimationEndReason.Finished) {
                    onChange((front + 1) % n)
                    haptics.tick()
                    dragX.snapTo(0f)
                }
            }
        }
    }

    fun prev(initialVelocity: Float = 0f) {
        if (n <= 1) {
            scope.launch {
                dragX.animateTo(0f, if (reducedMotion) snap() else motion.momentum, initialVelocity = initialVelocity)
            }
            return
        }
        scope.launch {
            onChange((front - 1 + n) % n)
            haptics.tick()
            if (reducedMotion || widthPx <= 0) {
                dragX.snapTo(0f)
            } else {
                dragX.snapTo(widthPx * 1.15f)
                dragX.animateTo(
                    targetValue = 0f,
                    animationSpec = motion.momentum,
                    initialVelocity = -abs(initialVelocity) * 0.35f,
                )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(cardHeight + headroom)
            .onSizeChanged { widthPx = it.width }
            .semantics {
                contentDescription = "Account cards, ${frontIndex + 1} of $n: ${cardLabel(items[frontIndex])}"
                customActions = listOf(
                    CustomAccessibilityAction("Next account") { next(); true },
                    CustomAccessibilityAction("Previous account") { prev(); true },
                )
                if (onOpen != null) onClick("Open") { onOpen(items[frontIndex]); true }
            }
            .focusable()
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionRight -> { next(); true }
                    Key.DirectionLeft -> { prev(); true }
                    Key.Enter -> openFront?.let { open -> open(); true } ?: false
                    else -> false
                }
            }
            .pointerInput(n) {
                // The strip above the front card belongs to the peeking card; the front card itself opens.
                detectTapGestures { if (it.y < headroom.toPx() && n > 1) next() else openFront?.invoke() }
            }
            .pointerInput(n) {
                val velocityTracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        scope.launch { dragX.stop() }
                    },
                    onDragEnd = {
                        val vx = velocityTracker.calculateVelocity().x
                        val dx = dragX.value
                        if (n <= 1) {
                            scope.launch {
                                dragX.animateTo(0f, if (reducedMotion) snap() else motion.momentum, initialVelocity = vx)
                            }
                            return@detectHorizontalDragGestures
                        }
                        val threshold = SwipeThreshold.toPx()
                        val projected = dx + vx * 0.15f
                        when {
                            projected < -threshold -> next(initialVelocity = vx)
                            projected > threshold -> prev(initialVelocity = vx)
                            else -> scope.launch {
                                dragX.animateTo(0f, if (reducedMotion) snap() else motion.momentum, initialVelocity = vx)
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            dragX.animateTo(0f, if (reducedMotion) snap() else motion.momentum)
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    val delta = if (n <= 1) {
                        val maxRubber = SwipeThreshold.toPx()
                        val resistance = 1f / (1f + abs(dragX.value) / maxRubber)
                        amount * 0.35f * resistance
                    } else {
                        amount
                    }
                    scope.launch { dragX.snapTo(dragX.value + delta) }
                }
            },
    ) {
        items.forEachIndexed { i, item ->
            val pos = (i - frontIndex + n) % n
            val offsetY by animateDpAsState(
                targetValue = -PeekStep * pos.coerceAtMost(VisibleBehind + 1),
                animationSpec = if (reducedMotion) snap() else motion.momentumDp,
                label = "y",
            )
            val scale by animateFloatAsState(
                targetValue = 1f - ScaleStep * pos.coerceAtMost(VisibleBehind + 1),
                animationSpec = if (reducedMotion) snap() else motion.momentum,
                label = "scale",
            )
            val alpha by animateFloatAsState(
                targetValue = if (pos > VisibleBehind) 0f else 1f,
                animationSpec = if (reducedMotion) snap() else motion.fluid,
                label = "alpha",
            )
            val shape = MoneyTheme.shapes.xl
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex((n - pos).toFloat())
                    .fillMaxWidth()
                    .height(cardHeight)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        translationY = with(density) { offsetY.toPx() } * fan
                        scaleX = 1f - (1f - scale) * fan
                        scaleY = scaleX
                        this.alpha = alpha
                        if (pos == 0) {
                            translationX = dragX.value
                            rotationZ = dragX.value / density.density / 22f
                            if (!reducedMotion && size.width > 0f) {
                                cameraDistance = 14f * density.density
                                rotationY = (dragX.value / size.width).coerceIn(-1f, 1f) * 16f
                            }
                        }
                    }
                    .dropShadow(shape, Shadow(radius = 30.dp, color = ShadowInk.copy(alpha = 0.16f), offset = DpOffset(0.dp, 12.dp)))
                    .clip(shape),
            ) {
                card(item)
                if (pos == 0 && !reducedMotion) {
                    Box(
                        Modifier.matchParentSize().drawBehind {
                            val swing = (dragX.value / size.width).coerceIn(-1f, 1f)
                            if (swing == 0f) return@drawBehind
                            val x = size.width * (0.5f - swing)
                            val light = Color.White.copy(alpha = (abs(swing) * 0.7f).coerceAtMost(0.28f))
                            drawRect(Brush.linearGradient(listOf(Color.Transparent, light, Color.Transparent), Offset(x - size.width * 0.3f, 0f), Offset(x + size.width * 0.3f, size.height)))
                        },
                    )
                }
                // Cards further back read slightly dimmer, like the physical deck.
                if (pos > 0) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.035f * pos)))
            }
        }
    }
}

/** Position dots under a [CardStack]; the active dot stretches into an 18dp pill. */
@Composable
fun StackDots(count: Int, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = MoneyTheme.colors
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val on = i == selected
            val w by animateDpAsState(
                targetValue = if (on) 18.dp else 6.dp,
                animationSpec = if (reducedMotion) snap() else motion.snappyDp,
                label = "dot",
            )
            val dotColor by animateColorAsState(
                targetValue = if (on) c.anchor else c.barIdle,
                animationSpec = if (reducedMotion) snap() else motion.snappyColor,
                label = "dotColor",
            )
            Box(
                Modifier
                    .width(w)
                    .height(18.dp)
                    .pointerInput(i, on) {
                        detectTapGestures {
                            if (!on) haptics.tick()
                            onSelect(i)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(dotColor),
                )
            }
        }
    }
}
