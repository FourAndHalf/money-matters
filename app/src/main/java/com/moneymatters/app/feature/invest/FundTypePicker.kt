package com.moneymatters.app.feature.invest

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.invest.FundClass
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.theme.MoneyTheme

/** What something held like a stock can be: a share (null), or an exchange-traded fund of one of these kinds. */
private val ETF_CLASSES = listOf(null, FundClass.Equity, FundClass.Gold, FundClass.Overseas, FundClass.Debt)

/** What a fund invests in, which decides how its gains are taxed. The line under the choices says what the chosen one covers. */
@Composable
internal fun FundTypePicker(selected: FundClass, onSelect: (FundClass) -> Unit, modifier: Modifier = Modifier) =
    TypePicker("Type", FundClass.entries, selected, onSelect, { it.label() }, { it.covers() }, modifier)

/** The same for a stock: a share, or an exchange-traded fund and what it holds. */
@Composable
internal fun EtfTypePicker(selected: FundClass?, onSelect: (FundClass?) -> Unit, modifier: Modifier = Modifier) = TypePicker(
    "Type", ETF_CLASSES, selected, onSelect, { if (it == null) "Share" else "${it.label()} ETF" },
    { it?.covers() ?: "One company's shares. An exchange-traded fund is recognised by its ISIN when prices download." }, modifier,
)

private fun FundClass.covers(): String = when (this) {
    FundClass.Equity -> "Mostly Indian shares, index funds included."
    FundClass.EquityHybrid -> "Hybrids that keep most of their money in Indian shares: aggressive hybrid, arbitrage, equity savings."
    FundClass.Hybrid -> "An even mix, or one that changes: balanced and multi-asset funds."
    FundClass.Debt -> "Mostly bonds and cash, conservative hybrids included."
    FundClass.Elss -> "Tax savers. Each instalment is locked for three years."
    FundClass.Gold -> "Gold and silver funds."
    FundClass.Overseas -> "Shares outside India, and funds that invest in funds abroad."
}

@Composable
private fun <T> TypePicker(title: String, options: List<T>, selected: T, onSelect: (T) -> Unit, label: (T) -> String, covers: (T) -> String, modifier: Modifier) {
    val motion = MoneyTheme.motion
    Column(modifier) {
        Text(title, style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted, modifier = Modifier.padding(bottom = 6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o -> Pill(label(o), { onSelect(o) }, style = if (selected == o) PillStyle.Primary else PillStyle.Secondary) }
        }
        AnimatedContent(selected, transitionSpec = { fadeIn(motion.mediumFade) togetherWith fadeOut(motion.fastFade) }, label = "typeCovers", modifier = Modifier.fillMaxWidth()) {
            Text(covers(it), style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
