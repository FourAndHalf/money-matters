package com.moneymatters.app.feature.reconcile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.invest.formatUnits
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.core.reconcile.DepositView
import com.moneymatters.app.core.reconcile.DifferenceReason
import com.moneymatters.app.core.reconcile.ReconcileView
import com.moneymatters.app.core.reconcile.UnitsView
import com.moneymatters.app.ui.components.AnimatedRows
import com.moneymatters.app.ui.components.CollapsibleBody
import com.moneymatters.app.ui.components.DateField
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.FormField
import com.moneymatters.app.ui.components.KeyValueRow
import com.moneymatters.app.ui.components.ListRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.SegmentedControl
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.Toggle
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.components.UnfoldWith
import com.moneymatters.app.ui.components.popIn
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DayMonth = DateTimeFormatter.ofPattern("d MMM")
private val DayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy")

/** Check one account against its statement. [onDone] gets a line that says what was confirmed. */
@Composable
fun ReconcileScreen(
    viewModel: ReconcileViewModel,
    onBack: () -> Unit,
    onDone: (String) -> Unit = { onBack() },
    onAddEntry: () -> Unit = {},
    onOpenHolding: (holdingId: String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val live by viewModel.view.collectAsState()
    // The last one stays while the page slides away, instead of it leaving empty.
    val cached = remember { mutableStateOf(live) }
    if (live != null) cached.value = live
    val finish = { viewModel.finish(onDone) }
    val setText: (String) -> Unit = { viewModel.statementText = it }
    when (val v = cached.value) {
        null -> Unit
        is ReconcileView -> ReconcileContent(
            ReconcileScreenState(v, viewModel.statementText, tickedFor(v, parseSignedRupees(viewModel.statementText), viewModel.choices), viewModel.reason),
            viewModel.date, viewModel.noteText, viewModel.error,
            onDate = viewModel::setStatementDate, onStatement = setText, onToggle = viewModel::toggle, onTickAll = viewModel::tickAll,
            onReason = { viewModel.reason = it }, onNote = { viewModel.noteText = it }, onPostDifference = viewModel::postDifference,
            onAddEntry = onAddEntry, onFinish = finish, onBack = onBack, modifier = modifier,
        )
        is DepositView -> DepositCheckContent(
            DepositCheckState(v, viewModel.statementText, viewModel.figure), viewModel.date, viewModel.error,
            onDate = viewModel::setStatementDate, onFigure = { viewModel.figure = it }, onText = setText, onFinish = finish, onBack = onBack, modifier = modifier,
        )
        is UnitsView -> UnitsCheckContent(
            UnitsCheckState(v, viewModel.statementText), viewModel.date, viewModel.error,
            onDate = viewModel::setStatementDate, onText = setText, onOpenHolding = { onOpenHolding(v.holdingId) }, onFinish = finish, onBack = onBack, modifier = modifier,
        )
    }
}

/** The page every check shares: what is being checked, the content, any error, and the button that confirms it. */
@Composable
private fun CheckPage(
    accountName: String,
    error: String?,
    button: String,
    canFinish: Boolean,
    onFinish: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
    content: LazyListScope.() -> Unit,
) {
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(top = status.calculateTopPadding())) { DetailTopBar(title = "Reconcile", subtitle = accountName, onBack = onBack) }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = margin, vertical = MoneyTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
        ) {
            content()
            item("error") { UnfoldWith(error) { Text(it, style = MoneyTheme.type.bodyMd, color = MoneyTheme.colors.negative) } }
        }
        Column(Modifier.padding(horizontal = margin, vertical = 12.dp)) {
            val strength by animateFloatAsState(if (canFinish) 1f else 0.4f, if (MoneyTheme.reducedMotion) snap() else MoneyTheme.motion.mediumFade, label = "finish")
            Pill(button, { if (canFinish) onFinish() }, style = PillStyle.Primary, height = 44.dp, modifier = Modifier.fillMaxWidth().alpha(strength))
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = modifier.padding(top = 8.dp))

