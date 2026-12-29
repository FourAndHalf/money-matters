package com.moneymatters.app.core.budget

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.moneymatters.app.core.close.Period
import com.moneymatters.app.core.close.periodContaining
import com.moneymatters.app.core.invest.TDS_RECEIVABLE
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountGoal
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.CAPITAL_GAINS_ACCOUNT
import com.moneymatters.app.core.ledger.CountsAs
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.SUSPENSE_ACCOUNT
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.money.Paise
import java.time.LocalDate

/** The four shares of take-home pay that replace category budgets (docs/plan.html → P12). */
enum class FourNumber {
    Fixed, Savings, Investments, GuiltFree;

    /** Money put away: going past the plan is good news. For the other two it is overspending. */
    val isSetAside: Boolean get() = this == Savings || this == Investments
}

/** What share of take-home each number should get, in whole percent. What the first three leave is guilt-free, so they always add up. */
data class NumbersPlan(val fixed: Int, val savings: Int, val investments: Int) {
    val guiltFree: Int get() = 100 - fixed - savings - investments

    init {
        require(fixed >= 0 && savings >= 0 && investments >= 0 && guiltFree >= 0) { "The four numbers must add up to 100%" }
    }

    fun percent(number: FourNumber): Int = when (number) {
        FourNumber.Fixed -> fixed
        FourNumber.Savings -> savings
        FourNumber.Investments -> investments
        FourNumber.GuiltFree -> guiltFree
    }

    /** Sets one number, taking the change from (or giving it to) guilt-free. Null when guilt-free can't cover it. */
    fun with(number: FourNumber, percent: Int): NumbersPlan? = when {
        percent !in 0..100 -> null
        percent - percent(number) > guiltFree -> null
        else -> when (number) {
            FourNumber.Fixed -> copy(fixed = percent)
            FourNumber.Savings -> copy(savings = percent)
            FourNumber.Investments -> copy(investments = percent)
            FourNumber.GuiltFree -> null
        }
    }

    companion object {
        val Start = NumbersPlan(fixed = 55, savings = 10, investments = 10)
    }
}

/** A plan and the first day it applies. Kept by date, so changing it never rewrites which past months met theirs. */
@Entity(tableName = "number_plans")
data class NumbersPlanEntity(@PrimaryKey val effectiveFrom: String, val fixed: Int, val savings: Int, val investments: Int) {
    val plan: NumbersPlan get() = NumbersPlan(fixed, savings, investments)
}

/** The plan in force for a month starting on [start]: the latest one by then, or else the first ever made. */
fun List<NumbersPlanEntity>.planFor(start: LocalDate): NumbersPlan {
    val byDate = sortedBy { it.effectiveFrom }
    return (byDate.lastOrNull { it.effectiveFrom <= start.toString() } ?: byDate.firstOrNull())?.plan ?: NumbersPlan.Start
}

/**
 * What money moved into [account] counts as: the choice made for it, or else what its kind implies. A broker account, a
 * deposit, a kuri and an emergency fund are savings; holdings, and assets of no kind such as EPF or gold, are investments.
 */
fun effectiveCountsAs(account: AccountEntity): CountsAs {
    if (account.type != AccountType.Asset) return CountsAs.Everyday
    account.countsAs?.let { return it }
    return when (account.kind) {
        AccountKind.Broker, AccountKind.FixedDeposit, AccountKind.Kuri -> CountsAs.Savings
        AccountKind.Investment -> CountsAs.Investments
        AccountKind.Bank, AccountKind.Cash -> if (account.goal == AccountGoal.EmergencyFund) CountsAs.Savings else CountsAs.Everyday
        null -> if (account.name == TDS_RECEIVABLE || account.name == SUSPENSE_ACCOUNT) CountsAs.Everyday else CountsAs.Investments
        AccountKind.CreditCard, AccountKind.Loan -> CountsAs.Everyday
    }
}

