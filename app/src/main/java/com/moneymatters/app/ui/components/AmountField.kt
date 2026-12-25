package com.moneymatters.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.theme.MoneyTheme

/** Past this many characters the hero size no longer fits a phone, so the figure steps down. */
private const val HERO_CHARS = 14

/**
 * The amount, typed straight into the big figure: there is no second place that repeats it. Takes a plain number or a sum
 * (`120+45×2`), shows Indian commas as you type, and only while a sum is being typed says what it comes to.
 */
@Composable
fun AmountField(
    text: String,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Amount",
    focusRequester: FocusRequester = remember { FocusRequester() },
    onNext: () -> Unit = {},
) {
    val c = MoneyTheme.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    var focused by remember { mutableStateOf(false) }
    val style = if (text.length > HERO_CHARS) MoneyTheme.type.metricCard else MoneyTheme.type.metricHero
    // The whole width takes the tap, not just the digits.
    Column(
        modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, indication = null) {
            focusRequester.requestFocus()
            keyboard?.show()
        },
    ) {
        Text(label, style = MoneyTheme.type.labelRegular, color = c.muted)
        Row(Modifier.padding(top = 6.dp)) {
            Text("₹", style = style, color = if (text.isEmpty()) c.muted else c.ink)
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) Text("0", style = style, color = c.muted)
                BasicTextField(
                    value = text,
                    onValueChange = { typed -> onTextChange(typed.filter { it in AMOUNT_CHARS }) },
                    textStyle = style.copy(color = c.ink),
                    cursorBrush = SolidColor(c.anchor),
                    singleLine = true,
                    visualTransformation = IndianGrouping,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { onNext() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged {
                            // Leaving a sum turns it into its answer, so the figure on the page is always what will be saved.
                            val settled = amountWhileTyping(text)
                            if (focused && !it.isFocused && settled.value > 0) onTextChange(settled.asTyped())
                            focused = it.isFocused
                        }
                        .semantics { contentDescription = label },
                )
            }
        }
        val total = amountWhileTyping(text)
        if (text.any { it in OPERATOR_CHARS } && total.value > 0) {
            Text("= ${total.formatInr(showPaise = total.value % 100 != 0L)}", style = MoneyTheme.type.metricCard, color = c.muted, modifier = Modifier.padding(top = 4.dp))
        }
        // For keyboards whose number pad has no + − × ÷.
        AnimatedVisibility(
            visible = focused && text.isNotEmpty(),
            enter = if (reducedMotion) fadeIn(motion.reducedFade) else expandVertically(motion.fluidIntSize) + fadeIn(motion.mediumFade),
            exit = if (reducedMotion) fadeOut(motion.reducedFade) else shrinkVertically(motion.fluidIntSize) + fadeOut(motion.fastFade),
            label = "operators",
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("+", "−", "×", "÷").forEach { op ->
                    Pill(op, { onTextChange(withOperator(text, op)) }, modifier = Modifier.weight(1f), height = 36.dp)
                }
            }
        }
    }
}

private const val OPERATOR_CHARS = "+−×÷-*/xX"
private const val AMOUNT_CHARS = "0123456789.$OPERATOR_CHARS"

/** What [text] is worth right now. A sum cut short (`120+`) counts up to there; anything that isn't an amount is zero, so it can't be saved. */
fun amountWhileTyping(text: String): Paise =
    evaluateAmountExpression(text.trimEnd { it in OPERATOR_CHARS })?.takeIf { it.value > 0 } ?: Paise.Zero

/** [text] with [op] added, replacing an operator already waiting for its number; a sum can't start with one. */
fun withOperator(text: String, op: String): String = text.trimEnd { it in OPERATOR_CHARS }.let { if (it.isEmpty()) text else it + op }

/** [amount] the way it would be typed: `250`, `250.50`, and nothing for zero. */
fun Paise.asTyped(): String = when {
    value <= 0 -> ""
    value % 100 == 0L -> "${value / 100}"
    else -> "${value / 100}.${"${value % 100}".padStart(2, '0')}"
}

/** Shows `125000+4500` as `1,25,000+4,500` without the commas ever being part of the text. */
internal object IndianGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val shown = StringBuilder()
        val toShown = IntArray(raw.length + 1)
        val toRaw = mutableListOf<Int>()
        raw.forEachIndexed { i, ch ->
            toShown[i] = shown.length
            shown.append(ch); toRaw += i
            val start = raw.substring(0, i + 1).indexOfLast { !it.isDigit() } + 1
            val isFraction = start > 0 && raw[start - 1] == '.'
            if (ch.isDigit() && !isFraction) {
                val left = raw.drop(i + 1).takeWhile { it.isDigit() }.length
                if (left >= 3 && (left - 3) % 2 == 0) { shown.append(','); toRaw += i + 1 }
            }
        }
        toShown[raw.length] = shown.length
        toRaw += raw.length
        return TransformedText(
            AnnotatedString(shown.toString()),
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = toShown[offset.coerceIn(0, raw.length)]
                override fun transformedToOriginal(offset: Int) = toRaw[offset.coerceIn(0, toRaw.lastIndex)]
            },
        )
    }
}
