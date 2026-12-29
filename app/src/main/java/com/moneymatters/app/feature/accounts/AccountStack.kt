package com.moneymatters.app.feature.accounts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.feature.books.label
import com.moneymatters.app.feature.books.ordinal
import com.moneymatters.app.ui.components.AccountCardFace
import com.moneymatters.app.ui.components.CardFinish
import com.moneymatters.app.ui.components.CardStack
import com.moneymatters.app.ui.components.Gauge
import com.moneymatters.app.ui.components.KeyValueRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.StackDots
import com.moneymatters.app.ui.components.riseIn
import com.moneymatters.app.ui.theme.MoneyMotion
import com.moneymatters.app.ui.theme.MoneyTheme

internal fun AccountKind.finish() = when (this) {
    AccountKind.Bank -> CardFinish.Graphite
    AccountKind.Cash -> CardFinish.Champagne
    AccountKind.CreditCard -> CardFinish.Pearl
    AccountKind.Loan -> CardFinish.Smoke
    AccountKind.FixedDeposit, AccountKind.Investment, AccountKind.Broker, AccountKind.Kuri -> CardFinish.Silver
}

/** Bank and card faces carry a chip; the rest a small glyph for what they hold. */
internal fun AccountKind.glyph(): String? = when (this) {
    AccountKind.Bank, AccountKind.CreditCard -> null
    AccountKind.Cash -> "₹"
    AccountKind.Loan -> "%"
    AccountKind.FixedDeposit -> "◈"
    AccountKind.Investment, AccountKind.Broker -> "↗"
    AccountKind.Kuri -> "↻"
}

/** The accounts you pay with get a card, stacked in this order. Deposits, investments and loans are rows in their group. */
private val STACK_ORDER = listOf(AccountKind.Bank, AccountKind.Cash, AccountKind.CreditCard)

internal val AccountKind.hasCard: Boolean get() = this in STACK_ORDER

/** The accounts that have a card, by kind in [STACK_ORDER]; the sort is stable, so the caller's order holds within a kind. */
internal fun List<AccountSummary>.inStackOrder(): List<AccountSummary> = filter { it.kind.hasCard }.sortedBy { STACK_ORDER.indexOf(it.kind) }

private fun AccountSummary.amountLabel() = when {
    isLiability -> "Owed"
    kind == AccountKind.FixedDeposit -> "Value"
    kind == AccountKind.Investment -> "Market value"
    else -> "Balance"
}

/** Share of the limit in use, 0 to 1; null for anything but a card with a limit. */
internal fun AccountSummary.utilisation(): Float? = cardLimit?.takeIf { it.value > 0 }?.let { (balance.value.toFloat() / it.value).coerceIn(0f, 1f) }

/**
 * The account stack, for the kinds that have a card ([hasCard]): swipe, tap the peeking edge or use the dots to bring another
 * account to the front, and tap the card itself to open its ledger. A credit card has more to say than its face can hold
 * (what is available, the statement day), so with [showPanel] a panel under the stack says it. [onShown] fires with the account at the front.
 * A pin sits in each card's top-right corner when [onTogglePin] is given.
 */
@Composable
fun AccountStack(accountList: List<AccountSummary>, onOpenAccount: (accountId: String) -> Unit, modifier: Modifier = Modifier, onEditCard: (AccountSummary) -> Unit = {}, onShown: (AccountSummary) -> Unit = {}, onTogglePin: ((AccountSummary) -> Unit)? = null, showPanel: Boolean = true) {
    val accounts = remember(accountList) { accountList.inStackOrder() }
    if (accounts.isEmpty()) return
    val reducedMotion = MoneyTheme.reducedMotion
    var front by rememberSaveable { mutableIntStateOf(0) }
    val index = front.coerceIn(0, accounts.lastIndex)
    // Tells the caller which account is up front, so the list below can open the group it belongs to.
    LaunchedEffect(accounts[index].id) { onShown(accounts[index]) }
    Column(modifier.riseIn(asOne = true)) {
        CardStack(
            items = accounts,
            frontIndex = index,
            onFrontIndexChange = { front = it },
            cardLabel = { "${it.name}, ${it.amountLabel()} ${it.balance.formatInr()}" },
            cardHeight = 176.dp,
            onOpen = { onOpenAccount(it.id) },
        ) { account ->
            val util = account.utilisation()
            AccountCardFace(
                finish = account.kind.finish(),
                typeLabel = account.kind.label(),
                name = account.name,
                amountLabel = account.amountLabel(),
                amount = account.balance,
                footLeft = account.cardLimit?.let { "Limit ${it.formatInr()}" } ?: if (account.entryCount == 0) "No entries yet" else "${account.entryCount} ${if (account.entryCount == 1) "entry" else "entries"}",
                footRight = util?.let { "${(it * 100).toInt()}% used" } ?: "",
                glyph = account.kind.glyph(),
                pinned = account.isPinned,
                onTogglePin = onTogglePin?.let { toggle -> { toggle(account) } },
            )
        }
        if (accounts.size > 1) {
            StackDots(
                count = accounts.size,
                selected = index,
                onSelect = { front = it },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 10.dp),
            )
        }
        val shown = accounts[index].takeIf { showPanel && it.kind == AccountKind.CreditCard }
        // Kept while the panel folds away, so it closes with its card still in it.
        var card by remember { mutableStateOf(shown) }
        if (shown != null) card = shown
        AnimatedVisibility(
            visible = shown != null,
            enter = if (reducedMotion) fadeIn(MoneyMotion.reducedFade) else expandVertically(MoneyMotion.FluidIntSize) + fadeIn(MoneyMotion.mediumFade),
            exit = if (reducedMotion) fadeOut(MoneyMotion.reducedFade) else shrinkVertically(MoneyMotion.FluidIntSize) + fadeOut(MoneyMotion.fastFade),
            label = "cardPanel",
        ) {
            card?.let { Module(Modifier.padding(top = if (accounts.size > 1) 0.dp else 10.dp)) { CardPanel(it, onEditCard = { onEditCard(it) }) } }
        }
    }
}

/** What a credit card's face has no room for: how much of the limit is left, and when the statement comes. */
@Composable
private fun CardPanel(account: AccountSummary, onEditCard: () -> Unit) {
    val util = account.utilisation()
    ModuleHeader(account.name, subtitle = account.kind.label(), action = { Pill(if (account.cardLimit == null) "Add limit" else "Edit card", onEditCard) })
    if (util != null && account.cardLimit != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Gauge(util, "of ${account.cardLimit.formatInr()}")
            Column(Modifier.weight(1f)) {
                KeyValueRow("Available", (account.cardLimit - account.balance).coerceAtLeast(Paise.Zero).formatInr(), divider = account.statementDay != null)
                account.statementDay?.let { KeyValueRow("Statement", "${ordinal(it)} of the month", divider = false) }
            }
        }
    } else {
        Text("Add its limit to see how much is left.", style = MoneyTheme.type.bodyMd, color = MoneyTheme.colors.muted)
    }
}

private fun Paise.coerceAtLeast(min: Paise) = if (value < min.value) min else this
