package com.moneymatters.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TOAST_MS = 2_600L

/** One short confirmation at a time; the newest wins. */
@Stable
class ToastState {
    internal var message by mutableStateOf<ToastMessage?>(null)
        private set

    fun show(text: String) {
        message = ToastMessage(text)
    }

    internal fun clear(shown: ToastMessage) {
        if (message === shown) message = null
    }
}

/** Compared by identity, so saying the same thing twice shows it twice. */
internal class ToastMessage(val text: String)

/** Drops a confirmation in from the top with a check that draws itself. It leaves by itself, or swipe it up. */
@Composable
fun ToastHost(state: ToastState, modifier: Modifier = Modifier) {
    val message = state.message ?: return
    key(message) { Toast(message.text, onGone = { state.clear(message) }, modifier = modifier) }
}

@Composable
private fun Toast(text: String, onGone: () -> Unit, modifier: Modifier) {
    val c = MoneyTheme.colors
    val reducedMotion = MoneyTheme.reducedMotion
    val scope = rememberCoroutineScope()
    val shown = remember { Animatable(0f) }
    val check = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val pull = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }
    var expired by remember { mutableStateOf(false) }

    suspend fun leave() {
        shown.animateTo(0f, if (reducedMotion) MoneyMotion.reducedFade else MoneyMotion.Navigation)
        onGone()
    }
    LaunchedEffect(Unit) {
        launch { shown.animateTo(1f, if (reducedMotion) MoneyMotion.reducedFade else MoneyMotion.Bouncy) }
        launch { check.animateTo(1f, tween(320, delayMillis = 180, easing = MoneyMotion.Decelerate)) }
        delay(TOAST_MS)
        expired = true
    }
    // Never pulled out from under a finger.
    LaunchedEffect(expired, dragging) { if (expired && !dragging) leave() }

    Row(
        modifier
            .statusBarsPadding()
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .graphicsLayer {
                val t = shown.value
                alpha = t.coerceIn(0f, 1f)
                if (!reducedMotion) {
                    translationY = pull.value - (1f - t) * (size.height + 40.dp.toPx())
                    scaleX = 0.9f + 0.1f * t
                    scaleY = scaleX
                }
            }
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                dismiss { scope.launch { leave() }; true }
            }
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { dy ->
                    // Up follows the finger; down is resisted.
                    scope.launch { pull.snapTo((pull.value + if (pull.value + dy > 0) dy * 0.25f else dy).coerceAtMost(48f)) }
                },
                onDragStarted = { dragging = true },
                onDragStopped = { velocity ->
                    if (pull.value + velocity * 0.1f < -24f) {
                        leave()
                    } else {
                        dragging = false
                        pull.animateTo(0f, MoneyMotion.Bouncy, initialVelocity = velocity)
                    }
                },
            )
            .softShadow(MoneyTheme.shapes.full, strength = 3f)
            .clip(MoneyTheme.shapes.full)
            .background(c.anchor)
            .heightIn(min = 48.dp)
            .padding(start = 12.dp, end = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DrawnCheck({ check.value }, c.onAnchor)
        Text(text, style = MoneyTheme.type.labelRegular, color = c.onAnchor, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A ring and check mark drawn stroke by stroke as [progress] goes 0 → 1. */
@Composable
private fun DrawnCheck(progress: () -> Float, color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val t = progress()
        val stroke = 2.dp.toPx()
        drawCircle(color.copy(alpha = 0.16f * t))
        val a = Offset(size.width * 0.30f, size.height * 0.52f)
        val b = Offset(size.width * 0.44f, size.height * 0.66f)
        val d = Offset(size.width * 0.71f, size.height * 0.37f)
        val first = (t / 0.35f).coerceIn(0f, 1f)
        val second = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)
        if (first > 0f) drawLine(color, a, a + (b - a) * first, stroke, StrokeCap.Round)
        if (second > 0f) drawLine(color, b, b + (d - b) * second, stroke, StrokeCap.Round)
    }
}