/** One month measured. The amounts are never negative except spending in a month of refunds. */
data class MonthNumbers(
    val period: Period,
    val plan: NumbersPlan,
    val takeHome: Paise,
    /** What the percentages are of: take-home, or the usual pay while this month's is still coming in. */
    val base: Paise,
    val fixed: Paise,
    val savings: Paise,
    val investments: Paise,
    val guiltFree: Paise,
    /** Spending by category account, and loan repayments by loan account. */
    val spentOn: Map<String, Paise>,
    val fixedAccounts: Set<String>,
    /** New money by the account it went into. */
    val setAsideIn: Map<String, Paise>,
    /** Of this month's savings, what was then used to buy investments, so it shows there instead. */
    val movedToInvestments: Paise,
    /** Investments bought with money set aside in an earlier month, which counted then. */
    val boughtFromEarlier: Paise,
    /** Matured money put away again. It was saved once already, so it isn't new. */
    val putBack: Paise,
    /** Matured deposits and kuri payouts that reached an everyday account. */
    val cameBack: Paise,
) {
    val isEstimate: Boolean get() = base.value > takeHome.value

    fun amount(number: FourNumber): Paise = when (number) {
        FourNumber.Fixed -> fixed
        FourNumber.Savings -> savings
        FourNumber.Investments -> investments
        FourNumber.GuiltFree -> guiltFree
    }

    fun target(number: FourNumber): Paise = Paise(base.value * plan.percent(number) / 100)

    /** What is left of a number's share; negative once it is passed. */
    fun left(number: FourNumber): Paise = target(number) - amount(number)

    /** The number's share of [base] in whole percent, or null with no pay to measure against. */
    fun share(number: FourNumber): Int? = if (base.value > 0) Math.round(amount(number).value * 100.0 / base.value).toInt() else null

    fun metPlan(number: FourNumber): Boolean = target(number).value > 0 && left(number).value <= 0

    /** Pay that is neither spent nor put away: still sitting in an everyday account. */
    val unplaced: Paise get() = takeHome - fixed - savings - investments - guiltFree
}

/** Every month up to today's, oldest first; at most [MONTHS_KEPT]. The last one is still running. */
data class FourNumbers(val months: List<MonthNumbers>) {
    val current: MonthNumbers get() = months.last()
    val finished: List<MonthNumbers> get() = months.dropLast(1)

    /** Average share over up to three finished months that had pay; a yearly bill weighs less there than in its own month. */
    fun recentShare(number: FourNumber): Int? {
        val recent = finished.filter { it.base.value > 0 }.takeLast(3)
        val base = recent.sumOf { it.base.value }
        return if (base > 0) Math.round(recent.sumOf { it.amount(number).value } * 100.0 / base).toInt() else null
    }
}

const val MONTHS_KEPT = 13

/** A deposit that matured can wait this long in the bank and still count as put back, not as new savings. */
private const val PUT_BACK_WITHIN_DAYS = 31L

private class Tally(val period: Period) {
    var takeHome = 0L
    val spent = HashMap<String, Long>()
    val fixedAccounts = HashSet<String>()
    val into = HashMap<String, Long>()
    val setAside = HashMap(mapOf(CountsAs.Savings to 0L, CountsAs.Investments to 0L))
    var shifted = 0L
    var putBack = 0L
    var cameBack = 0L

    fun spend(accountId: String, amount: Long, isFixed: Boolean) {
        // A category belongs to one number; a loan's interest is told apart from the same category's other spending.
        spent.merge(accountId, amount, Long::plus)
        if (isFixed) fixedAccounts += accountId
    }
}

/**
 * Works out the four numbers from the books. [essentials] are the display names of the categories marked essential.
 *
 * - **Take-home** is income that reached an everyday account. Tax or EPF taken out of the same payslip was never in hand, and
 *   money from selling an investment or a deposit's own principal isn't pay.
 * - **Fixed** is essential spending and everything paid to a loan. **Guilt-free** is all other spending. A card counts when it is used, not when it is paid.
 * - **Savings and investments** count only new money that left an everyday account. Interest and growth don't count, moving money
 *   between two places it is already set aside in doesn't count twice, and taking it out again undoes it.
 */
