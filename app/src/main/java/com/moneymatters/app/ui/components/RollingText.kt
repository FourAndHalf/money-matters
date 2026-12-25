package com.moneymatters.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme

private const val COLUMN_MS = 440f
private const val COLUMN_STEP_MS = 32f

/**
 * For each character of [new], the index in [old] it replaces, counting from the right so units line up with units;
 * null where [old] had no such place.
 */
internal fun rollColumns(old: String?, new: String): List<Int?> {
    val shift = (old?.length ?: return List(new.length) { null }) - new.length
    return new.indices.map { i -> (i + shift).takeIf { it >= 0 } }
}

private class RollMemory {
    var layout: TextLayoutResult? = null
    var value: Long = 0
}

private class Roll(val from: TextLayoutResult?, val up: Boolean, val columns: List<Int?>, val changed: List<Boolean>, start: Float) {
    val progress = Animatable(start)
    val durationMs = COLUMN_MS + COLUMN_STEP_MS * (changed.count { it } - 1).coerceAtLeast(0)
}

/**
 * A figure whose digits roll like an odometer: up when [value] grows, down when it falls, and only the places that
 * changed. It never counts through amounts that aren't true; the text (and what TalkBack reads) is the real one at once.
 */
@Composable
fun RollingText(text: AnnotatedString, value: Long, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val still = MoneyTheme.reducedMotion || LocalInspectionMode.current
    // What has already been shown, so scrolling a card back into view doesn't roll it again.
    var settled by rememberSaveable { mutableStateOf<String?>(null) }
    val memory = remember { RollMemory() }
    val roll = remember(text.text) {
        val from = memory.layout
        val old = from?.layoutInput?.text?.text
        val columns = rollColumns(old, text.text)
        Roll(
            from = from,
            up = from == null || value >= memory.value,
            columns = columns,
            changed = columns.mapIndexed { i, j -> j == null || old?.get(j) != text.text[i] },
            start = if (still || (from == null && settled == text.text)) 1f else 0f,
        )
    }
    SideEffect { memory.value = value }
    LaunchedEffect(roll) {
        if (roll.progress.value < 1f) roll.progress.animateTo(1f, tween(roll.durationMs.toInt(), easing = LinearEasing))
        settled = text.text
    }
    Text(
        text,
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false,
        onTextLayout = { memory.layout = it },
        modifier = modifier.drawWithContent {
            val now = memory.layout
            val t = roll.progress.value
            if (t >= 1f || now == null || now.layoutInput.text.text != text.text) drawContent() else drawRoll(roll, now, t)
        },
    )
}

private fun ContentDrawScope.drawRoll(roll: Roll, now: TextLayoutResult, progress: Float) {
    val elapsed = progress * roll.durationMs
    val h = size.height
    val direction = if (roll.up) 1f else -1f
    var order = 0
    for (i in roll.columns.indices) {
        val box = now.getBoundingBox(i)
        if (!roll.changed[i]) {
            clipRect(box.left, 0f, box.right, h) { drawText(now) }
            continue
        }
        val local = ((elapsed - order++ * COLUMN_STEP_MS) / COLUMN_MS).coerceIn(0f, 1f)
        val e = MoneyMotion.Decelerate.transform(local)
        clipRect(box.left, 0f, box.right, h) {
            translate(top = (1f - e) * h * direction) { drawText(now) }
            val j = roll.columns[i]
            if (j != null && roll.from != null) {
                val was = roll.from.getBoundingBox(j)
                translate(left = box.left - was.left, top = -e * h * direction) {
                    // Only this column of the old figure, not its neighbours.
                    clipRect(was.left, 0f, was.right, h) { drawText(roll.from) }
                }
            }
        }
    }
}
