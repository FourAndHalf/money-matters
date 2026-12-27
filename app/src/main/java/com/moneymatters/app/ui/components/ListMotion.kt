package com.moneymatters.app.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlin.math.ceil
import kotlinx.coroutines.launch

/** Unfolds while [value] is there. It keeps the last one while folding away, so it closes with its content still in it. */
@Composable
fun <T : Any> UnfoldWith(value: T?, content: @Composable ColumnScope.(T) -> Unit) {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    CollapsibleBody(value != null) {
        @Suppress("UNCHECKED_CAST")
        (last[0] as T?)?.let { content(it) }
    }
}

/** What a toggle shows: the new side comes in from where it sits on the toggle, and the old one leaves the other way. */
@Composable
fun rememberSlideAcross(): (forward: Boolean) -> ContentTransform {
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    return remember(motion, reducedMotion) {
        { forward ->
            if (reducedMotion) {
                fadeIn(motion.reducedFade) togetherWith fadeOut(motion.reducedFade)
            } else {
                val way = if (forward) 1 else -1
                ContentTransform(
                    targetContentEnter = fadeIn(motion.mediumFade) + slideInHorizontally(motion.snappyIntOffset) { way * (it * 0.12f).toInt() },
                    initialContentExit = fadeOut(motion.fastFade) + slideOutHorizontally(motion.snappyIntOffset) { -way * (it * 0.12f).toInt() },
                    sizeTransform = SizeTransform(clip = false) { _, _ -> motion.fluidIntSize },
                )
            }
        }
    }
}

/** Keeps what [rememberSlideAcross] slides from being drawn over what follows it while the height changes. It may still leave sideways. */
fun Modifier.clipHeight(): Modifier = drawWithContent {
    clipRect(left = -size.width, right = 2 * size.width) { this@drawWithContent.drawContent() }
}

/** Turns for as long as [active], then finishes the turn it is on instead of stopping askew. */
@Composable
fun Modifier.spinWhile(active: Boolean): Modifier {
    if (MoneyTheme.reducedMotion) return this
    val angle = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            var last = withInfiniteAnimationFrameMillis { it }
            while (true) {
                val now = withInfiniteAnimationFrameMillis { it }
                angle.snapTo(angle.value + (now - last) * 360f / SPIN_MS)
                last = now
            }
        } else if (angle.value % 360f != 0f) {
            angle.animateTo(ceil(angle.value / 360f) * 360f, MoneyMotion.Snappy)
            angle.snapTo(0f)
        }
    }
    return graphicsLayer { rotationZ = angle.value }
}

private const val SPIN_MS = 900f

/** Grows and shrinks to fit what is inside, instead of jumping. Nothing moves the first time it is laid out. */
@Composable
fun Modifier.easeSize(): Modifier = if (MoneyTheme.reducedMotion) this else animateContentSize(MoneyTheme.motion.snappyIntSize)

/** Springs up to size. [enabled] is read once, when this first appears: leave it off for what a page opens with. */
@Composable
fun Modifier.popIn(enabled: Boolean): Modifier {
    val reducedMotion = MoneyTheme.reducedMotion
    val size = remember { Animatable(if (enabled && !reducedMotion) 0.6f else 1f) }
    val spring = MoneyTheme.motion.momentum
    LaunchedEffect(Unit) { size.animateTo(1f, spring) }
    return graphicsLayer {
        scaleX = size.value
        scaleY = size.value
        alpha = ((size.value - 0.6f) / 0.4f).coerceIn(0f, 1f)
    }
}

/** False while the caller is first being put on the page, true for whatever turns up in it later. */
@Composable
fun rememberSettled(): Boolean {
    val settled = remember { booleanArrayOf(false) }
    val was = settled[0]
    LaunchedEffect(Unit) { settled[0] = true }
    return was
}

/** Dips and settles again whenever [key] changes, for a list too long to move row by row (a filter, say). */
@Composable
fun Modifier.refreshOn(key: Any?): Modifier {
    if (MoneyTheme.reducedMotion) return this
    val seen = remember { booleanArrayOf(false) }
    // Starts dipped in the very frame the new content arrives in, so that never flashes at full strength first.
    val shown = remember(key) { Animatable(if (seen[0]) 0f else 1f).also { seen[0] = true } }
    LaunchedEffect(shown) { shown.animateTo(1f, tween(320, easing = MoneyMotion.Decelerate)) }
    return graphicsLayer {
        alpha = 0.25f + 0.75f * shown.value
        translationY = (1f - shown.value) * 10.dp.toPx()
    }
}