@Composable
internal fun ReconcileContent(
    state: ReconcileScreenState,
    date: LocalDate,
    note: String,
    error: String?,
    onDate: (LocalDate) -> Unit,
    onStatement: (String) -> Unit,
    onToggle: (String) -> Unit,
    onTickAll: (Boolean) -> Unit,
    onReason: (DifferenceReason) -> Unit,
    onNote: (String) -> Unit,
    onPostDifference: () -> Unit,
    onAddEntry: () -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MoneyTheme.colors
    val view = state.view
    val allTicked = state.leftOut == 0
    val button = if (state.ticked.isEmpty()) "Confirm balance" else "Reconcile ${state.ticked.size} ${if (state.ticked.size == 1) "entry" else "entries"}"
    CheckPage(view.accountName, error, button, state.canFinish, onFinish, onBack, modifier) {
        item("statement") {
            Module {
                DateField("Statement date", date, onDate)
                Spacer(Modifier.height(12.dp))
                FormField(
                    when {
                        view.isLiability -> "Amount owed on the statement (₹)"
                        view.kind == AccountKind.Cash -> "Cash you counted (₹)"
                        else -> "Balance on the statement (₹)"
                    },
                    state.statementText, onStatement, keyboardType = KeyboardType.Text, placeholder = "e.g. 48,250.00 (use - if overdrawn)",
                    error = if (state.statementText.isNotBlank() && state.statement == null) "Enter an amount" else null, testTag = "statement",
                )
                Hint("Already reconciled: ${view.cleared.formatInr(showPaise = true)}")
            }
            UnfoldWith(state.difference) { diff ->
                Spacer(Modifier.height(MoneyTheme.spacing.gutter))
                Module {
                    ModuleHeader(
                        if (diff == Paise.Zero) "The books agree" else "What explains the difference?",
                        subtitle = when {
                            diff != Paise.Zero -> "The statement shows ${diff.abs().formatInr(showPaise = true)} ${if (diff.value > 0) "more" else "less"} than your books"
                            state.leftOut > 0 -> "Without ${state.leftOut} ${if (state.leftOut == 1) "entry" else "entries"} the statement doesn't seem to show yet"
                            else -> null
                        },
                        action = {
                            key(diff == Paise.Zero) {
                                if (diff == Paise.Zero) StatusBadge("✓ Matches", Tone.Positive, modifier = Modifier.popIn(true)) else StatusBadge("${diff.abs().formatInr(showPaise = true)} out", Tone.Warning)
                            }
                        },
                    )
                    CollapsibleBody(diff != Paise.Zero) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.reasons.forEach { r -> Pill(r.label, { onReason(r) }, style = if (r == state.reason) PillStyle.Primary else PillStyle.Secondary, modifier = Modifier.semantics { selected = r == state.reason }) }
                        }
                        UnfoldWith(state.reason) { r ->
                            Column(Modifier.padding(top = 10.dp)) {
                                Hint(r.hint(diff, view.accountName))
                                if (r == DifferenceReason.Unknown) Column(Modifier.padding(top = 10.dp)) { FormField("Note", note, onNote, placeholder = "e.g. Asked the bank on 3 Dec", testTag = "note") }
                                val ready = r != DifferenceReason.Unknown || note.isNotBlank()
                                Pill(
                                    if (r == DifferenceReason.Missing) "Add the entry" else "Book ${diff.abs().formatInr(showPaise = true)}",
                                    { if (r == DifferenceReason.Missing) onAddEntry() else if (ready) onPostDifference() },
                                    style = PillStyle.Primary, modifier = Modifier.padding(top = 12.dp).alpha(if (ready) 1f else 0.4f),
                                )
                            }
                        }
                    }
                }
            }
        }
        item("entries") {
            Module {
                ModuleHeader(
                    "Entries on the statement",
                    subtitle = if (view.lines.isEmpty()) null else "${state.ticked.size} of ${view.lines.size} ticked. Untick what the statement doesn't show.",
                    action = if (view.lines.isEmpty()) null else ({ Pill(if (allTicked) "Clear" else "Tick all", { onTickAll(!allTicked) }, height = 28.dp) }),
                )
                if (view.lines.isEmpty()) Text("Nothing is waiting to be reconciled.", style = MoneyTheme.type.bodyMd, color = c.muted)
                AnimatedRows(view.lines, key = { it.transactionId }) { line, divider ->
                    ListRow(
                        title = line.payee, subtitle = line.date.format(DayMonth), divider = divider,
                        modifier = Modifier.clickable { onToggle(line.transactionId) },
                        trailing = {
                            Text(line.amount.formatInr(showPaise = true, signed = true), style = MoneyTheme.type.metricTable, color = c.ink, modifier = Modifier.padding(end = 10.dp))
                            Toggle(line.transactionId in state.ticked, { onToggle(line.transactionId) })
                        },
                    )
                }
                if (view.laterCount > 0) Hint("${view.laterCount} later ${if (view.laterCount == 1) "entry isn't" else "entries aren't"} shown: the statement stops on ${date.format(DayMonth)}.")
            }
        }
    }
}

private val DifferenceReason.label: String
    get() = when (this) {
        DifferenceReason.InterestEarned -> "Interest"
        DifferenceReason.Contribution -> "Contribution"
        DifferenceReason.InterestCharged -> "Interest charged"
        DifferenceReason.Charge -> "Bank charge"
        DifferenceReason.TaxDeducted -> "Tax deducted"
        DifferenceReason.Missing -> "Missing entry"
        DifferenceReason.Unknown -> "Don't know"
    }

private fun DifferenceReason.hint(difference: Paise, account: String): String {
    val amount = difference.abs().formatInr(showPaise = true)
    return when (this) {
        DifferenceReason.InterestEarned -> "$amount is added to $account as interest earned."
        DifferenceReason.Contribution -> "$amount is added to $account as money that didn't come through your bank, such as your employer's share."
        DifferenceReason.InterestCharged -> "$amount is added to what you owe, as an interest expense."
        DifferenceReason.Charge -> "$amount is booked as a bank charge."
        DifferenceReason.TaxDeducted -> "$amount is kept as tax already paid, to claim when you file your return."
        DifferenceReason.Missing -> "Add what the statement shows and your books don't. You come back here with your figures as you left them."
        DifferenceReason.Unknown -> "$amount goes to Unaccounted with your note, so you can find it later."
    }
}

