package com.moneymatters.app.feature.close

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.close.CleanStartLine
import com.moneymatters.app.core.close.Period
import com.moneymatters.app.core.invest.formatUnits
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.FormField
import com.moneymatters.app.ui.components.KeyValueRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.components.UnfoldWith
import com.moneymatters.app.ui.components.popIn
import com.moneymatters.app.ui.components.refreshOn
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.format.DateTimeFormatter

private val DayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy")

/** Start clean from a date (plan.html → P17): give the real figures for one day, and lock everything up to it together. */
@Composable
fun CleanStartScreen(viewModel: CleanStartViewModel, onBack: () -> Unit, onDone: (String) -> Unit, onBackup: () -> Unit, modifier: Modifier = Modifier) {
    val state = viewModel.state.collectAsState().value ?: return
    CleanStartContent(
        state, viewModel.figures, viewModel.typedName, viewModel.error, viewModel.isSaving,
        onChoose = viewModel::choose, onType = viewModel::type, onTypedName = { viewModel.typedName = it },
        onStart = { viewModel.start(onDone) }, onBackup = onBackup, onBack = onBack, modifier = modifier,
    )
}

@Composable
internal fun CleanStartContent(
    state: CleanStartState,
    figures: Map<String, String>,
    typedName: String,
    error: String?,
    isSaving: Boolean,
    onChoose: (Period) -> Unit,
    onType: (accountId: String, text: String) -> Unit,
    onTypedName: (String) -> Unit,
    onStart: () -> Unit,
    onBackup: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    val preview = state.preview
    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(top = status.calculateTopPadding())) { DetailTopBar(title = "Start clean", subtitle = preview?.let { "From ${it.cutoff.end.format(DayMonthYear)}" }, onBack = onBack) }
        LazyColumn(
            contentPadding = PaddingValues(start = margin, top = MoneyTheme.spacing.sm, end = margin, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
        ) {
            if (preview == null) {
                item("none") { Module { ModuleHeader("Nothing to catch up on", subtitle = "Every month that has ended is already closed") } }
                return@LazyColumn
            }
            val cutoff = preview.cutoff
            val entries = preview.lines.associate { it.accountId to readEntry(it, figures[it.accountId].orEmpty()) }
            item("date") {
                Module {
                    ModuleHeader("Which day do you have figures for?", subtitle = "Pick a month end. Your balances on that day become the starting point.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.cutoffs.forEach { p -> Pill(p.end.format(DayMonthYear), { onChoose(p) }, style = if (p == cutoff) PillStyle.Primary else PillStyle.Secondary, modifier = Modifier.semantics { selected = p == cutoff }) }
                    }
                }
            }
            val groups = listOf(
                Triple("Accounts", "What each really held at the end of that day", preview.lines.filterIsInstance<CleanStartLine.Balance>()),
                Triple("Fixed deposits", "Their full value that day. The gap is booked as interest.", preview.lines.filterIsInstance<CleanStartLine.Deposit>()),
                Triple("Stocks, funds and bonds", "Only the number of units. Prices don't matter here.", preview.lines.filterIsInstance<CleanStartLine.Holding>()),
            ).filter { it.third.isNotEmpty() }
            groups.forEach { (title, subtitle, lines) ->
                item(title) {
                    Module(Modifier.refreshOn(cutoff)) {
                        val given = lines.count { entries[it.accountId].let { e -> e is CleanStartEntry.Same || e is CleanStartEntry.Differs } }
                        ModuleHeader(title, subtitle = subtitle, action = { StatusBadge("$given of ${lines.size}", if (given == lines.size) Tone.Positive else Tone.Neutral) })
                        lines.forEachIndexed { i, line ->
                            key(line.accountId) {
                                if (i > 0) Spacer(Modifier.height(16.dp))
                                FigureRow(line, figures[line.accountId].orEmpty(), entries.getValue(line.accountId)) { onType(line.accountId, it) }
                            }
                        }
                    }
                }
            }
            item("what") {
                Module {
                    ModuleHeader("What happens", subtitle = "Everything stays visible in your books and reports")
                    KeyValueRow("Entries that lock", preview.entries.toString())
                    KeyValueRow("Accounts set to your figure", entries.values.count { it is CleanStartEntry.Same || it is CleanStartEntry.Differs }.toString())
                    KeyValueRow("Accounts kept as they are", entries.values.count { it is CleanStartEntry.Kept }.toString())
                    if (preview.uncategorized > 0) KeyValueRow("Stay without a category", preview.uncategorized.toString())
                    Text(
                        "Differences in accounts go against your opening balance, so they don't count as income or spending. Locked entries can't be edited or deleted, and are marked as not checked against statements.",
                        style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
            item("confirm") {
                Module {
                    ModuleHeader(
                        "Lock everything up to ${cutoff.end.format(DayMonthYear)}",
                        subtitle = "This can't be undone, so take a backup first. Type ${cutoff.label} to confirm.",
                        action = { Pill("Back up", onBackup, height = 28.dp) },
                    )
                    FormField("Month name", typedName, onTypedName, placeholder = cutoff.label, testTag = "clean-start-name")
                    UnfoldWith(error) { StatusBadge(it, Tone.Negative, modifier = Modifier.padding(top = 10.dp), height = 24.dp) }
                    val blocker = when {
                        preview.drafts > 0 -> "Post or delete the ${preview.drafts} ${if (preview.drafts == 1) "draft" else "drafts"} from before this date first"
                        entries.values.any { it is CleanStartEntry.Wrong } -> "Fix the figures marked above first"
                        !typedName.trim().equals(cutoff.label, ignoreCase = true) -> "Type the month name to go on"
                        else -> null
                    }
                    UnfoldWith(blocker) { Text(it, style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 12.dp)) }
                    val ready = blocker == null && !isSaving
                    val strength by animateFloatAsState(if (ready) 1f else 0.4f, if (MoneyTheme.reducedMotion) snap() else MoneyTheme.motion.mediumFade, label = "start")
                    Pill(if (isSaving) "Locking…" else "Start clean", { if (ready) onStart() }, style = PillStyle.Primary, height = 44.dp, modifier = Modifier.padding(top = 12.dp).fillMaxWidth().alpha(strength))
                }
            }
        }
    }
}

/** One account: what the books say, a field for the real figure, and how the two compare. */
@Composable
private fun FigureRow(line: CleanStartLine, text: String, entry: CleanStartEntry, onType: (String) -> Unit) {
    val booked = when (line) {
        is CleanStartLine.Balance -> line.booked.formatInr(showPaise = true)
        is CleanStartLine.Deposit -> line.expected.formatInr(showPaise = true)
        is CleanStartLine.Holding -> formatUnits(line.units)
    }
    Column(Modifier.fillMaxWidth()) {
        FormField(
            if (line is CleanStartLine.Balance && line.isLiability) "${line.name} (amount owed)" else line.name,
            text, onType, placeholder = booked,
            keyboardType = if (line is CleanStartLine.Balance) KeyboardType.Text else KeyboardType.Decimal,
            error = (entry as? CleanStartEntry.Wrong)?.why, testTag = "figure-${line.accountId}",
        )
        Row(Modifier.padding(top = 6.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${if (line is CleanStartLine.Deposit) "The app expects" else "Books say"} $booked", style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.weight(1f))
            when (entry) {
                is CleanStartEntry.Differs -> StatusBadge("${entry.by.formatInr(showPaise = true, signed = true)} ${if (line is CleanStartLine.Deposit) "vs expected" else "to book"}", Tone.Info)
                CleanStartEntry.Same -> StatusBadge("✓ Same", Tone.Positive, modifier = Modifier.popIn(true))
                else -> Unit
            }
        }
        if (line is CleanStartLine.Balance && line.openedLater != null) {
            Text(
                "Its opening balance is dated ${line.openedLater.format(DayMonthYear)}, on top of older entries. The figure you give here replaces it.",
                style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
