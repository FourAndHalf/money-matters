package com.moneymatters.app.feature.invest

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.invest.Instrument
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.components.AmountWithBadge
import com.moneymatters.app.ui.components.CircleIconButton
import com.moneymatters.app.ui.components.CollapsibleBody
import com.moneymatters.app.ui.components.CollapsibleModuleHeader
import com.moneymatters.app.ui.components.GlyphChip
import com.moneymatters.app.ui.components.ListRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.MoneyText
import com.moneymatters.app.ui.components.NavRow
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.SegmentedControl
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.TabHeader
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.components.rememberSlideAcross
import com.moneymatters.app.ui.components.spinWhile
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyTheme

private val HOLDING_SECTIONS = listOf(Instrument.Stock to "Stocks", Instrument.MutualFund to "Mutual funds", Instrument.Bond to "Bonds")

/** Stands for "whichever section is first", until a header is tapped. */
private const val FIRST_SECTION = "\u0000first"

/**
 * Invest tab (P13): what the portfolio is worth and what it has made, overall or on the latest day, then everything held.
 * One switch in the summary decides which gain the whole page shows. A holding's price is only mentioned when it needs a look.
 */
@Composable
fun InvestScreen(
    state: InvestState,
    onOpenHolding: (holdingId: String) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    onAllot: (pendingId: String) -> Unit = {},
    onCancelOrder: (pendingId: String) -> Unit = {},
    onOpenDeposit: (accountId: String) -> Unit = {},
    onNewSip: () -> Unit = {},
    onOpenSip: (planId: String) -> Unit = {},
    onOpenPrices: () -> Unit = {},
    onOpenGains: () -> Unit = {},
    onOpenMarkets: () -> Unit = {},
    onNudgeTarget: (delta: Int) -> Unit = {},
    isRefreshing: Boolean = false,
    /** Downloads prices now; null hides the button. */
    onRefresh: (() -> Unit)? = null,
) {
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    // The sections that have a header, top to bottom. The first starts open and opening one closes the rest.
    val holdingTitles = HOLDING_SECTIONS.filter { (instrument, _) -> state.holdings.any { it.instrument == instrument } }.map { it.second }
    // What is waiting, then what you own, then how it is built up and spread. Pages to look things up in come last.
    val sections = listOfNotNull("in-transit".takeIf { state.pending.isNotEmpty() }) + holdingTitles + listOfNotNull(
        "deposits".takeIf { state.deposits.isNotEmpty() },
        "sips".takeIf { state.hasFunds || state.sips.isNotEmpty() },
        "ladder".takeIf { state.ladder.isNotEmpty() },
        "allocation".takeIf { state.analytics.allocation.isNotEmpty() },
    )
    var chosen by rememberSaveable { mutableStateOf<String?>(FIRST_SECTION) }
    val open = if (chosen == FIRST_SECTION) sections.firstOrNull() else chosen
    var byDay by rememberSaveable { mutableStateOf(false) }
    val showMove = byDay && state.move != null
    fun toggle(key: String) { chosen = if (open == key) null else key }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = status.calculateTopPadding() + contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
    ) {
        item("header") {
            TabHeader("Invest", Modifier.padding(horizontal = margin)) {
                if (onRefresh != null && state.holdings.isNotEmpty()) {
                    CircleIconButton(
                        MoneyIcons.Refresh, if (isRefreshing) "Updating prices" else "Update prices",
                        { if (!isRefreshing) onRefresh() }, iconModifier = Modifier.spinWhile(isRefreshing),
                    )
                }
            }
        }
        if (state.holdings.isEmpty() && state.pending.isEmpty() && state.deposits.isEmpty()) {
            item("empty") {
                Module(Modifier.padding(horizontal = margin)) {
                    ModuleHeader("Nothing invested yet", subtitle = "Tap + to add a stock, a mutual fund or a fixed deposit.")
                }
            }
        } else {
            if (state.holdings.isNotEmpty() || state.deposits.isNotEmpty()) item("summary") {
                SummaryModule(state, showMove, { byDay = it }, isRefreshing, onOpenPrices, Modifier.padding(horizontal = margin))
            }
            if (state.pending.isNotEmpty()) {
                item("in-transit") {
                    Module(Modifier.padding(horizontal = margin)) {
                        CollapsibleModuleHeader("In transit", open == "in-transit", { toggle("in-transit") }, subtitle = "Paid for, waiting for units to be allotted")
                        CollapsibleBody(open == "in-transit") {
                        state.pending.forEachIndexed { i, p ->
                            ListRow(
                                title = p.holdingName,
                                subtitle = "Ordered ${p.dateLabel}",
                                divider = i < state.pending.lastIndex,
                                trailing = {
                                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(p.amount.formatInr(), style = MoneyTheme.type.metricTable, color = MoneyTheme.colors.ink, softWrap = false)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Pill("Cancel", { onCancelOrder(p.id) }, height = 26.dp)
                                            Pill("Allot", { onAllot(p.id) }, style = PillStyle.Primary, height = 26.dp)
                                        }
                                    }
                                },
                            )
                        }
                        }
                    }
                }
            }
            HOLDING_SECTIONS.forEach { (instrument, title) ->
                val rows = state.holdings.filter { it.instrument == instrument }
                if (rows.isNotEmpty()) {
                    item(title) {
                        Module(Modifier.padding(horizontal = margin)) {
                            CollapsibleModuleHeader(
                                title, open == title, { toggle(title) }, subtitle = "${rows.size} ${if (rows.size == 1) "holding" else "holdings"}",
                                action = { SectionTotal(rows.sumOf { (it.marketValue ?: it.cost).value }) },
                            )
                            CollapsibleBody(open == title) {
                                rows.forEachIndexed { i, row -> HoldingListRow(row, showMove, divider = i < rows.lastIndex, onClick = { onOpenHolding(row.id) }) }
                            }
                        }
                    }
                }
            }
            if (state.deposits.isNotEmpty()) {
                item("deposits") {
                    Module(Modifier.padding(horizontal = margin)) {
                        CollapsibleModuleHeader("Fixed deposits", open == "deposits", { toggle("deposits") }, subtitle = "${state.deposits.size} ${if (state.deposits.size == 1) "deposit" else "deposits"}", action = { SectionTotal(state.deposits.sumOf { it.value.value }) })
                        CollapsibleBody(open == "deposits") {
                        state.deposits.forEachIndexed { i, d ->
                            ListRow(
                                title = d.name,
                                subtitle = d.subtitle,
                                divider = i < state.deposits.lastIndex,
                                modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Open ${d.name}") { onOpenDeposit(d.accountId) },
                                leading = { GlyphChip(text = "◈") },
                                trailing = { AmountWithBadge(d.value.formatInr()) { StatusBadge(d.badge.text, d.badge.tone) } },
                            )
                        }
                        }
                    }
                }
            }
            if (state.hasFunds || state.sips.isNotEmpty()) {
                item("sips") {
                    Module(Modifier.padding(horizontal = margin)) {
                        CollapsibleModuleHeader(
                            "SIPs", open == "sips", { toggle("sips") },
                            subtitle = if (state.sips.isEmpty()) "Monthly investments into a fund" else sipsSummary(state.sips),
                            action = { Pill("+ New", onNewSip, height = 28.dp) },
                        )
                        CollapsibleBody(open == "sips") {
                        state.sipCalendar?.let { SipCalendarBody(it, Modifier.padding(bottom = 12.dp)) }
                        state.sips.forEachIndexed { i, sip ->
                            ListRow(
                                title = sip.fundName,
                                subtitle = "${sip.amount.formatInr()} ${sip.scheduleLabel}" + (sip.nextLabel?.takeIf { !sip.ended }?.let { " · next $it" } ?: ""),
                                divider = i < state.sips.lastIndex,
                                modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Open ${sip.fundName} SIP") { onOpenSip(sip.planId) },
                                leading = { GlyphChip(text = "↻") },
                                trailing = {
                                    when {
                                        sip.ended -> StatusBadge("Ended", Tone.Neutral)
                                        sip.missedCount > 0 -> StatusBadge("${sip.missedCount} missed", Tone.Negative)
                                        sip.dueCount > 0 -> StatusBadge("${sip.dueCount} due", Tone.Warning)
                                        else -> StatusBadge("On track", Tone.Positive)
                                    }
                                },
                            )
                        }
                        }
                    }
                }
            }
            if (state.ladder.isNotEmpty()) item("ladder") { MaturityLadderModule(state.ladder, Modifier.padding(horizontal = margin), expanded = open == "ladder", onToggle = { toggle("ladder") }) }
            if (state.analytics.allocation.isNotEmpty()) {
                item("allocation") { AllocationModule(state.analytics, onNudgeTarget, onOpenHolding, Modifier.padding(horizontal = margin), expanded = open == "allocation", onToggle = { toggle("allocation") }) }
            }
        }
        item("more") {
            Module(Modifier.padding(horizontal = margin)) {
                if (state.holdings.isNotEmpty()) {
                    NavRow(
                        "Prices", onOpenPrices,
                        subtitle = state.prices.sources.filter { it.tone != Tone.Neutral }.joinToString(" · ") { "${it.name} ${it.headline}" }.ifEmpty { "Not downloaded yet" },
                    ) {
                        if (state.prices.attentionCount > 0) StatusBadge("${state.prices.attentionCount} to review", Tone.Warning) else StatusBadge("All set", Tone.Positive)
                    }
                }
                val realised = state.gainsByYear.firstOrNull()?.let { "${it.label}: ${it.total.formatInr()} realised" }
                val taxFree = state.harvest?.let { "${it.suggested.formatInr()} more can be booked tax-free" }
                if (realised != null || taxFree != null) NavRow("Capital gains & tax", onOpenGains, subtitle = listOfNotNull(realised, taxFree).joinToString(" · "))
                NavRow("Markets", onOpenMarkets, subtitle = "Watchlist, screener, market mood and price alerts", divider = false)
            }
        }
    }
}