fun fourNumbers(
    ledger: LedgerSnapshot,
    essentials: Set<String>,
    plans: List<NumbersPlanEntity>,
    today: LocalDate,
    monthStartDay: Int,
    statedTakeHome: Paise? = null,
): FourNumbers {
    val accounts = ledger.accounts.associateBy { it.id }
    val roles = ledger.accounts.associate { it.id to effectiveCountsAs(it) }
    val byTxn = ledger.postings.groupBy { it.transactionId }
    val booked = ledger.transactions.filter { it.status != TransactionStatus.Draft }.map { it to LocalDate.parse(it.date) }
        .filter { !it.second.isAfter(today) }.sortedBy { it.second }

    fun AccountEntity.isSpending() = type == AccountType.Expense || name == SUSPENSE_ACCOUNT
    fun AccountEntity.isLoan() = type == AccountType.Liability && kind != AccountKind.CreditCard
    fun AccountEntity.isEssential() = name.substringAfter(':') in essentials

    val current = periodContaining(today, monthStartDay)
    val tallies = LinkedHashMap<LocalDate, Tally>()
    var start = booked.firstOrNull()?.let { periodContaining(it.second, monthStartDay).start } ?: current.start
    while (!start.isAfter(current.start)) {
        tallies[start] = Tally(periodContaining(start, monthStartDay))
        start = start.plusMonths(1)
    }
    val kuriBalance = HashMap<String, Long>()
    // Matured money waiting in the bank: the day it came and what is left of it.
    val matured = ArrayDeque<Pair<LocalDate, Long>>()

    for ((t, date) in booked) {
        val month = tallies.getValue(periodContaining(date, monthStartDay).start)
        val legs = byTxn[t.id].orEmpty().mapNotNull { p -> accounts[p.accountId]?.let { it to (p.debitPaise ?: 0L) - (p.creditPaise ?: 0L) } }
        val setAsideLegs = legs.filter { (a, _) -> roles[a.id] != CountsAs.Everyday }
        val spending = legs.filter { (a, _) -> a.isSpending() }
        val income = -legs.filter { (a, _) -> a.type == AccountType.Income && a.name != CAPITAL_GAINS_ACCOUNT }.sumOf { it.second }
        val loan = legs.filter { (a, _) -> a.isLoan() }.sumOf { it.second }
        val everyday = legs.filter { (a, _) ->
            (a.type == AccountType.Asset || a.type == AccountType.Liability) && !a.isSpending() && !a.isLoan() && roles[a.id] == CountsAs.Everyday && a.name != TDS_RECEIVABLE
        }.sumOf { it.second }

        val pay = when {
            income > 0 && everyday > 0 -> minOf(income, everyday)
            income < 0 && everyday < 0 -> maxOf(income, everyday)
            else -> 0L
        }
        month.takeHome += pay
        val moved = everyday - pay

        // Tax and dues held back on a payslip never reached you, so they aren't spending either.
        val isPayslip = pay > 0 && moved <= 0
        if (!isPayslip) {
            if (loan > 0) legs.filter { it.first.isLoan() && it.second > 0 }.forEach { (a, amount) -> month.spend(a.id, amount, isFixed = true) }
            // Bought on a loan: it is paid for by the EMIs, which count as they are paid.
            var onLoan = if (loan < 0 && everyday <= 0) -loan else 0L
            for ((a, amount) in spending) {
                val financed = if (amount > 0) minOf(onLoan, amount) else 0L
                onLoan -= financed
                if (amount != financed) month.spend(a.id, amount - financed, isFixed = loan > 0 || a.isEssential())
            }
        }

        val net = setAsideLegs.sumOf { it.second }
        if (net > 0) {
            var fresh = minOf(net, maxOf(0L, -moved))
            for ((a, amount) in setAsideLegs) {
                if (amount <= 0 || fresh <= 0) continue
                var part = minOf(amount, fresh)
                fresh -= part
                if (a.kind == AccountKind.Kuri) {
                    // Once the payouts taken are more than what was paid in, instalments pay that back like a loan.
                    val repaid = minOf(part, maxOf(0L, -(kuriBalance[a.id] ?: 0L)))
                    if (repaid > 0) month.spend(a.id, repaid, isFixed = true)
                    part -= repaid
                } else {
                    while (matured.isNotEmpty() && matured.first().first.plusDays(PUT_BACK_WITHIN_DAYS).isBefore(date)) matured.removeFirst()
                    while (part > 0 && matured.isNotEmpty()) {
                        val (day, waiting) = matured.removeFirst()
                        val used = minOf(part, waiting)
                        part -= used
                        month.putBack += used
                        if (waiting > used) matured.addFirst(day to waiting - used)
                    }
                }
                if (part > 0) {
                    month.into.merge(a.id, part, Long::plus)
                    month.setAside.merge(roles.getValue(a.id), part, Long::plus)
                }
            }
        } else if (net < 0) {
            var out = minOf(-net, maxOf(0L, moved) + spending.sumOf { maxOf(0L, it.second) })
            for ((a, amount) in setAsideLegs) {
                if (amount >= 0 || out <= 0) continue
                var part = minOf(-amount, out)
                out -= part
                if (a.kind == AccountKind.FixedDeposit || a.kind == AccountKind.Kuri) {
                    // Money that ran its course isn't given up, so it doesn't undo the month. Breaking a deposit just made does.
                    val undone = if (a.kind == AccountKind.FixedDeposit) minOf(part, month.into[a.id] ?: 0L) else 0L
                    if (part > undone) matured.addLast(date to part - undone)
                    month.cameBack += part - undone
                    part = undone
                }
                if (part > 0) {
                    month.into.merge(a.id, -part, Long::plus)
                    month.setAside.merge(roles.getValue(a.id), -part, Long::plus)
                }
            }
        }
        val toSavings = setAsideLegs.filter { roles[it.first.id] == CountsAs.Savings }.sumOf { it.second }
        val toInvestments = net - toSavings
        month.shifted += minOf(maxOf(0L, -toSavings), maxOf(0L, toInvestments)) - minOf(maxOf(0L, toSavings), maxOf(0L, -toInvestments))
        setAsideLegs.filter { it.first.kind == AccountKind.Kuri }.forEach { (a, amount) -> kuriBalance.merge(a.id, amount, Long::plus) }
    }

    val all = tallies.values.toList()
    val months = all.mapIndexed { i, m ->
        val isCurrent = i == all.lastIndex
        val paid = all.subList(maxOf(0, i - 3), i).map { it.takeHome }.filter { it > 0 }
        val usual = if (paid.isNotEmpty()) paid.sum() / paid.size else statedTakeHome?.value ?: 0L
        val saved = maxOf(0L, m.setAside.getValue(CountsAs.Savings))
        val used = m.shifted.coerceIn(0L, saved)
        // A category carries both kinds only when a loan's interest shares it, which is then all fixed.
        fun spentWhere(isFixed: Boolean) = Paise(m.spent.filterKeys { (it in m.fixedAccounts) == isFixed }.values.sum())
        MonthNumbers(
            period = m.period, plan = plans.planFor(m.period.start), takeHome = Paise(maxOf(0L, m.takeHome)),
            base = Paise(if (isCurrent) maxOf(m.takeHome, usual) else maxOf(0L, m.takeHome)),
            fixed = spentWhere(true), savings = Paise(saved - used),
            investments = Paise(maxOf(0L, m.setAside.getValue(CountsAs.Investments)) + used), guiltFree = spentWhere(false),
            spentOn = m.spent.filterValues { it != 0L }.mapValues { Paise(it.value) }, fixedAccounts = m.fixedAccounts.toSet(),
            setAsideIn = m.into.filterValues { it > 0L }.mapValues { Paise(it.value) },
            movedToInvestments = Paise(used), boughtFromEarlier = Paise(maxOf(0L, m.shifted - used)), putBack = Paise(m.putBack), cameBack = Paise(m.cameBack),
        )
    }
    return FourNumbers(months.takeLast(MONTHS_KEPT))
}
