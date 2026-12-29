package com.moneymatters.app.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.budget.FourNumber
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.feature.budgets.NumbersState
import com.moneymatters.app.feature.budgets.PayBar
import com.moneymatters.app.feature.accounts.AccountStack
import com.moneymatters.app.feature.accounts.AccountSummary
import com.moneymatters.app.feature.transactions.SummaryRow
import com.moneymatters.app.feature.transactions.TransactionSummary
import com.moneymatters.app.ui.components.AccountRow
import com.moneymatters.app.ui.components.BarSegment
import com.moneymatters.app.ui.components.CircleIconButton
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.MoneyText
import com.moneymatters.app.ui.components.NavRow
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.RowDivider
import com.moneymatters.app.ui.components.SegmentBar
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.TabHeader
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.components.riseIn
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlin.math.abs


/** Simple Home (plan.html → P03, Phase 1): balances and the open period's totals, straight from the ledger. */
@Immutable
data class HomeState(
    val dateLabel: String,
    val netWorth: Paise,
    val assetsTotal: Paise,
    val liabilitiesTotal: Paise,
    /** e.g. "Since 1 Oct": the open period runs from the profile's month start day. */
    val periodLabel: String,
    val income: Paise,
    val spent: Paise,
    val accounts: List<AccountSummary>,
    val recent: List<TransactionSummary>,
    val draftCount: Int,
)

/** How many waiting items Home lists before folding the rest behind a "more" row. */
private const val ATTENTION_SHOWN = 3

/**
 * Home answers two questions: how is this month going, and does anything need me? The month leads, whatever is waiting
 * follows ([attention], absent when there is nothing), then the pinned cards and the latest entries. Everything else has
 * its own tab. The full dashboard ([DashboardScreen]: leeway, runway, goals) replaces it in Phase 3.
 */
@Composable
fun HomeScreen(
    state: HomeState,
    onOpenAccounts: () -> Unit,
    onOpenAccount: (accountId: String) -> Unit,
    onEditCard: (AccountSummary) -> Unit = {},
    onTogglePin: (AccountSummary) -> Unit = {},
    onOpenTransactions: () -> Unit,
    onOpenTransaction: (id: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(),
    attention: List<NeedsYouItem> = emptyList(),
    onAttention: (NeedsYouTarget) -> Unit = {},
    numbers: NumbersState? = null,
    onOpenNumbers: () -> Unit = {},
) {
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = status.calculateTopPadding() + contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
    ) {
        padded(margin, "header") {
            TabHeader("Home", Modifier.padding(start = 2.dp), eyebrow = state.dateLabel) {
                CircleIconButton(MoneyIcons.Settings, "Settings", onOpenSettings, size = 40.dp, iconSize = 18.dp)
            }
        }
        padded(margin, "month") { MonthModule(state, numbers, onOpenNumbers, onOpenAccounts) }
        if (attention.isNotEmpty()) padded(margin, "attention") { NeedsYouModule(attention, onAttention) }
        padded(margin, "accounts") {
            Column {
                ModuleHeader("Accounts", subtitle = if (state.accounts.isEmpty()) null else "Tap a card to open it", modifier = Modifier.riseIn().padding(start = 2.dp, top = 8.dp), action = { Pill("View all", onOpenAccounts) })
                if (state.accounts.isEmpty()) Module { EmptyLine("No pinned accounts. Pin one from its card in Accounts.") } else AccountStack(state.accounts, onOpenAccount, onEditCard = onEditCard, onTogglePin = onTogglePin, showPanel = false)
            }
        }
        padded(margin, "recent") {
            Module {
                ModuleHeader("Recent", action = { Pill("View all", onOpenTransactions) })
                state.recent.forEachIndexed { i, txn -> SummaryRow(txn, onOpenTransaction, divider = i < state.recent.lastIndex) }
                if (state.recent.isEmpty()) EmptyLine("No transactions yet. Tap + to add one.")
            }
        }
    }
}

/**
 * How the month is going. With pay to measure against it leads with what can still be spent freely, which is the one figure
 * to act on; before that it is what the month has cost. Net worth is one line here, because Accounts is where it is explained.
 */
