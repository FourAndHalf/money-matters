package com.moneymatters.app.feature.invest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.components.BarSegment
import com.moneymatters.app.ui.components.CollapsibleBody
import com.moneymatters.app.ui.components.CollapsibleModuleHeader
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.GlyphChip
import com.moneymatters.app.ui.components.KeyValueRow
import com.moneymatters.app.ui.components.ListRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.SegmentBar
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.theme.MoneyTheme
import java.util.Locale

/** Allocation by class against the equity target, with drift and single-stock concentration warnings. */
@Composable
fun AllocationModule(
    analytics: AnalyticsState,
    onNudgeTarget: (delta: Int) -> Unit,
    onOpenHolding: (holdingId: String) -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    onToggle: () -> Unit = {},
) {
    val c = MoneyTheme.colors
    Module(modifier) {
        CollapsibleModuleHeader("Allocation", expanded, onToggle, subtitle = analytics.targetEquityPercent?.let { "Equity target $it%" } ?: "Set an equity target to track drift")
        CollapsibleBody(expanded) {
        val shades = listOf(c.anchor, c.champagne, c.barMid, c.muted)
        SegmentBar(
            analytics.allocation.mapIndexed { i, slice -> BarSegment(slice.fraction.toFloat(), shades[i % shades.size]) },
            modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
            height = 12.dp, gap = 2.dp,
            marker = analytics.targetEquityPercent?.let { it / 100f },
        )
        analytics.allocation.forEachIndexed { i, slice ->
            ListRow(
                title = slice.label,
                leading = { GlyphChip(text = "●", content = shades[i % shades.size]) },
                subtitle = String.format(Locale.ROOT, "%.1f%%", slice.fraction * 100),
                divider = i < analytics.allocation.lastIndex,
                trailing = { Text(slice.value.formatInr(), style = MoneyTheme.type.metricTable, color = c.ink, softWrap = false) },
            )
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Equity target", style = MoneyTheme.type.bodySm, color = c.muted)
            Pill("−5", { onNudgeTarget(-5) }, height = 28.dp)
            Pill("+5", { onNudgeTarget(5) }, height = 28.dp)
        }
        analytics.driftMessage?.let { StatusBadge(it, Tone.Warning, modifier = Modifier.padding(top = 10.dp), height = 24.dp) }
        analytics.concentration.forEach { row ->
            ListRow(
                title = row.name,
                subtitle = "Over 10% of your equity in one stock",
                trailing = { StatusBadge(row.percentLabel, Tone.Warning) },
                modifier = Modifier.padding(top = 4.dp).clickable(role = Role.Button, onClickLabel = "Open ${row.name}") { onOpenHolding(row.holdingId) },
            )
        }
        }
    }
}

/** "If sold today": the gain by term for everything sellable, nothing recorded. */
@Composable
fun TaxPreviewModule(preview: TaxPreviewRow, modifier: Modifier = Modifier) {
    Module(modifier) {
        ModuleHeader("Tax if sold today", subtitle = "Oldest units first at the latest price. Nothing is recorded.")
        KeyValueRow("Units sold", preview.sellableLabel)
        preview.lockedLabel?.let { KeyValueRow("Still locked", it) }
        KeyValueRow("Proceeds", preview.proceeds.formatInr())
        KeyValueRow("Cost", preview.cost.formatInr())
        preview.lines.forEach { (label, gain) -> KeyValueRow(label + if (gain.value < 0) " loss" else " gain", gain.formatInr()) }
        KeyValueRow("Total gain", preview.gain.formatInr(), divider = preview.addedTax != null)
        preview.addedTax?.let {
            if (it.value < 0) KeyValueRow("Takes off this year's tax", "≈ ${(-it).formatInr()}", divider = false)
            else KeyValueRow("Adds to this year's tax", "≈ ${it.formatInr()}", divider = false)
        }
        val notes = listOfNotNull(
            "Counts what you have already sold this year, your losses and the exemption.".takeIf { preview.addedTax != null },
            "The slab-rate part is taxed with your income, so it isn't estimated.".takeIf { preview.atSlabRate },
        )
        if (notes.isNotEmpty()) Text(notes.joinToString(" "), style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 8.dp))
    }
}

