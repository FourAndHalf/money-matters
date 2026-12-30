package com.moneymatters.app.feature.budgets

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.budget.FourNumber
import com.moneymatters.app.core.budget.NumbersPlan
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.components.AnimatedRows
import com.moneymatters.app.ui.components.BarSegment
import com.moneymatters.app.ui.components.BlockStack
import com.moneymatters.app.ui.components.CollapsibleBody
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.KeyValueRow
import com.moneymatters.app.ui.components.ListRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.MoneyText
import com.moneymatters.app.ui.components.NavRow
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.ProgressTrack
import com.moneymatters.app.ui.components.RowDivider
import com.moneymatters.app.ui.components.SegmentBar
import com.moneymatters.app.ui.components.Skyline
import com.moneymatters.app.ui.components.SkylineBar
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.components.UnfoldWith
import com.moneymatters.app.ui.components.easeSize
import com.moneymatters.app.ui.components.rememberSlideAcross
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A category moves between fixed and guilt-free by its essential mark, which Settings shares. */
@Composable
fun NumbersScreen(
    viewModel: NumbersViewModel,
    onBack: () -> Unit,
    onMoveCategory: (name: String) -> Unit,
    onMoveMoney: (FourNumber, Paise, accountId: String?) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    val state = viewModel.state.collectAsState().value ?: return
    var open by rememberSaveable { mutableStateOf<FourNumber?>(null) }
    val editing = viewModel.editing
    BackHandler { if (editing != null) viewModel.cancelPlan() else if (open != null) open = null else onBack() }
    val slideAcross = rememberSlideAcross()
    // The page a step deeper comes in from the right; going back it leaves the same way.
    val page = if (editing != null) PLAN_PAGE else open?.ordinal ?: OVERVIEW_PAGE
    AnimatedContent(page, modifier, transitionSpec = { slideAcross(targetState != OVERVIEW_PAGE) }, label = "numbersPage") { shown ->
        when (shown) {
            PLAN_PAGE -> {
                // Keeps the last plan while the page slides away.
                val last = remember { mutableStateOf(editing ?: state.plan) }
                if (editing != null) last.value = editing
                PlanContent(last.value, state, viewModel::change, viewModel::savePlan, viewModel::cancelPlan)
            }
            OVERVIEW_PAGE -> NumbersOverview(state, today, onOpen = { open = it }, onPlan = viewModel::startPlan, onBack = onBack)
            else -> when (val number = FourNumber.entries[shown]) {
                FourNumber.Savings, FourNumber.Investments ->
                    SetAsideDetail(state, number, onMoveMoney = { onMoveMoney(number, it, state.usualSavingsAccount.takeIf { number == FourNumber.Savings }) }, onCount = viewModel::countAsSavings, onBack = { open = null })
                else -> SpendingDetail(state, number, today, onMoveCategory, onBack = { open = null })
            }
        }
    }
}

private const val OVERVIEW_PAGE = -1
private const val PLAN_PAGE = 100

@Composable
private fun NumbersPage(title: String, subtitle: String?, onBack: () -> Unit, footer: (@Composable () -> Unit)? = null, content: LazyListScope.() -> Unit) {
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(top = status.calculateTopPadding())) { DetailTopBar(title = title, subtitle = subtitle, onBack = onBack) }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = margin, top = MoneyTheme.spacing.sm, end = margin, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
            content = content,
        )
        if (footer != null) Column(Modifier.padding(horizontal = margin, vertical = 12.dp)) { footer() }
    }
}

/** The colour each number has in the bar, wherever the bar is shown. */
@Composable
internal fun FourNumber.barColor(): Color = when (this) {
    FourNumber.Fixed -> MoneyTheme.colors.anchor
    FourNumber.Savings -> MoneyTheme.colors.champagne
    FourNumber.Investments -> MoneyTheme.colors.champagne.copy(alpha = 0.55f)
    FourNumber.GuiltFree -> MoneyTheme.colors.barMid
}

/** The month's pay cut into its four numbers; what is left empty has no place yet. */
@Composable
internal fun PayBar(state: NumbersState, modifier: Modifier = Modifier) {
    val m = state.current
    // Past the whole pay, the parts share the bar instead of running off it.
    val whole = maxOf(m.base.value, FourNumber.entries.sumOf { maxOf(0L, m.amount(it).value) }, 1L)
    SegmentBar(FourNumber.entries.map { BarSegment((m.amount(it).value.toFloat() / whole).coerceAtLeast(0f), it.barColor()) }, modifier, gap = 2.dp)
}

