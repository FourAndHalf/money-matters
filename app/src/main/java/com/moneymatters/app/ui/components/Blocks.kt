package com.moneymatters.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlin.math.ceil

private const val PER_ROW = 10
private const val MAX_ROWS = 3

/** Rows needed for [blocks]: the plan's own, then one more for every ten past it. */
internal fun blockRows(blocks: Float): Int = ceil(blocks / PER_ROW - 0.0001f).toInt().coerceIn(1, MAX_ROWS)

/**
 * Money put away, as blocks: ten make the plan, and what goes past it stacks above the plan's line in champagne.
 * [blocks] is how many are filled, the last one in part. [trying] shows where it would get to, as outlines to be filled in.
 * They drop in one after another the first time they are seen; after that a change pours in. Reaching the plan while it is
 * on screen is felt, and light passes over the row once.
 */
@Composable
fun BlockStack(blocks: Float, description: String, modifier: Modifier = Modifier, trying: Float = blocks, rowHeight: Dp = 26.dp) {
    val c = MoneyTheme.colors
    val reduced = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()
    val most = (PER_ROW * MAX_ROWS).toFloat()
    val filled by animateFloatAsState(blocks.coerceIn(0f, most), if (reduced) snap() else MoneyTheme.motion.fluid, label = "blocks")
    val outlined by animateFloatAsState(trying.coerceIn(0f, most), if (reduced) snap() else MoneyTheme.motion.momentum, label = "tryingBlocks")
    val rows = blockRows(maxOf(blocks, trying))
    val height by animateFloatAsState(rows.toFloat(), if (reduced) snap() else MoneyTheme.motion.momentum, label = "blockRows")
    val drop by rememberReveal(durationMillis = 900)
    val met = blocks >= PER_ROW
    val sheen by rememberReveal(key = met, durationMillis = 1_300)
    var wasMet by remember { mutableStateOf(met) }
    LaunchedEffect(met) {
        if (met && !wasMet) haptics.confirm()
        wasMet = met
    }
    val gap = 4.dp
    Canvas(modifier.fillMaxWidth().height((rowHeight + gap) * height + 6.dp).semantics { contentDescription = description }) {
        val g = gap.toPx()
        val w = (size.width - g * (PER_ROW - 1)) / PER_ROW
        val h = rowHeight.toPx()
        val radius = CornerRadius(5.dp.toPx())
        fun corner(i: Int) = Offset((i % PER_ROW) * (w + g), size.height - h - (i / PER_ROW) * (h + g + 3.dp.toPx()))
        val count = rows * PER_ROW
        for (i in 0 until count) {
            val isPlan = i < PER_ROW
            val at = corner(i)
            val part = (filled - i).coerceIn(0f, 1f)
            if (isPlan && part < 1f) drawRoundRect(c.surfaceHigh, at, Size(w, h), radius)
            val wanted = (outlined - i).coerceIn(0f, 1f)
            if (wanted > part) {
                drawRoundRect((if (isPlan) c.anchor else c.champagne).copy(alpha = 0.55f * wanted), at, Size(w, h), radius, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            }
            if (part <= 0f) continue
            val arrived = staggered(drop, i, ceil(filled).toInt().coerceAtLeast(1))
            val y = at.y - (1f - arrived) * 16.dp.toPx()
            val shape = Path().apply { addRoundRect(RoundRect(Rect(Offset(at.x, y), Size(w, h)), radius)) }
            clipPath(shape) { drawRect((if (isPlan) c.anchor else c.champagne).copy(alpha = arrived), Offset(at.x, y + h * (1f - part)), Size(w, h * part)) }
            if (met && sheen < 1f) {
                val x = size.width * (sheen * 1.4f - 0.2f)
                val band = 46.dp.toPx()
                clipPath(shape) { drawRect(Brush.horizontalGradient(listOf(Color.Transparent, c.onAnchor.copy(alpha = 0.45f), Color.Transparent), x - band, x + band), Offset(at.x, y), Size(w, h)) }
            }
        }
        if (rows > 1) {
            val y = size.height - h - g / 2 - 1.5.dp.toPx()
            drawLine(c.muted.copy(alpha = 0.6f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
        }
    }
}

/** One column of a [Skyline]: how tall it is and where its plan was, in the same unit. */
@Immutable
data class SkylineBar(val label: String, val value: Float, val plan: Float)

/**
 * Months side by side. Each is ink up to its plan and champagne above it; one that fell short stays grey. A tick marks each
 * month's own plan, so a plan that changed is seen for what it was.
 */
@Composable
fun Skyline(bars: List<SkylineBar>, description: String, modifier: Modifier = Modifier) {
    val c = MoneyTheme.colors
    val grow by rememberReveal(durationMillis = 1_000)
    Column(modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            if (bars.isEmpty()) return@Canvas
            val top = bars.maxOf { maxOf(it.value, it.plan) }.takeIf { it > 0f } ?: 1f
            val slot = size.width / bars.size
            val w = minOf(slot - 6.dp.toPx(), 22.dp.toPx())
            val radius = CornerRadius(4.dp.toPx())
            bars.forEachIndexed { i, b ->
                val x = slot * i + (slot - w) / 2
                val p = staggered(grow, i, bars.size)
                val h = size.height * (b.value / top) * p
                val plan = size.height * (b.plan / top)
                val met = b.plan > 0f && b.value >= b.plan
                if (h > 0f) {
                    clipPath(Path().apply { addRoundRect(RoundRect(Rect(x, size.height - h, x + w, size.height), radius)) }) {
                        drawRect(if (met) c.anchor else c.barIdle, Offset(x, size.height - h), Size(w, h))
                        if (met && h > plan) drawRect(c.champagne, Offset(x, size.height - h), Size(w, h - plan - 1.dp.toPx()))
                    }
                } else {
                    drawRoundRect(c.barIdle, Offset(x, size.height - 2.dp.toPx()), Size(w, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
                }
                if (b.plan > 0f && !met) drawLine(c.muted, Offset(x - 2.dp.toPx(), size.height - plan), Offset(x + w + 2.dp.toPx(), size.height - plan), 1.dp.toPx())
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.SpaceBetween) {
            bars.forEachIndexed { i, b ->
                Text(b.label, style = MoneyTheme.type.bodySm, color = if (i == bars.lastIndex) c.ink else c.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
    }
}