/** The capital-gains register: realised sales by financial year, split by term, ready for the Tax page (P20). */
@Composable
fun GainsScreen(years: List<YearGains>, onBack: () -> Unit, modifier: Modifier = Modifier, harvest: HarvestRow? = null) {
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(top = status.calculateTopPadding())) {
            DetailTopBar(title = "Capital gains & tax", subtitle = "Realised, by financial year", onBack = onBack)
        }
        LazyColumn(
            contentPadding = PaddingValues(start = margin, top = MoneyTheme.spacing.sm, end = margin, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
        ) {
            if (years.isEmpty()) {
                item("empty") { Module { ModuleHeader("No sales yet", subtitle = "Gains appear here once you sell a stock or fund.") } }
            }
            harvest?.let { h ->
                item("harvest") {
                    Module {
                        ModuleHeader("Tax-free room this year", subtitle = "${h.yearLabel}: ${h.room.formatInr()} of long-term equity gain is still under the exemption")
                        KeyValueRow("Gain you could book today", h.available.formatInr())
                        KeyValueRow("Could be booked tax-free", h.suggested.formatInr(), divider = false)
                    }
                }
            }
            items(years, key = { it.label }) { year ->
                Module {
                    ModuleHeader(year.label, subtitle = "${year.sales.size} ${if (year.sales.size == 1) "sale" else "sales"}")
                    KeyValueRow("Short-term", year.short.formatInr())
                    KeyValueRow("Long-term", year.long.formatInr())
                    if (year.slab.value != 0L) KeyValueRow("Slab rate (debt funds)", year.slab.formatInr())
                    if (year.relief.value != 0L) KeyValueRow("Untaxed, from before 2018", year.relief.formatInr())
                    KeyValueRow("Total", year.total.formatInr(), divider = year.tax != null || year.sales.isNotEmpty())
                    year.tax?.let { TaxLines(it, hasSales = year.sales.isNotEmpty()) }
                    year.sales.forEachIndexed { i, sale ->
                        ListRow(
                            title = sale.name,
                            subtitle = "${sale.dateLabel} · ${sale.unitsLabel} units · ${sale.termLabel}",
                            divider = i < year.sales.lastIndex,
                            trailing = { Text(sale.gain.formatInr(), style = MoneyTheme.type.metricTable, color = if (sale.gain.value >= 0) MoneyTheme.colors.positive else MoneyTheme.colors.negative, softWrap = false) },
                        )
                    }
                }
            }
        }
    }
}

/** What a year's gains come to after losses are set off, and the tax on them. Lines with nothing in them are left out. */
@Composable
private fun TaxLines(tax: TaxRow, hasSales: Boolean) {
    Text("After setting losses off", style = MoneyTheme.type.labelUppercase, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
    listOf(
        "Equity, short-term" to tax.equityShort, "Equity, long-term" to tax.equityLong,
        "Other, long-term" to tax.otherLong, "At your slab rate" to tax.slab,
    ).filter { it.second.value != 0L }.forEach { (label, amount) -> KeyValueRow(label, amount.formatInr()) }
    if (tax.exemptionUsed.value > 0) KeyValueRow("Exemption used", "${tax.exemptionUsed.formatInr()} of ${tax.exemptionLimit.formatInr()}")
    val forward = listOf("Short-term loss carried on" to tax.shortLossForward, "Long-term loss carried on" to tax.longLossForward).filter { it.second.value > 0 }
    KeyValueRow("Estimated tax", tax.estimatedTax.formatInr(), divider = forward.isNotEmpty())
    forward.forEachIndexed { i, (label, amount) -> KeyValueRow(label, amount.formatInr(), divider = i < forward.lastIndex) }
    val left = listOfNotNull(
        "slab-rate gains".takeIf { tax.slab.value > 0 },
        "older long-term gains that depended on inflation-adjusted cost".takeIf { tax.incomplete },
        "any surcharge or rebate",
    )
    Text(
        "Each sale at the rate on its day, with cess. Leaves out ${left.joinToString(", ")}." + (tax.basis?.let { " $it." } ?: ""),
        style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 8.dp, bottom = if (hasSales) 8.dp else 0.dp),
    )
}