@Composable
internal fun DepositCheckContent(
    state: DepositCheckState,
    date: LocalDate,
    error: String?,
    onDate: (LocalDate) -> Unit,
    onFigure: (DepositFigure) -> Unit,
    onText: (String) -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = state.view
    CheckPage(view.accountName, error, "Confirm value", state.canFinish, onFinish, onBack, modifier) {
        item("statement") {
            Module {
                DateField("Statement date", date, onDate)
                Spacer(Modifier.height(12.dp))
                SegmentedControl(DepositFigure.entries, state.figure, onFigure, { it.label })
                Spacer(Modifier.height(12.dp))
                FormField(
                    if (state.figure == DepositFigure.Value) "Value on the statement (₹)" else "Interest earned since it started (₹)",
                    state.text, onText, keyboardType = KeyboardType.Decimal, error = state.error, testTag = "statement",
                )
            }
            UnfoldWith(state.toBook?.takeIf { state.canFinish }) { toBook ->
                Spacer(Modifier.height(MoneyTheme.spacing.gutter))
                Module {
                    val offBy = state.offBy ?: Paise.Zero
                    ModuleHeader(
                        when {
                            toBook.value > 0 -> "Books ${toBook.formatInr(showPaise = true)} as interest"
                            toBook.value < 0 -> "Takes back ${toBook.abs().formatInr(showPaise = true)} of interest"
                            else -> "Nothing to book"
                        },
                        subtitle = "Later interest is worked out from this value, so a new rate won't change what came before",
                        action = {
                            key(offBy == Paise.Zero) {
                                if (offBy == Paise.Zero) StatusBadge("✓ As expected", Tone.Positive, modifier = Modifier.popIn(true))
                                else StatusBadge("${offBy.formatInr(showPaise = true, signed = true)} vs expected", Tone.Info)
                            }
                        },
                    )
                }
            }
        }
        item("books") {
            Module {
                ModuleHeader("In your books on ${date.format(DayMonthYear)}")
                KeyValueRow("Deposited", view.principal.formatInr(showPaise = true))
                KeyValueRow("Interest booked so far", (view.booked - view.principal).formatInr(showPaise = true))
                KeyValueRow("Value the app expects", view.expected.formatInr(showPaise = true), divider = view.confirmedOn != null)
                view.confirmedOn?.let { KeyValueRow("Last confirmed", it.format(DayMonthYear), divider = false) }
            }
        }
    }
}

@Composable
internal fun UnitsCheckContent(
    state: UnitsCheckState,
    date: LocalDate,
    error: String?,
    onDate: (LocalDate) -> Unit,
    onText: (String) -> Unit,
    onOpenHolding: () -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = state.view
    CheckPage(view.accountName, error, "Confirm units", state.canFinish, onFinish, onBack, modifier) {
        item("statement") {
            Module {
                DateField("Statement date", date, onDate)
                Spacer(Modifier.height(12.dp))
                FormField(
                    "Units on the statement", state.text, onText, keyboardType = KeyboardType.Decimal,
                    error = if (state.text.isNotBlank() && state.units == null) "Enter a number of units" else null, testTag = "statement",
                )
                Hint("Only the units matter here. The price moves every day and is kept on the Invest page.")
            }
            UnfoldWith(state.offBy) { offBy ->
                Spacer(Modifier.height(MoneyTheme.spacing.gutter))
                Module {
                    val size = formatUnits(Units(kotlin.math.abs(offBy)))
                    ModuleHeader(
                        if (offBy == 0L) "The units agree" else "$size ${if (offBy > 0) "more" else "fewer"} than your books",
                        subtitle = when {
                            offBy == 0L -> null
                            offBy > 0 -> "Usually a purchase, bonus or split that isn't entered yet. Add it to the holding, then check again."
                            else -> "Usually a sale that isn't entered yet. Add it to the holding, then check again."
                        },
                        action = {
                            key(offBy == 0L) {
                                if (offBy == 0L) StatusBadge("✓ Matches", Tone.Positive, modifier = Modifier.popIn(true)) else StatusBadge("$size out", Tone.Warning)
                            }
                        },
                    )
                    CollapsibleBody(offBy != 0L) { Pill("Open the holding", onOpenHolding, style = PillStyle.Primary) }
                }
            }
        }
        item("books") {
            Module {
                ModuleHeader("In your books on ${date.format(DayMonthYear)}")
                KeyValueRow("Units", formatUnits(view.units), divider = view.checkedOn != null)
                view.checkedOn?.let { KeyValueRow("Last checked", it.format(DayMonthYear), divider = false) }
            }
        }
    }
}
