package com.moneymatters.app.feature.kuri

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.components.AnimatedRows
import com.moneymatters.app.ui.components.ConfirmDialog
import com.moneymatters.app.ui.components.DateField
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.FormField
import com.moneymatters.app.ui.components.KeyValueRow
import com.moneymatters.app.ui.components.ListRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.MoneyText
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.Toggle
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.components.UnfoldWith
import com.moneymatters.app.ui.components.WeekGrid
import com.moneymatters.app.ui.components.WeekMark
import com.moneymatters.app.ui.components.displayInr
import com.moneymatters.app.ui.components.easeSize
import com.moneymatters.app.ui.components.rememberMoneyHaptics
import com.moneymatters.app.ui.components.rememberSlideAcross
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Day = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val ShortDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

@Composable
fun KuriScreen(viewModel: KuriViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state = viewModel.state.collectAsState().value ?: return
    val payFrom by viewModel.payFromAccounts.collectAsState()
    val form = viewModel.form
    val open = state.rows.firstOrNull { it.accountId == viewModel.openAccountId }
    BackHandler { if (form != null || open != null) viewModel.back() else onBack() }
    val slideAcross = rememberSlideAcross()
    val depth = if (form != null) 2 else if (open != null) 1 else 0
    AnimatedContent(depth, modifier, transitionSpec = { slideAcross(targetState > initialState) }, label = "kuriPage") { shown ->
        // Each page keeps what it last showed while it slides away.
        val lastForm = remember { mutableStateOf(form) }.also { if (form != null) it.value = form }.value
        val lastOpen = remember { mutableStateOf(open) }.also { if (open != null) it.value = open }.value
        when {
            shown == 2 && lastForm != null -> KuriFormContent(lastForm, payFrom, viewModel.currentDate, viewModel.error, { viewModel.form = it }, viewModel::save, viewModel::remove, viewModel::back)
            shown == 1 && lastOpen != null -> KuriDetailContent(
                lastOpen, viewModel.pickedNumberId, viewModel.date, viewModel.feeText, viewModel.newNumberText, viewModel.error,
                onDate = { viewModel.date = it }, onFee = { viewModel.feeText = it }, onNewNumber = { viewModel.newNumberText = it }, onPay = { viewModel.pay(it) }, onPick = viewModel::pick,
                onReceived = { viewModel.received() }, onPassOn = viewModel::passOn, onEdit = viewModel::startEdit, onBack = viewModel::back,
            )
            else -> KuriListContent(state, viewModel::startNew, viewModel::open, onBack)
        }
    }
}

@Composable
private fun KuriPage(title: String, subtitle: String?, onBack: () -> Unit, footer: (@Composable () -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(top = status.calculateTopPadding())) { DetailTopBar(title = title, subtitle = subtitle, onBack = onBack) }
        LazyColumn(
            Modifier.weight(1f), contentPadding = PaddingValues(start = margin, top = MoneyTheme.spacing.sm, end = margin, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter), content = content,
        )
        if (footer != null) Column(Modifier.padding(horizontal = margin, vertical = 12.dp)) { footer() }
    }
}

