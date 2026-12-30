package com.moneymatters.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.core.money.formatInrCompact
import com.moneymatters.app.ui.theme.MoneyTheme

/**
 * Summary figures follow Settings → Display: `₹2.4L` when compact numbers are on and the amount is a lakh or more, else the
 * full Indian form. Exact records (ledgers, journals, reconciliation, reports, forms) use [formatInr] directly instead.
 */
@Composable
@ReadOnlyComposable
fun Paise.displayInr(signed: Boolean = false): String =
    if (MoneyTheme.compactNumbers) formatInrCompact(signed = signed) else formatInr(signed = signed)

/**
 * An amount in Indian format with the paise portion one tone lighter: `₹18,420`**`.00`**.
 * Its digits roll when the amount changes ([RollingText]).
 * Use for hero and card metrics; plain lists can use [formatInr] directly.
 * Pass `compact = false` where the exact figure matters (an entry, a ledger balance).
 */
@Composable
fun MoneyText(
    amount: Paise,
    style: TextStyle,
    modifier: Modifier = Modifier,
    showPaise: Boolean = true,
    color: Color = MoneyTheme.colors.ink,
    paiseColor: Color = MoneyTheme.colors.muted,
    compact: Boolean = MoneyTheme.compactNumbers,
) {
    val useCompact = compact && kotlin.math.abs(amount.value) >= 1_00_000_00L
    val full = if (useCompact) amount.formatInrCompact() else amount.formatInr(showPaise = showPaise)
    val text = if (!showPaise || useCompact) {
        buildAnnotatedString { append(full) }
    } else {
        val dot = full.lastIndexOf('.')
        buildAnnotatedString {
            append(full.substring(0, dot))
            withStyle(SpanStyle(color = paiseColor)) { append(full.substring(dot)) }
        }
    }
    RollingText(text, amount.value, style = style, color = color, modifier = modifier)
}