@Composable
internal fun NumbersOverview(state: NumbersState, today: LocalDate, onOpen: (FourNumber) -> Unit, onPlan: () -> Unit, onBack: () -> Unit) {
    val c = MoneyTheme.colors
    val m = state.current
    val left = m.left(FourNumber.GuiltFree)
    NumbersPage("Your four numbers", m.period.label, onBack) {
        item("hero") {
            Module(shape = MoneyTheme.shapes.xl) {
                Text(if (!state.hasPay) "Guilt-free spending" else if (left.value >= 0) "Guilt-free money left" else "Past your guilt-free money by", style = MoneyTheme.type.bodySm, color = c.muted)
                MoneyText(if (state.hasPay) left.abs() else m.guiltFree, MoneyTheme.type.metricHero, showPaise = false, color = if (left.value >= 0 || !state.hasPay) c.ink else c.negative, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
                PayBar(state)
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FourNumber.entries.forEach { n ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(MoneyTheme.shapes.full).then(Modifier.padding(0.dp))) { SegmentBar(listOf(BarSegment(1f, n.barColor())), height = 8.dp) }
                            Text(n.label(), style = MoneyTheme.type.bodySm, color = c.muted)
                        }
                    }
                }
                RowDivider(Modifier.padding(top = 12.dp))
                KeyValueRow(if (m.isEstimate) "Your usual pay" else "Take-home", m.base.formatInr(), divider = m.unplaced.value > 0)
                if (m.unplaced.value > 0) KeyValueRow("Not placed yet", m.unplaced.formatInr(), divider = false)
                Text(
                    when {
                        !state.hasPay -> "Add this month's income to see each number as a share of it."
                        m.isEstimate -> "${m.takeHome.formatInr()} has come in so far, so the shares use what you usually take home."
                        m.unplaced.value > 0 -> "Still in the bank: neither spent nor moved to savings or investments."
                        else -> "Every rupee that came in has a place."
                    },
                    style = MoneyTheme.type.bodySm, color = c.muted,
                )
            }
        }
        item("aside") {
            Module {
                ModuleHeader("Put away")
                listOf(state.savings, state.investments).forEachIndexed { i, p ->
                    Column(Modifier.fillMaxWidth().clip(MoneyTheme.shapes.md).clickable(role = Role.Button, onClickLabel = "Open ${p.number.label()}") { onOpen(p.number) }) {
                        NumberLine(state, p.number)
                        if (p.target.value > 0) BlockStack(p.blocks(), p.describe(), Modifier.padding(top = 8.dp), rowHeight = 20.dp)
                        Text(goalLine(p.next(), p.target), style = MoneyTheme.type.bodySm, color = c.muted, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
                    }
                    if (i == 0) RowDivider(Modifier.padding(vertical = 8.dp))
                }
            }
        }
        item("spending") {
            Module {
                ModuleHeader("Spent")
                listOf(FourNumber.Fixed, FourNumber.GuiltFree).forEachIndexed { i, n ->
                    Column(Modifier.fillMaxWidth().clip(MoneyTheme.shapes.md).clickable(role = Role.Button, onClickLabel = "Open ${n.label()}") { onOpen(n) }) {
                        NumberLine(state, n)
                        SpendTrack(state, n, today)
                    }
                    if (i == 0) RowDivider(Modifier.padding(vertical = 8.dp))
                }
            }
        }
        item("plan") {
            Module { NavRow("Change the plan", onPlan, subtitle = FourNumber.entries.joinToString(" · ") { "${it.label()} ${state.plan.percent(it)}%" }, divider = false) }
        }
    }
}

/** A number's name, its share of pay against the plan, and the amount. */
@Composable
private fun NumberLine(state: NumbersState, number: FourNumber) {
    val m = state.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(number.label(), style = MoneyTheme.type.bodyLg, color = MoneyTheme.colors.ink)
            m.share(number)?.let { Text("$it% of pay · plan ${m.plan.percent(number)}%", style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted) }
        }
        MoneyText(m.amount(number), MoneyTheme.type.metricCard, showPaise = false)
    }
}