/** What a folded section is worth, so the page reads without opening it. */
@Composable
private fun SectionTotal(paise: Long) = Text(Paise(paise).formatInr(), style = MoneyTheme.type.metricTable, color = MoneyTheme.colors.ink, softWrap = false)

/** `3 SIPs · 1 missed`: what needs doing shows even while the section is folded. */
private fun sipsSummary(sips: List<SipRow>): String {
    val live = sips.filterNot { it.ended }
    val missed = live.sumOf { it.missedCount }
    val due = live.sumOf { it.dueCount }
    return listOfNotNull(
        "${sips.size} ${if (sips.size == 1) "SIP" else "SIPs"}",
        "$missed missed".takeIf { missed > 0 }, "$due due".takeIf { due > 0 },
    ).joinToString(" · ")
}

@Composable
private fun SummaryModule(state: InvestState, showMove: Boolean, onShowMove: (Boolean) -> Unit, isRefreshing: Boolean, onOpenPrices: () -> Unit, modifier: Modifier = Modifier) {
    val c = MoneyTheme.colors
    val slide = rememberSlideAcross()
    Module(modifier, shape = MoneyTheme.shapes.xl) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Portfolio value", style = MoneyTheme.type.bodySm, color = c.muted)
            Freshness(state, isRefreshing, onOpenPrices)
        }
        MoneyText(state.value, style = MoneyTheme.type.metricHero, showPaise = false, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
        AnimatedContent(showMove, transitionSpec = { slide(targetState) }, label = "summaryGain") { day ->
            if (day) GainLine(state.move?.amount, state.move?.percent) else GainLine(state.gain, state.gainPercent)
        }
        state.move?.let { move ->
            SegmentedControl(
                listOf(false, true), showMove, onShowMove, { if (it) move.label else "Overall" },
                Modifier.padding(top = 12.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Invested", style = MoneyTheme.type.bodySm, color = c.muted)
                Text(state.cost.formatInr(), style = MoneyTheme.type.metricTable, color = c.ink, softWrap = false)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("XIRR", style = MoneyTheme.type.bodySm, color = c.muted)
                Text(state.xirr?.let(::formatPercent) ?: "—", style = MoneyTheme.type.metricTable, color = c.ink)
            }
        }
        if (state.unpricedCount > 0) {
            StatusBadge(
                "${state.unpricedCount} without a price, counted at cost",
                Tone.Warning,
                modifier = Modifier.padding(top = 12.dp),
                height = 24.dp,
            )
        }
    }
}