@Composable
private fun MonthModule(state: HomeState, numbers: NumbersState?, onOpenNumbers: () -> Unit, onOpenAccounts: () -> Unit) {
    if (numbers != null && numbers.hasPay) return NumbersMonth(state, numbers, onOpenNumbers, onOpenAccounts)
    val c = MoneyTheme.colors
    val net = state.income - state.spent
    Module(shape = MoneyTheme.shapes.xl) {
        Text("Spent ${state.periodLabel.replaceFirstChar(Char::lowercase)}", style = MoneyTheme.type.bodySm, color = c.muted)
        MoneyText(state.spent, style = MoneyTheme.type.metricHero, showPaise = false, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
        // The part of the month's income already spent; full once spending has caught up with it.
        val used = if (state.income.value > 0) (state.spent.value.toFloat() / state.income.value).coerceIn(0f, 1f) else if (state.spent.value > 0) 1f else 0f
        SegmentBar(listOf(BarSegment(used, if (net.value < 0) c.negative else c.anchor)))
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Came in", style = MoneyTheme.type.bodySm, color = c.muted)
                MoneyText(state.income, MoneyTheme.type.metricTable, showPaise = false, color = c.positive)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (net.value >= 0) "Left" else "Over by", style = MoneyTheme.type.bodySm, color = c.muted)
                MoneyText(Paise(abs(net.value)), MoneyTheme.type.metricTable, showPaise = false, color = if (net.value >= 0) c.positive else c.negative)
            }
        }
        RowDivider()
        NavRow("Net worth", onOpenAccounts, divider = false) {
            MoneyText(state.netWorth, MoneyTheme.type.metricTable, showPaise = false)
        }
    }
}

@Composable
private fun NumbersMonth(state: HomeState, numbers: NumbersState, onOpenNumbers: () -> Unit, onOpenAccounts: () -> Unit) {
    val c = MoneyTheme.colors
    val m = numbers.current
    val left = m.left(FourNumber.GuiltFree)
    Module(shape = MoneyTheme.shapes.xl) {
        Text(if (left.value >= 0) "Guilt-free money left" else "Past your guilt-free money by", style = MoneyTheme.type.bodySm, color = c.muted)
        MoneyText(left.abs(), MoneyTheme.type.metricHero, showPaise = false, color = if (left.value >= 0) c.ink else c.negative, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
        PayBar(numbers)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Came in", style = MoneyTheme.type.bodySm, color = c.muted)
                MoneyText(state.income, MoneyTheme.type.metricTable, showPaise = false, color = c.positive)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Spent", style = MoneyTheme.type.bodySm, color = c.muted)
                MoneyText(state.spent, MoneyTheme.type.metricTable, showPaise = false)
            }
        }
        RowDivider()
        NavRow("Your four numbers", onOpenNumbers, subtitle = "${(m.savings + m.investments).formatInr()} put away this month")
        NavRow("Net worth", onOpenAccounts, divider = false) { MoneyText(state.netWorth, MoneyTheme.type.metricTable, showPaise = false) }
    }
}

@Composable
private fun NeedsYouModule(items: List<NeedsYouItem>, onAttention: (NeedsYouTarget) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    // Never fold a single row away: the row that says so takes the same space.
    val folds = !all && items.size > ATTENTION_SHOWN + 1
    val shown = if (folds) items.take(ATTENTION_SHOWN) else items
    Module {
        ModuleHeader("Needs you")
        shown.forEachIndexed { i, item ->
            NavRow(item.title, { onAttention(item.target) }, subtitle = item.detail, divider = folds || i < shown.lastIndex) { StatusBadge(item.badge, item.tone) }
        }
        if (folds) Pill("${items.size - ATTENTION_SHOWN} more", { all = true }, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, style = MoneyTheme.type.bodyMd, color = MoneyTheme.colors.muted, modifier = Modifier.padding(vertical = 12.dp))
}

private fun LazyListScope.padded(margin: androidx.compose.ui.unit.Dp, key: String, content: @Composable () -> Unit) {
    // animateItem: "Needs you" slides in and out as things come up and are settled, and the rest makes room.
    item(key) { Column(Modifier.animateItem().padding(horizontal = margin)) { content() } }
}
