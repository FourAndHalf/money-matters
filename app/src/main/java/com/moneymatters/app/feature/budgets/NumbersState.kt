package com.moneymatters.app.feature.budgets

import androidx.compose.runtime.Immutable
import com.moneymatters.app.core.budget.FourNumber
import com.moneymatters.app.core.budget.FourNumbers
import com.moneymatters.app.core.budget.MonthNumbers
import com.moneymatters.app.core.budget.NumbersPlan
import com.moneymatters.app.core.budget.NumbersPlanEntity
import com.moneymatters.app.core.budget.effectiveCountsAs
import com.moneymatters.app.core.budget.fourNumbers
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.CountsAs
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.feature.books.displayName
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

fun FourNumber.label() = when (this) {
    FourNumber.Fixed -> "Fixed costs"
    FourNumber.Savings -> "Savings"
    FourNumber.Investments -> "Investments"
    FourNumber.GuiltFree -> "Guilt-free"
}

/** What to aim for next: always a real amount, never praise. */
sealed interface NextGoal {
    /** [gap] more reaches the plan. */
    data class Plan(val gap: Paise) : NextGoal

    /** The plan is met; [gap] more beats [month], the best so far. */
    data class Beat(val gap: Paise, val month: String) : NextGoal

    /** Already the best month, [ahead] of [month]. */
    data class Record(val ahead: Paise, val month: String) : NextGoal

    /** The plan is met and there is no earlier month to compare with. */
    data object Open : NextGoal
}

/** One month in the row of towers. */
@Immutable
data class Tower(val month: String, val initial: String, val amount: Paise, val target: Paise) {
    val met: Boolean get() = target.value > 0 && amount.value >= target.value
}

/** How one of the two set-aside numbers is going, this month and over the last twelve. */
@Immutable
data class SetAsideProgress(
    val number: FourNumber,
    val amount: Paise,
    val target: Paise,
    val best: Tower?,
    /** Months in a row that met the plan. The running month adds to it once it does, and can't break it before it ends. */
    val streak: Int,
    val towers: List<Tower>,
) {
    val metPlan: Boolean get() = target.value > 0 && amount.value >= target.value
    val total: Paise get() = Paise(towers.sumOf { it.amount.value })

    /** What a block is worth: ten of them make the plan. */
    val block: Paise get() = Paise(target.value / 10)

    /** The next thing worth reaching with [extra] added. */
    fun next(extra: Paise = Paise.Zero): NextGoal {
        val now = amount + extra
        return when {
            now.value < target.value -> NextGoal.Plan(target - now)
            best == null || best.amount.value == 0L -> NextGoal.Open
            now.value <= best.amount.value -> NextGoal.Beat(best.amount - now + Paise(1), best.month)
            else -> NextGoal.Record(now - best.amount, best.month)
        }
    }
}

fun setAsideProgress(numbers: FourNumbers, number: FourNumber): SetAsideProgress {
    val towers = numbers.months.takeLast(12).map { m ->
        val name = m.period.start.month
        Tower(name.getDisplayName(TextStyle.FULL, Locale.ENGLISH), name.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), m.amount(number), m.target(number))
    }
    val current = numbers.current
    val run = numbers.finished.reversed().takeWhile { it.metPlan(number) }.size
    return SetAsideProgress(
        number, current.amount(number), current.target(number), best = towers.dropLast(1).filter { it.amount.value > 0 }.maxByOrNull { it.amount.value },
        streak = run + if (current.metPlan(number)) 1 else 0, towers = towers,
    )
}

/** Three round amounts to try adding, sized to the plan so they are worth moving but easy to spare. */
fun trySteps(target: Paise): List<Paise> {
    val rupees = target.value / 100
    val step = listOf(5_000L, 2_000L, 1_000L, 500L, 200L).firstOrNull { it * 8 <= rupees } ?: 100L
    return listOf(step, step * 2, step * 5).map { Paise(it * 100) }
}

/** What adding [extra] to a set-aside number would do, all from this month's own figures. */
@Immutable
data class WhatIf(
    val extra: Paise,
    val share: Int?,
    val guiltFreeAfter: Paise,
    /** Days of fixed costs the month's savings would then cover; null for investments, or with no fixed costs yet. */
    val daysCovered: Int?,
    /** The month's figure kept up for a year. No growth is assumed. */
    val overAYear: Paise,
)

