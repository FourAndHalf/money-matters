package com.moneymatters.app.feature.dashboard

import androidx.compose.runtime.Immutable
import com.moneymatters.app.core.close.Period
import com.moneymatters.app.core.budget.FourNumber
import com.moneymatters.app.feature.budgets.NumbersState
import com.moneymatters.app.feature.invest.InvestState
import com.moneymatters.app.feature.kuri.KuriState
import com.moneymatters.app.feature.loans.LoansState
import com.moneymatters.app.feature.recurring.RecurringRow
import com.moneymatters.app.feature.transactions.TransactionsState
import com.moneymatters.app.feature.transactions.TxnStatus
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.components.Tone
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The page that settles an [NeedsYouItem]. */
sealed interface NeedsYouTarget {
    data class Loan(val accountId: String) : NeedsYouTarget
    data class Sip(val planId: String) : NeedsYouTarget
    data object Numbers : NeedsYouTarget
    data class Kuri(val accountId: String) : NeedsYouTarget
    data object Uncategorized : NeedsYouTarget
    data object Drafts : NeedsYouTarget
    data object Prices : NeedsYouTarget
    data object Recurring : NeedsYouTarget
    data object Close : NeedsYouTarget
}

/** One thing waiting for its owner: what it is, why it matters, and where it is settled. */
@Immutable
data class NeedsYouItem(val title: String, val detail: String, val badge: String, val tone: Tone, val target: NeedsYouTarget)

/** An EMI shows up this many days ahead, so there is time to move money for it. */
private const val EMI_NOTICE_DAYS = 5L

/**
 * Everything waiting for its owner, most pressing first: money that is late, then money about to leave, then
 * overspending, then entries the books don't count yet, then housekeeping. Empty when there is nothing to do.
 */
fun needsYouItems(
    today: LocalDate,
    transactions: TransactionsState,
    loans: LoansState? = null,
    invest: InvestState? = null,
    numbers: NumbersState? = null,
    recurring: List<RecurringRow> = emptyList(),
    periodToClose: Period? = null,
    kuri: KuriState? = null,
): List<NeedsYouItem> {
    val late = mutableListOf<NeedsYouItem>()
    val soon = mutableListOf<NeedsYouItem>()

    loans?.rows.orEmpty().filter { !it.isCleared && it.nextDue != null }.sortedBy { it.nextDue }.forEach { loan ->
        val days = ChronoUnit.DAYS.between(today, loan.nextDue)
        val target = NeedsYouTarget.Loan(loan.accountId)
        when {
            days < 0 -> late += NeedsYouItem("${loan.name} EMI", "${loan.emi.formatInr()} was due ${count(-days, "day")} ago", "Overdue", Tone.Negative, target)
            days <= EMI_NOTICE_DAYS -> soon += NeedsYouItem("${loan.name} EMI", "${loan.emi.formatInr()} from ${loan.payFromName}", dueIn(days), Tone.Warning, target)
        }
    }
    invest?.sips.orEmpty().filter { !it.ended }.forEach { sip ->
        val target = NeedsYouTarget.Sip(sip.planId)
        val detail = "${sip.amount.formatInr()} each · mark it paid or skipped"
        when {
            sip.missedCount > 0 -> late += NeedsYouItem("${sip.fundName} SIP", detail, "${sip.missedCount} missed", Tone.Negative, target)
            sip.dueCount > 0 -> soon += NeedsYouItem("${sip.fundName} SIP", detail, "${sip.dueCount} due", Tone.Warning, target)
        }
    }

    kuri?.rows.orEmpty().filter { it.due.isNotEmpty() }.forEach { k ->
        val weeks = k.due.size
        late += NeedsYouItem("${k.name}: ${if (weeks == 1) "week ${k.due.single()}" else "$weeks weeks"} to pay", Paise(k.weekly.value * weeks).formatInr(), "Due", Tone.Negative, NeedsYouTarget.Kuri(k.accountId))
    }

    val rest = buildList {
        // Only the spending numbers can go over; more put away than planned is never a problem.
        numbers?.takeIf { it.hasPay }?.current?.let { m ->
            listOf(FourNumber.Fixed, FourNumber.GuiltFree).filter { m.left(it).value < 0 }.forEach { n ->
                add(NeedsYouItem(if (n == FourNumber.Fixed) "Fixed costs are over your plan" else "Guilt-free spending is over your plan", "${m.left(n).abs().formatInr()} more than ${m.target(n).formatInr()}", "Over", Tone.Negative, NeedsYouTarget.Numbers))
            }
        }
        val entries = transactions.groups.flatMap { it.items }
        val uncategorized = entries.count { it.uncategorized }
        if (uncategorized > 0) add(NeedsYouItem("${entryCount(uncategorized)} to categorize", "Your spending isn't complete without them", "Sort", Tone.Info, NeedsYouTarget.Uncategorized))
        val drafts = entries.count { it.status == TxnStatus.Draft }
        if (drafts > 0) add(NeedsYouItem("$drafts ${if (drafts == 1) "draft" else "drafts"} waiting", "Not counted in any balance until posted", "Draft", Tone.Info, NeedsYouTarget.Drafts))
        val prices = invest?.prices?.attentionCount ?: 0
        if (prices > 0) add(NeedsYouItem("$prices ${if (prices == 1) "price" else "prices"} to review", "Your portfolio's value depends on them", "Review", Tone.Warning, NeedsYouTarget.Prices))
        val broken = recurring.count { it.isActive && it.needsAttention }
        if (broken > 0) add(NeedsYouItem("$broken recurring ${if (broken == 1) "entry" else "entries"} can't book", "An account it uses was archived or deleted", "Fix", Tone.Warning, NeedsYouTarget.Recurring))
        // A month from before the first entry has nothing in it to close.
        val firstEntry = transactions.groups.mapNotNull { it.date }.minOrNull()
        if (periodToClose != null && firstEntry != null && !firstEntry.isAfter(periodToClose.end)) {
            add(NeedsYouItem("${periodToClose.label} can be closed", "Check the balances, then lock the month", "Close", Tone.Info, NeedsYouTarget.Close))
        }
    }
    return late + soon + rest
}

private fun count(n: Long, noun: String) = "$n $noun${if (n == 1L) "" else "s"}"

private fun entryCount(n: Int) = "$n ${if (n == 1) "entry" else "entries"}"

private fun dueIn(days: Long) = when (days) {
    0L -> "Due today"
    1L -> "Tomorrow"
    else -> "In $days days"
}