@Composable
private fun SpendTrack(state: NumbersState, number: FourNumber, today: LocalDate) {
    val m = state.current
    val target = m.target(number)
    if (target.value <= 0) return
    val left = m.left(number)
    // Rent goes out on day one, so only the spending you choose day by day has a pace.
    val elapsed = (ChronoUnit.DAYS.between(m.period.start, today) + 1f) / (ChronoUnit.DAYS.between(m.period.start, m.period.end) + 1f)
    ProgressTrack(m.amount(number).value.toFloat() / target.value, Modifier.padding(top = 6.dp), pace = elapsed.takeIf { number == FourNumber.GuiltFree }, over = left.value < 0)
    Text(
        if (left.value >= 0) "${left.formatInr()} left of ${target.formatInr()}" else "${left.abs().formatInr()} over ${target.formatInr()}",
        style = MoneyTheme.type.bodySm, color = if (left.value < 0) MoneyTheme.colors.negative else MoneyTheme.colors.muted, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
    )
}

internal fun SetAsideProgress.blocks(extra: Paise = Paise.Zero): Float = if (target.value > 0) (amount + extra).value * 10f / target.value else 0f

private fun SetAsideProgress.describe() = "${number.label()}: ${amount.formatInr()} of a ${target.formatInr()} plan"

internal fun goalLine(goal: NextGoal, target: Paise): String = when (goal) {
    is NextGoal.Plan -> "${goal.gap.roundUp().formatInr()} more reaches your plan of ${target.formatInr()}"
    is NextGoal.Beat -> "Plan met. ${goal.gap.roundUp().formatInr()} more beats ${goal.month}, your best month"
    is NextGoal.Record -> "Your best month, ${goal.ahead.formatInr()} ahead of ${goal.month}"
    NextGoal.Open -> if (target.value > 0) "Plan met. Anything more stacks above the line" else "Set a share for this in the plan"
}