/** How old the value beside it is: the day of the newest price, that prices are on their way, or that the last try failed. Opens Prices. */
@Composable
private fun Freshness(state: InvestState, isRefreshing: Boolean, onOpenPrices: () -> Unit) {
    val c = MoneyTheme.colors
    val motion = MoneyTheme.motion
    val failing = state.prices.isFailing
    val text = when {
        isRefreshing -> "Updating prices…"
        failing -> "⚠ Last update failed"
        else -> state.pricesAsOf?.let { "Prices of $it" } ?: return
    }
    AnimatedContent(text, transitionSpec = { fadeIn(motion.mediumFade) togetherWith fadeOut(motion.fastFade) }, contentAlignment = Alignment.CenterEnd, label = "freshness") {
        Text(
            it, style = MoneyTheme.type.bodySm, color = if (failing && !isRefreshing) c.warning else c.muted, softWrap = false,
            modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Open prices", onClick = onOpenPrices),
        )
    }
}

/** `▲ ₹12,000 (+8.40%)` in the positive tone, `▼` in the negative one; the glyph carries the meaning too. */
@Composable
internal fun GainLine(gain: Paise?, percent: Double?, modifier: Modifier = Modifier) {
    val c = MoneyTheme.colors
    if (gain == null) {
        Text("Add a price to see gain", style = MoneyTheme.type.bodySm, color = c.muted, modifier = modifier)
        return
    }
    val up = gain.value >= 0
    val text = "${if (up) "▲" else "▼"} ${Paise(kotlin.math.abs(gain.value)).formatInr()}" + (percent?.let { " (${formatPercent(it)})" } ?: "")
    Text(text, style = MoneyTheme.type.metricTable, color = if (up) c.positive else c.negative, modifier = modifier)
}

@Composable
private fun HoldingListRow(row: HoldingRow, showMove: Boolean, divider: Boolean, onClick: () -> Unit) {
    val slide = rememberSlideAcross()
    ListRow(
        title = row.name,
        subtitle = "${row.unitsLabel} units · avg ${row.avgCostLabel}" + (row.classLabel?.let { " · $it" } ?: ""),
        divider = divider,
        modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Open ${row.name}", onClick = onClick),
        leading = { GlyphChip(text = row.symbol.take(1)) },
        trailing = {
            AmountWithBadge((row.marketValue ?: row.cost).formatInr()) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (row.gain != null) {
                        AnimatedContent(showMove, transitionSpec = { slide(targetState) }, contentAlignment = Alignment.CenterEnd, label = "rowGain") { day ->
                            when {
                                !day -> GainLine(row.gain, row.gainPercent)
                                row.move != null -> GainLine(row.move, row.movePercent)
                                else -> Text("—", style = MoneyTheme.type.metricTable, color = MoneyTheme.colors.muted)
                            }
                        }
                    }
                    if (row.priceNeedsLook) StatusBadge(row.priceTag.text, row.priceTag.tone)
                }
            }
        },
    )
}