/** [now] with the rows of [before] that have gone put back where they were, right after the row they used to follow. */
internal fun <K> withLeaving(before: List<K>, now: List<K>): List<K> {
    val result = now.toMutableList()
    val current = now.toSet()
    before.forEachIndexed { i, k ->
        if (k !in current) result.add(if (i == 0) 0 else result.indexOf(before[i - 1]) + 1, k)
    }
    return result
}

private class AnimatedRow<T>(var item: T, val isNew: Boolean) {
    val visible = MutableTransitionState(!isNew)

    // Where the row was last put, and how far from its place it is still drawn while it slides there.
    var y = Float.NaN
    var offset by mutableFloatStateOf(0f)
}

/** Slides a row to its new place when the list is put in another order. Set before the frame is drawn, so nothing flashes. */
@Composable
private fun Modifier.slideToPlace(row: AnimatedRow<*>, order: Int): Modifier {
    val spring = MoneyTheme.motion.fluid
    val reducedMotion = MoneyTheme.reducedMotion
    val scope = rememberCoroutineScope()
    val seen = remember { intArrayOf(order) }
    return onPlaced { place ->
        val y = place.positionInParent().y
        if (seen[0] != order && !row.y.isNaN() && !reducedMotion) {
            row.offset += row.y - y
            scope.launch { animate(row.offset, 0f, animationSpec = spring) { value, _ -> row.offset = value } }
        }
        seen[0] = order
        row.y = y
    }.graphicsLayer { translationY = row.offset }
}

/**
 * A short list inside a module whose rows fold away when they go and unfold when they come, so a change is seen and not
 * just found. A row that comes later is tinted for a moment: that is how you follow one from the group it left.
 * One whose place changes, after a rename say, slides to it. Rows already there when the list is first shown don't move. [row] gets whether a divider belongs under it.
 */
@Composable
fun <T : Any> AnimatedRows(items: List<T>, key: (T) -> Any, tint: Boolean = true, row: @Composable (item: T, divider: Boolean) -> Unit) {
    val rows = remember { LinkedHashMap<Any, AnimatedRow<T>>() }
    val order = remember { mutableListOf<Any>() }
    val settled = rememberSettled()
    // Bumped once a leaving row has folded, to let go of it.
    var gone by remember { mutableIntStateOf(0) }
    // Counts the times the rows that stay were put in another order.
    val shuffles = remember { intArrayOf(0) }
    val keys = items.map(key)
    val shown = remember(items, gone) {
        items.forEachIndexed { i, item ->
            val known = rows[keys[i]]
            if (known == null) rows[keys[i]] = AnimatedRow(item, isNew = settled) else known.item = item
        }
        val current = keys.toSet()
        rows.entries.removeAll { (k, r) -> k !in current && !r.visible.targetState && r.visible.isIdle && !r.visible.currentState }
        if (order.filter { it in current } != keys.filter { it in order }) shuffles[0]++
        val merged = withLeaving(order.filter { it in rows }, keys)
        order.clear()
        order.addAll(merged)
        rows.forEach { (k, r) -> r.visible.targetState = k in current }
        merged
    }
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    Column {
        shown.forEach { k ->
            key(k) {
                val state = rows.getValue(k)
                Box(Modifier.slideToPlace(state, shuffles[0]).then(if (state.isNew && tint) Modifier.arrivalTint() else Modifier)) {
                    // Named in full: inside a Column the short name is the ColumnScope one.
                    androidx.compose.animation.AnimatedVisibility(
                        state.visible,
                        enter = if (reducedMotion) fadeIn(motion.reducedFade) else expandVertically(motion.fluidIntSize, expandFrom = Alignment.Top) + fadeIn(motion.mediumFade),
                        exit = if (reducedMotion) fadeOut(motion.reducedFade) else shrinkVertically(motion.fluidIntSize, shrinkTowards = Alignment.Top) + fadeOut(motion.fastFade),
                        label = "row",
                    ) {
                        row(state.item, k != keys.lastOrNull())
                    }
                }
                val left = !state.visible.targetState && state.visible.isIdle && !state.visible.currentState
                LaunchedEffect(left) { if (left) gone++ }
            }
        }
    }
}

/** A wash of ink that fades out, a little wider than the row so it reads as a highlight and not a box. */
@Composable
private fun Modifier.arrivalTint(): Modifier {
    val ink = MoneyTheme.colors.ink
    val strength = remember { Animatable(1f) }
    LaunchedEffect(Unit) { strength.animateTo(0f, tween(900, delayMillis = 350, easing = MoneyMotion.Decelerate)) }
    return drawBehind {
        if (strength.value == 0f) return@drawBehind
        val spill = 10.dp.toPx()
        drawRoundRect(ink, Offset(-spill, 0f), Size(size.width + 2 * spill, size.height), CornerRadius(12.dp.toPx()), alpha = 0.08f * strength.value)
    }
}
