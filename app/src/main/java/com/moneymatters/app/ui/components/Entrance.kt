package com.moneymatters.app.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlinx.coroutines.delay

/** How long after its first module a page still counts as opening. */
internal const val ENTRANCE_WINDOW_MS = 350L

/** Modules past this one are below the fold on a phone, so they are simply there. */
internal const val ENTRANCE_MAX = 9

private const val RISE_STEP_MS = 38
private const val RISE_MS = 460
private val RiseDistance = 22.dp
private val ShadowSpill = 48.dp

/**
 * Hands out places in a page's opening stagger, in composition order (top to bottom). It closes shortly after the
 * page opens, so a module scrolled into view later, or added by a tap, never makes anyone wait for it.
 */
class EntranceSequence internal constructor(
    private val enabled: Boolean,
    private val now: () -> Long = SystemClock::uptimeMillis,
) {
    private var openedAt = -1L
    private var next = 0

    /** The next place, or null when the caller should simply be there. */
    internal fun claim(): Int? {
        if (!enabled) return null
        val t = now()
        if (openedAt < 0) openedAt = t
        if (t - openedAt > ENTRANCE_WINDOW_MS || next >= ENTRANCE_MAX) return null
        return next++
    }
}

/** Null outside an [EntranceHost] (previews, a component on its own): nothing staggers there. */
val LocalEntrance = staticCompositionLocalOf<EntranceSequence?> { null }

/**
 * Gives one page its opening stagger. Every [Module] and [TabHeader] inside takes part without being told to.
 * It plays once: a page whose saved state is kept (a main tab) doesn't replay it when you come back.
 */
@Composable
fun EntranceHost(content: @Composable () -> Unit) {
    var played by rememberSaveable { mutableStateOf(false) }
    val sequence = remember { EntranceSequence(enabled = !played) }
    LaunchedEffect(Unit) {
        delay(ENTRANCE_WINDOW_MS)
        played = true
    }
    CompositionLocalProvider(LocalEntrance provides sequence, content = content)
}

/**
 * Fades in while rising [RiseDistance], in turn with the rest of the page. Tappable throughout.
 * [asOne] is for overlapping content such as a deck of cards: it fades as a single picture, so what lies behind
 * doesn't show through what lies in front. It costs an offscreen buffer, so flat modules leave it off.
 */
@Composable
fun Modifier.riseIn(asOne: Boolean = false): Modifier {
    val sequence = LocalEntrance.current
    val reducedMotion = MoneyTheme.reducedMotion
    val place = remember { if (reducedMotion) null else sequence?.claim() } ?: return this
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        shown.animateTo(1f, tween(RISE_MS, delayMillis = place * RISE_STEP_MS, easing = MoneyMotion.Decelerate))
    }
    val whole = if (!asOne) Modifier else Modifier.drawWithContent {
        val t = shown.value
        if (t >= 1f) return@drawWithContent drawContent()
        val spill = ShadowSpill.toPx()
        drawContext.canvas.withSaveLayer(Rect(-spill, -spill, size.width + spill, size.height + spill), Paint().apply { alpha = t }) { drawContent() }
    }
    return graphicsLayer {
        val t = shown.value
        if (!asOne) alpha = t
        translationY = (1f - t) * RiseDistance.toPx()
        // Without an offscreen buffer the module's shadow isn't cut off at its bounds while it fades.
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }.then(whole)
}

private object Drawn : State<Float> {
    override val value = 1f
}

/**
 * 0 → 1 the first time a chart is seen, for drawing itself in; 1 from then on, also after scrolling away and back.
 * A new [key] (another price range, say) draws it again.
 */
@Composable
fun rememberReveal(key: Any? = Unit, durationMillis: Int = 800, easing: Easing = MoneyMotion.Decelerate): State<Float> {
    if (MoneyTheme.reducedMotion || LocalInspectionMode.current) return Drawn
    var played by rememberSaveable(key) { mutableStateOf(false) }
    val progress: Animatable<Float, AnimationVector1D> = remember(key) { Animatable(if (played) 1f else 0f) }
    LaunchedEffect(progress) {
        if (!played) {
            progress.animateTo(1f, tween(durationMillis, delayMillis = 90, easing = easing))
            played = true
        }
    }
    return progress.asState()
}

/** [progress] of item [index] of [count] when they start one after another, each taking [overlap] items' worth of time. */
internal fun staggered(progress: Float, index: Int, count: Int, overlap: Float = 6f): Float =
    ((progress * (count + overlap) - index) / overlap).coerceIn(0f, 1f)