/** To the next whole rupee, so moving exactly the amount shown is enough. */
private fun Paise.roundUp() = Paise((value + 99) / 100 * 100)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SetAsideDetail(state: NumbersState, number: FourNumber, onMoveMoney: (Paise) -> Unit, onCount: (accountId: String, isBroker: Boolean) -> Unit, onBack: () -> Unit) {
    val c = MoneyTheme.colors
    val m = state.current
    val p = state.progress(number)
    var extraPaise by rememberSaveable(number) { mutableStateOf(0L) }
    val extra = Paise(extraPaise)
    val parts = state.parts(number)
    NumbersPage(number.label(), m.period.label, onBack) {
        item("blocks") {
            Module(shape = MoneyTheme.shapes.xl) {
                Text(m.share(number)?.let { "$it% of pay, plan ${m.plan.percent(number)}%" } ?: "This month", style = MoneyTheme.type.bodySm, color = c.muted)
                MoneyText(p.amount, MoneyTheme.type.metricHero, showPaise = false, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
                if (p.target.value > 0) {
                    BlockStack(p.blocks(), p.describe(), trying = p.blocks(extra), rowHeight = 30.dp)
                    Text("Each block is ${p.block.formatInr()}. Ten make your plan.", style = MoneyTheme.type.bodySm, color = c.muted, modifier = Modifier.padding(top = 8.dp))
                }
                Text(goalLine(p.next(extra), p.target), style = MoneyTheme.type.bodyMd, color = c.ink, modifier = Modifier.padding(top = 6.dp).easeSize())
            }
        }
        if (p.target.value > 0) item("try") {
            Module {
                ModuleHeader("Try adding", subtitle = "See what it does before you move it")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    trySteps(p.target).forEach { step ->
                        val on = extra == step
                        Pill("+${step.formatInr()}", { extraPaise = if (on) 0 else step.value }, Modifier.semantics { selected = on }, style = if (on) PillStyle.Primary else PillStyle.Secondary)
                    }
                }
                UnfoldWith(extra.takeIf { it.value > 0 }) { amount ->
                    val w = whatIf(state, number, amount)
                    Column(Modifier.padding(top = 10.dp)) {
                        w.share?.let { KeyValueRow("Share of pay", "$it%") }
                        w.daysCovered?.let { KeyValueRow("Covers fixed costs for", if (it == 1) "1 day" else "$it days") }
                        KeyValueRow("The same every month for a year", w.overAYear.formatInr())
                        KeyValueRow("Guilt-free left, if it comes from there", w.guiltFreeAfter.formatInr(), valueColor = if (w.guiltFreeAfter.value < 0) c.negative else c.ink, divider = false)
                        Pill(if (number == FourNumber.Savings) "Move ${amount.formatInr()}" else "Add an investment", { onMoveMoney(amount) }, Modifier.fillMaxWidth().padding(top = 10.dp), style = PillStyle.Primary, height = 44.dp)
                    }
                }
            }
        }
        if (p.towers.size > 1) item("months") {
            Module {
                ModuleHeader(
                    "Month by month", subtitle = "${p.total.formatInr()} in ${p.towers.size} months",
                    action = p.streak.takeIf { it > 1 }?.let { { StatusBadge("Plan met $it months running", Tone.Positive) } },
                )
                Skyline(
                    p.towers.map { SkylineBar(it.initial, it.amount.value.toFloat(), it.target.value.toFloat()) },
                    p.towers.joinToString(". ") { "${it.month} ${it.amount.formatInr()}${if (it.met) ", plan met" else ""}" },
                )
            }
        }
        item("parts") {
            Module {
                ModuleHeader("What counted")
                if (parts.isEmpty()) Text("Nothing moved here yet this month.", style = MoneyTheme.type.bodyMd, color = c.muted)
                val moved = m.movedToInvestments.takeIf { it.value > 0 }
                AnimatedRows(parts, key = { it.id }) { part, divider -> KeyValueRow(part.name, part.amount.formatInr(), divider = divider || moved != null) }
                if (moved != null) KeyValueRow(
                    if (number == FourNumber.Savings) "Then used to buy investments" else "Bought with this month's savings",
                    if (number == FourNumber.Savings) "−${moved.formatInr()}" else moved.formatInr(), divider = false,
                )
                val notes = listOfNotNull(
                    "${m.boughtFromEarlier.formatInr()} more was bought with money you put away in an earlier month, which counted then.".takeIf { number == FourNumber.Investments && m.boughtFromEarlier.value > 0 },
                    "${m.cameBack.formatInr()} came back to your bank from a deposit or a kuri. It isn't taken off.".takeIf { number == FourNumber.Savings && m.cameBack.value > 0 },
                    "${m.putBack.formatInr()} of matured money was put away again. It isn't new, so it isn't added.".takeIf { m.putBack.value > 0 },
                    if (number == FourNumber.Savings) "Counted when you move money to a fixed deposit, a broker, a kuri or a savings account. Money left in the bank doesn't count." else "Counted when you buy stocks, funds or bonds, pay a SIP, or add to EPF, PPF or gold. A rise in price doesn't count.",
                )
                notes.forEach { Text(it, style = MoneyTheme.type.bodySm, color = c.muted, modifier = Modifier.padding(top = 8.dp)) }
            }
        }
        if (number == FourNumber.Savings && state.everydayAccounts.isNotEmpty()) item("count") { CountAnother(state.everydayAccounts, onCount) }
    }
}

