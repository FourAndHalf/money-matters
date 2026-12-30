package com.moneymatters.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlin.math.ceil

enum class WeekMark { Paid, Due, Ahead }

private const val WEEKS_PER_ROW = 13

/** Every week of something paid weekly, a quarter to a row: filled once paid, outlined in red while due, faint until its day. */
@Composable
fun WeekGrid(weeks: List<WeekMark>, description: String, modifier: Modifier = Modifier) {
    val c = MoneyTheme.colors
    val rows = ceil(weeks.size / WEEKS_PER_ROW.toFloat()).toInt().coerceAtLeast(1)
    val arrive by rememberReveal(durationMillis = 900)
    Canvas(modifier.fillMaxWidth().height((18.dp + 4.dp) * rows - 4.dp).semantics { contentDescription = description }) {
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (WEEKS_PER_ROW - 1)) / WEEKS_PER_ROW
        val h = 18.dp.toPx()
        val radius = CornerRadius(4.dp.toPx())
        weeks.forEachIndexed { i, mark ->
            val p = staggered(arrive, i, weeks.size)
            val at = Offset((i % WEEKS_PER_ROW) * (w + gap) + w * (1 - p) / 2, (i / WEEKS_PER_ROW) * (h + gap) + h * (1 - p) / 2)
            val box = Size(w * p, h * p)
            when (mark) {
                WeekMark.Paid -> drawRoundRect(c.anchor, at, box, radius)
                WeekMark.Ahead -> drawRoundRect(c.surfaceHigh, at, box, radius)
                WeekMark.Due -> {
                    val line = 1.5.dp.toPx()
                    if (p > 0.2f) drawRoundRect(c.negative, at + Offset(line / 2, line / 2), Size(box.width - line, box.height - line), radius, style = Stroke(line))
                }
            }
        }
    }
}