@Composable
internal fun KuriListContent(state: KuriState, onNew: () -> Unit, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val c = MoneyTheme.colors
    KuriPage("Kuri", null, onBack) {
        if (state.rows.isNotEmpty()) item("total") {
            Module(shape = MoneyTheme.shapes.xl) {
                Text("Numbers waiting", style = MoneyTheme.type.bodySm, color = c.muted)
                Text("${state.waiting}", style = MoneyTheme.type.metricHero, color = c.ink, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
                KeyValueRow("Fees earned", state.fees.displayInr(), divider = false, valueColor = if (state.fees.value > 0) c.positive else c.ink)
            }
        }
        item("list") {
            Module {
                ModuleHeader("Kuris", action = { Pill("+ Add", onNew, height = 28.dp) })
                if (state.rows.isEmpty()) Text(
                    "No kuris yet.",
                    style = MoneyTheme.type.bodyMd, color = c.muted,
                )
                AnimatedRows(state.rows, key = { it.accountId }) { r, divider ->
                    ListRow(
                        r.name, divider = divider, modifier = Modifier.clickable(role = Role.Button) { onOpen(r.accountId) },
                        subtitle = if (r.isFinished) "Finished" else "Wk ${r.week}/${r.terms.weeks} · ${r.waiting}/${r.held} waiting",
                        trailing = {
                            Column(horizontalAlignment = Alignment.End) {
                                MoneyText(r.weekly, MoneyTheme.type.metricTable, showPaise = false)
                                if (r.due.isNotEmpty()) StatusBadge(if (r.due.size == 1) "Due" else "${r.due.size} weeks due", Tone.Negative) else Text("/ wk", style = MoneyTheme.type.bodySm, color = c.muted)
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KuriDetailContent(
    row: KuriRow, pickedId: String?, date: LocalDate, feeText: String, newNumberText: String, error: String?,
    onDate: (LocalDate) -> Unit, onFee: (String) -> Unit, onNewNumber: (String) -> Unit, onPay: (count: Int) -> Unit, onPick: (String) -> Unit,
    onReceived: () -> Unit, onPassOn: () -> Unit, onEdit: () -> Unit, onBack: () -> Unit,
) {
    val c = MoneyTheme.colors
    val haptics = rememberMoneyHaptics()
    val total = row.terms.weeks
    val paid = total - row.unpaid.size
    KuriPage(row.name, "${row.weekly.formatInr()} a week from ${row.payFromName}", onBack) {
        item("weeks") {
            Module(shape = MoneyTheme.shapes.xl) {
                val next = row.next
                Text(
                    when {
                        next == null -> "Every week is paid"
                        row.due.size > 1 -> "${row.due.size} weeks to pay"
                        row.due.size == 1 -> "Week $next is due"
                        else -> "Paid up. Week $next is due ${row.terms.dueOn(next).format(ShortDay)}"
                    },
                    style = MoneyTheme.type.bodySm, color = c.muted,
                )
                MoneyText(if (next == null) Paise.Zero else Paise(row.weekly.value * maxOf(1, row.due.size)), MoneyTheme.type.metricHero, showPaise = false, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
                val unpaid = row.unpaid.toSet()
                val due = row.due.toSet()
                WeekGrid((1..total).map { if (it !in unpaid) WeekMark.Paid else if (it in due) WeekMark.Due else WeekMark.Ahead }, "$paid of $total weeks paid, ${due.size} due")
                Text("$paid of $total weeks paid", style = MoneyTheme.type.bodySm, color = c.muted, modifier = Modifier.padding(top = 8.dp))
                if (next != null) {
                    Column(Modifier.padding(top = 10.dp)) { DateField("Date", date, onDate) }
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (row.due.size > 1) Pill("Pay all ${row.due.size} weeks", { haptics.confirm(); onPay(row.due.size) }, Modifier.weight(1f), style = PillStyle.Primary, height = 44.dp)
                        Pill(
                            if (row.due.isEmpty()) "Pay week $next early" else "Pay week $next", { haptics.confirm(); onPay(1) }, Modifier.weight(1f),
                            style = if (row.due.size == 1) PillStyle.Primary else PillStyle.Secondary, height = 44.dp,
                        )
                    }
                }
                if (pickedId == null) UnfoldWith(error) { Text(it, style = MoneyTheme.type.bodyMd, color = c.negative, modifier = Modifier.padding(top = 8.dp)) }
            }
        }
        item("numbers") {
            Module {
                ModuleHeader("Your numbers", subtitle = if (row.waiting == 0) "All paid out" else "${row.waiting} of ${row.held} waiting")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.numbers.forEach { n -> NumberToken(n, n.id == pickedId) { onPick(n.id) } }
                }
                UnfoldWith(row.numbers.firstOrNull { it.id == pickedId }) { n ->
                    Column(Modifier.padding(top = 14.dp).easeSize()) { NumberActions(row, n, date, feeText, newNumberText, error, onDate, onFee, onNewNumber, onReceived, onPassOn) }
                }
            }
        }
        item("money") {
            Module {
                ModuleHeader("Summary")
                KeyValueRow(if (row.balance.value >= 0) "Net in kuri" else "Owed for payouts", row.balance.abs().displayInr())
                KeyValueRow("Payouts left", Paise(row.terms.payoutPaise * row.waiting).displayInr())
                KeyValueRow("Fees earned", row.fees.displayInr(), valueColor = if (row.fees.value > 0) c.positive else c.ink)
                if (row.terms.feePaise > 0) KeyValueRow("Week ${row.week} fee", row.terms.feeIn(row.week).displayInr())
                KeyValueRow("Ends", row.terms.dueOn(total).format(Day), divider = false)
                Pill("Edit", onEdit, Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** A number, like its chit: solid while it waits, champagne once its money is in, faded to an outline once given away. */
@Composable
private fun NumberToken(number: KuriNumber, isPicked: Boolean, onClick: () -> Unit) {
    val c = MoneyTheme.colors
    val fill by animateColorAsState(
        when {
            isPicked -> c.anchor
            number.status == NumberStatus.PaidOut -> c.champagne.copy(alpha = 0.35f)
            number.status == NumberStatus.PassedOn -> c.surfaceHigh.copy(alpha = 0f)
            else -> c.surfaceHigh
        },
        MoneyTheme.motion.snappyColor, label = "token",
    )
    val ring by animateColorAsState(if (number.status == NumberStatus.PassedOn) c.outline else Color.Transparent, MoneyTheme.motion.snappyColor, label = "tokenRing")
    Column(
        Modifier.widthIn(min = 68.dp).clip(MoneyTheme.shapes.md).background(fill).border(1.5.dp, ring, MoneyTheme.shapes.md)
            .clickable(role = Role.Button, onClick = onClick).semantics { selected = isPicked }.padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(number.label, style = MoneyTheme.type.metricCard, color = if (isPicked) c.onAnchor else if (number.status == NumberStatus.PassedOn) c.muted else c.ink)
        Text(
            when (number.status) {
                NumberStatus.Waiting -> "Waiting"
                NumberStatus.PassedOn -> "Passed on"
                NumberStatus.PaidOut -> "Paid out"
            },
            style = MoneyTheme.type.bodySm, color = if (isPicked) c.onAnchor else c.muted,
        )
    }
}

@Composable
private fun NumberActions(
    row: KuriRow, number: KuriNumber, date: LocalDate, feeText: String, newNumberText: String, error: String?,
    onDate: (LocalDate) -> Unit, onFee: (String) -> Unit, onNewNumber: (String) -> Unit, onReceived: () -> Unit, onPassOn: () -> Unit,
) {
    val c = MoneyTheme.colors
    val haptics = rememberMoneyHaptics()
    val payout = Paise(row.terms.payoutPaise).formatInr()
    val came = number.swappedWith?.takeIf { number.status != NumberStatus.PassedOn }?.let { "Got it in place of #$it." }
    if (number.status != NumberStatus.Waiting) {
        Text(
            if (number.status == NumberStatus.PassedOn) {
                "#${number.label} passed on" + (number.on?.let { " · ${it.format(Day)}" } ?: "") + (if (number.fee.value > 0) " · ${number.fee.formatInr()}" else "") + (number.swappedWith?.let { " → #$it" } ?: "")
            } else {
                "#${number.label} paid out ($payout)" + (number.on?.let { " · ${it.format(Day)}" } ?: "")
            },
            style = MoneyTheme.type.bodyMd, color = c.muted,
        )
        return
    }
    Text("#${number.label} drawn · $payout", style = MoneyTheme.type.bodyMd, color = c.ink)
    if (came != null) Text(came, style = MoneyTheme.type.bodySm, color = c.muted, modifier = Modifier.padding(top = 4.dp))
    Column(Modifier.padding(top = 10.dp)) { DateField("Date", date, onDate) }
    Pill("I took the $payout", { haptics.confirm(); onReceived() }, Modifier.fillMaxWidth().padding(top = 10.dp), style = PillStyle.Primary, height = 44.dp)
    Text("Or pass on & swap", style = MoneyTheme.type.bodyMd, color = c.ink, modifier = Modifier.padding(top = 18.dp))
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) { FormField("Their number", newNumberText, onNewNumber, keyboardType = KeyboardType.Number) }
        Column(Modifier.weight(1f)) { FormField("Fee you got (₹)", feeText, onFee, keyboardType = KeyboardType.Decimal) }
    }
    val canPass = feeText.isNotBlank() && newNumberText.isNotBlank()
    Pill(
        if (newNumberText.isBlank()) "I passed it on" else "Swap ${number.label} for ${newNumberText.trim()}", { if (canPass) { haptics.confirm(); onPassOn() } },
        Modifier.fillMaxWidth().padding(top = 10.dp).alpha(if (canPass) 1f else 0.4f), height = 44.dp,
    )
    UnfoldWith(error) { Text(it, style = MoneyTheme.type.bodyMd, color = c.negative, modifier = Modifier.padding(top = 8.dp)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KuriFormContent(
    form: KuriForm, payFrom: List<AccountEntity>, today: LocalDate, error: String?,
    onChange: (KuriForm) -> Unit, onSave: () -> Unit, onRemove: () -> Unit, onClose: () -> Unit,
) {
    val c = MoneyTheme.colors
    val isNew = form.editingAccountId == null
    var confirmRemove by remember { mutableStateOf(false) }
    val canSave = form.canSave(today)
    KuriPage(if (isNew) "Add a kuri" else "Edit ${form.name}", null, onClose, footer = {
        Pill(if (isNew) "Add this kuri" else "Save changes", { if (canSave) onSave() }, Modifier.fillMaxWidth().alpha(if (canSave) 1f else 0.4f), style = PillStyle.Primary, height = 44.dp)
    }) {
        if (isNew) {
            item("terms") {
                Module {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FormField("Name", form.name, { onChange(form.copy(name = it)) }, placeholder = "e.g. Town kuri")
                        FormField("Weekly payment (₹)", form.weeklyText, { onChange(form.copy(weeklyText = it)) }, keyboardType = KeyboardType.Decimal)
                        FormField("Weeks", form.weeksText, { onChange(form.copy(weeksText = it)) }, keyboardType = KeyboardType.Number)
                        FormField("Numbers held", form.numbersText, { onChange(form.copy(numbersText = it)) }, placeholder = "e.g. 8, 21, 64")
                        DateField("First payment", form.startDate, { onChange(form.copy(startDate = it)) })
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("First week to organisers", style = MoneyTheme.type.bodyMd, color = c.ink, modifier = Modifier.weight(1f))
                        Toggle(form.firstWeekToOrganisers, { onChange(form.copy(firstWeekToOrganisers = it)) })
                    }
                    Column(Modifier.padding(top = 10.dp)) {
                        FormField("Payout per draw (₹)", form.payoutText, { onChange(form.copy(payoutText = it)) }, keyboardType = KeyboardType.Decimal, placeholder = form.suggestedPayout?.let { "${it.formatInr()} default" } ?: "Auto")
                    }
                }
            }
            item("sofar") {
                Module {
                    ModuleHeader("Opening", subtitle = "Opening balance only")
                    FormField("Weeks already paid", form.weeksPaidText ?: form.weeksPaid(today)?.toString().orEmpty(), { onChange(form.copy(weeksPaidText = it)) }, keyboardType = KeyboardType.Number)
                    UnfoldWith(form.labels.distinct().takeIf { it.isNotEmpty() }) { labels ->
                        Column(Modifier.padding(top = 14.dp)) {
                            Text("Already paid out", style = MoneyTheme.type.labelRegular, color = c.muted)
                            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                labels.forEach { l ->
                                    val on = l in form.paidOut
                                    Pill(l, { onChange(form.copy(paidOut = if (on) form.paidOut - l else form.paidOut + l)) }, Modifier.semantics { selected = on }, style = if (on) PillStyle.Primary else PillStyle.Secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
        item("from") {
            Module {
                ModuleHeader("Paid from")
                if (payFrom.isEmpty()) Text("Add a bank account or cash first.", style = MoneyTheme.type.bodyMd, color = c.muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    payFrom.forEach { a -> Pill(a.name, { onChange(form.copy(payFromId = a.id)) }, Modifier.semantics { selected = form.payFromId == a.id }, style = if (form.payFromId == a.id) PillStyle.Primary else PillStyle.Secondary) }
                }
            }
        }
        item("fees") {
            Module {
                ModuleHeader("Pass-on fee", subtitle = "Optional")
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormField("Initial fee (₹)", form.feeText, { onChange(form.copy(feeText = it)) }, keyboardType = KeyboardType.Decimal)
                    FormField("Drop by (₹)", form.feeDropText, { onChange(form.copy(feeDropText = it)) }, keyboardType = KeyboardType.Decimal)
                    FormField("Every N weeks", form.feeEveryText, { onChange(form.copy(feeEveryText = it)) }, keyboardType = KeyboardType.Number)
                }
            }
        }
        if (error != null) item("error") { Text(error, style = MoneyTheme.type.bodyMd, color = c.negative) }
        if (!isNew) item("remove") { Pill("Remove this kuri", { confirmRemove = true }, style = PillStyle.Destructive) }
    }
    if (confirmRemove) ConfirmDialog(
        "Remove ${form.name}?", "Its page and numbers go. Every payment and payout stays in your transactions, and the account is archived.",
        "Remove", onConfirm = { confirmRemove = false; onRemove() }, onDismiss = { confirmRemove = false },
    )
}