fun whatIf(state: NumbersState, number: FourNumber, extra: Paise): WhatIf {
    val m = state.current
    val after = m.amount(number) + extra
    val fixed = state.usualFixed.value
    return WhatIf(
        extra, if (m.base.value > 0) Math.round(after.value * 100.0 / m.base.value).toInt() else null, m.left(FourNumber.GuiltFree) - extra,
        if (number == FourNumber.Savings && fixed > 0) (after.value * 30 / fixed).toInt() else null, Paise(after.value * 12),
    )
}

@Immutable
data class NamedAmount(val id: String, val name: String, val amount: Paise)

/** An everyday account that could count as money set aside, if its owner says so. */
@Immutable
data class EverydayAccount(val id: String, val name: String)

@Immutable
data class NumbersState(
    val numbers: FourNumbers,
    val savings: SetAsideProgress,
    val investments: SetAsideProgress,
    val names: Map<String, String>,
    val loanIds: Set<String>,
    val everydayAccounts: List<EverydayAccount>,
    /** The account a transfer into savings most likely goes to: the last one used that can simply be paid into. */
    val usualSavingsAccount: String?,
    /** Accounts whose money counts as investments; the rest that hold money set aside count as savings. */
    val investmentIds: Set<String> = emptySet(),
) {
    val current: MonthNumbers get() = numbers.current
    val plan: NumbersPlan get() = current.plan
    val hasPay: Boolean get() = current.base.value > 0

    /** A month's fixed costs: the recent average, or this month's plan before there is one. */
    val usualFixed: Paise
        get() = numbers.finished.takeLast(3).map { it.fixed.value }.filter { it > 0 }.let { if (it.isEmpty()) current.target(FourNumber.Fixed) else Paise(it.sum() / it.size) }

    fun progress(number: FourNumber): SetAsideProgress = if (number == FourNumber.Savings) savings else investments

    /** What makes up a number this month, largest first. */
    fun parts(number: FourNumber): List<NamedAmount> {
        val m = current
        val amounts = when (number) {
            FourNumber.Fixed -> m.spentOn.filterKeys { it in m.fixedAccounts }
            FourNumber.GuiltFree -> m.spentOn.filterKeys { it !in m.fixedAccounts }
            else -> m.setAsideIn.filterKeys { (it in investmentIds) == (number == FourNumber.Investments) }
        }
        return amounts.map { (id, amount) -> NamedAmount(id, names[id] ?: "Deleted account", amount) }.sortedByDescending { it.amount.value }
    }
}

fun buildNumbers(
    ledger: LedgerSnapshot, plans: List<NumbersPlanEntity>, essentials: Set<String>, today: LocalDate, monthStartDay: Int, statedTakeHome: Paise? = null,
): NumbersState {
    val numbers = fourNumbers(ledger, essentials, plans, today, monthStartDay, statedTakeHome)
    val roles = ledger.accounts.associateWith { effectiveCountsAs(it) }
    val payable = roles.filter { (a, role) -> role == CountsAs.Savings && !a.isArchived && a.kind in setOf(AccountKind.Broker, AccountKind.Bank, AccountKind.Cash) }.keys.map { it.id }.toSet()
    val dates = ledger.transactions.associate { it.id to it.date }
    return NumbersState(
        numbers, setAsideProgress(numbers, FourNumber.Savings), setAsideProgress(numbers, FourNumber.Investments),
        names = ledger.accounts.associate { it.id to it.displayName() },
        loanIds = ledger.accounts.filter { it.kind == AccountKind.Loan || it.kind == AccountKind.Kuri }.map { it.id }.toSet(),
        everydayAccounts = roles.filter { (a, role) -> role == CountsAs.Everyday && !a.isArchived && a.kind in setOf(AccountKind.Bank, AccountKind.Cash) }.keys
            .map { EverydayAccount(it.id, it.displayName()) }.sortedBy { it.name.lowercase() },
        usualSavingsAccount = ledger.postings.filter { it.accountId in payable && it.debitPaise != null }.maxByOrNull { dates[it.transactionId].orEmpty() }?.accountId ?: payable.firstOrNull(),
        investmentIds = roles.filterValues { it == CountsAs.Investments }.keys.map { it.id }.toSet(),
    )
}