/** For a broker, or a savings account kept apart, that was added as an ordinary bank account. Its past transfers count at once. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CountAnother(accounts: List<EverydayAccount>, onCount: (accountId: String, isBroker: Boolean) -> Unit) {
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    Module {
        ModuleHeader("Is one of these a broker or savings account?", subtitle = "Pick it, and money you moved there counts, past months too")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { a -> Pill(a.name, { picked = if (picked == a.id) null else a.id }, Modifier.semantics { selected = picked == a.id }, style = if (picked == a.id) PillStyle.Primary else PillStyle.Secondary) }
        }
        UnfoldWith(accounts.firstOrNull { it.id == picked }) { account ->
            Column(Modifier.padding(top = 14.dp)) {
                Text("${account.name} is", style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("A broker account", { onCount(account.id, true); picked = null })
                    Pill("A savings account", { onCount(account.id, false); picked = null })
                }
                Text("You can change this later in Settings, under Accounts & categories.", style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
internal fun SpendingDetail(state: NumbersState, number: FourNumber, today: LocalDate, onMoveCategory: (name: String) -> Unit, onBack: () -> Unit) {
    val c = MoneyTheme.colors
    val m = state.current
    val parts = state.parts(number)
    val other = if (number == FourNumber.Fixed) FourNumber.GuiltFree else FourNumber.Fixed
    var opened by rememberSaveable(number) { mutableStateOf<String?>(null) }
    NumbersPage(number.label(), m.period.label, onBack) {
        item("total") {
            Module(shape = MoneyTheme.shapes.xl) {
                Text(m.share(number)?.let { "$it% of pay, plan ${m.plan.percent(number)}%" } ?: "This month", style = MoneyTheme.type.bodySm, color = c.muted)
                MoneyText(m.amount(number), MoneyTheme.type.metricHero, showPaise = false, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
                SpendTrack(state, number, today)
                state.numbers.recentShare(number)?.let { KeyValueRow("Average of the last 3 months", "$it%", divider = false) }
            }
        }
        item("parts") {
            Module {
                ModuleHeader("What is in it", subtitle = if (parts.isEmpty()) null else "Tap a category to move it to ${other.label().lowercase()}")
                if (parts.isEmpty()) Text("Nothing here yet this month.", style = MoneyTheme.type.bodyMd, color = c.muted)
                AnimatedRows(parts, key = { it.id }) { part, divider ->
                    val isLoan = part.id in state.loanIds
                    Column {
                        ListRow(
                            part.name, divider = false, subtitle = if (isLoan) "Repayment" else null,
                            modifier = if (isLoan) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "Move ${part.name}") { opened = if (opened == part.id) null else part.id },
                            trailing = { Text(part.amount.formatInr(), style = MoneyTheme.type.metricTable, color = c.ink) },
                        )
                        CollapsibleBody(opened == part.id) {
                            Pill("Move to ${other.label().lowercase()}", { opened = null; onMoveCategory(part.name) }, Modifier.padding(bottom = 12.dp))
                        }
                        if (divider) RowDivider()
                    }
                }
            }
        }
    }
}

/** The four shares. Guilt-free is what the others leave, so the plan always adds up. */
@Composable
internal fun PlanContent(plan: NumbersPlan, state: NumbersState, onChange: (FourNumber, Int) -> Unit, onSave: () -> Unit, onClose: () -> Unit) {
    val c = MoneyTheme.colors
    val base = state.current.base
    NumbersPage("Your plan", "Shares of take-home pay", onClose, footer = { Pill("Use this plan", onSave, Modifier.fillMaxWidth(), style = PillStyle.Primary, height = 44.dp) }) {
        item("bar") {
            Module(shape = MoneyTheme.shapes.xl) {
                Text("Left for guilt-free spending", style = MoneyTheme.type.bodySm, color = c.muted)
                if (base.value > 0) MoneyText(Paise(base.value * plan.guiltFree / 100), MoneyTheme.type.metricHero, showPaise = false, modifier = Modifier.padding(top = 6.dp))
                Text("${plan.guiltFree}% of pay. ${usualRange(FourNumber.GuiltFree)}", style = MoneyTheme.type.bodySm, color = c.muted, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
                SegmentBar(FourNumber.entries.map { BarSegment(plan.percent(it) / 100f, it.barColor()) }, gap = 2.dp)
            }
        }
        item("shares") {
            Module {
                val set = FourNumber.entries - FourNumber.GuiltFree
                set.forEachIndexed { i, n ->
                    val percent = plan.percent(n)
                    ListRow(
                        n.label(), subtitle = usualRange(n), divider = i < set.lastIndex,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill("−", { onChange(n, percent - 1) }, Modifier.alpha(if (percent > 0) 1f else 0.4f).semantics { contentDescriptionOf("Less for ${n.label()}") }, height = 40.dp)
                                Column(Modifier.widthIn(min = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("$percent%", style = MoneyTheme.type.metricCard, color = c.ink)
                                    if (base.value > 0) Text(Paise(base.value * percent / 100).formatInr(), style = MoneyTheme.type.metricTable, color = c.muted, textAlign = TextAlign.Center)
                                }
                                Pill("+", { onChange(n, percent + 1) }, Modifier.alpha(if (plan.guiltFree > 0) 1f else 0.4f).semantics { contentDescriptionOf("More for ${n.label()}") }, height = 40.dp)
                            }
                        },
                    )
                }
                Text("It applies from this month. Earlier months keep the plan they had.", style = MoneyTheme.type.bodySm, color = c.muted, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

private fun androidx.compose.ui.semantics.SemanticsPropertyReceiver.contentDescriptionOf(text: String) {
    this[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription] = listOf(text)
}

private fun usualRange(number: FourNumber) = when (number) {
    FourNumber.Fixed -> "Usually 50 to 60%"
    FourNumber.Savings, FourNumber.Investments -> "Usually 5 to 10%, more is better"
    FourNumber.GuiltFree -> "Usually 20 to 35%"
}
