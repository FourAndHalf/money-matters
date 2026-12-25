package com.moneymatters.app.feature.dashboard

import com.moneymatters.app.core.budget.BudgetPeriod
import com.moneymatters.app.core.budget.DateRange
import com.moneymatters.app.core.close.Period
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.feature.budgets.BudgetRow
import com.moneymatters.app.feature.budgets.BudgetsState
import com.moneymatters.app.feature.invest.InvestState
import com.moneymatters.app.feature.invest.SipRow
import com.moneymatters.app.feature.loans.LoanRow
import com.moneymatters.app.feature.loans.LoansState
import com.moneymatters.app.feature.transactions.DayGroup
import com.moneymatters.app.feature.transactions.TransactionSummary
import com.moneymatters.app.feature.transactions.TransactionsState
import com.moneymatters.app.feature.transactions.TxnStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NeedsYouTest {

    private val today = LocalDate.of(2026, 10, 20)

    private fun txn(id: String, status: TxnStatus = TxnStatus.Posted, uncategorized: Boolean = false) =
        TransactionSummary(id, "S", "Swiggy", "Dining", "HDFC Bank", (-486).rupees, status, emptyList(), uncategorized = uncategorized)

    private fun entries(vararg items: TransactionSummary, date: LocalDate = LocalDate.of(2026, 9, 12)) = TransactionsState(listOf(DayGroup("12 Sep", items.toList(), date)), emptyList())

    private fun loan(id: String, due: LocalDate?, owed: Int = 3_00_000) = LoanRow(
        id, "Car loan", 900, 9_500.rupees, 5_00_000.rupees, owed.rupees, 2_00_000.rupees, 40_000.rupees, due, false, 30, 20_000.rupees, due, "HDFC Bank", 7_000.rupees, 2_500.rupees,
    )

    private fun loans(vararg rows: LoanRow) = LoansState(rows.toList(), emptyMap())

    private fun invest(vararg sips: SipRow) = InvestState(emptyList(), 0.rupees, 0.rupees, 0.rupees, null, null, 0, emptyMap(), sips = sips.toList())

    private fun budget(name: String, spent: Int, cap: Int = 5_000) = BudgetRow(
        name, name, name, BudgetPeriod.Monthly, DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)), cap.rupees, spent.rupees, (cap - spent).rupees,
        spent.toFloat() / cap, 0.6f, BudgetPace.OnPace, null,
    )

    private fun budgets(vararg rows: BudgetRow) = BudgetsState(rows.toList(), 0.rupees, 0.rupees)

    @Test fun `with nothing waiting there is nothing to show`() {
        assertTrue(needsYouItems(today, entries(txn("a")), loans(loan("l", today.plusDays(20))), invest(SipRow("s", "Index", 5_000.rupees, "monthly", null, 0, 0, false)), budgets(budget("Dining", 4_000))).isEmpty())
    }

    @Test fun `late money comes first, then money about to leave, then the rest`() {
        val items = needsYouItems(
            today, entries(txn("a", TxnStatus.Draft), txn("b", uncategorized = true)),
            loans(loan("soon", today.plusDays(1)), loan("late", today.minusDays(3))),
            invest(SipRow("s", "Index", 5_000.rupees, "monthly", null, 1, 0, false)),
            budgets(budget("Dining", 6_200)), periodToClose = Period(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30)),
        )
        assertEquals(
            listOf(NeedsYouTarget.Loan("late"), NeedsYouTarget.Loan("soon"), NeedsYouTarget.Sip("s"), NeedsYouTarget.Budgets, NeedsYouTarget.Uncategorized, NeedsYouTarget.Drafts, NeedsYouTarget.Close),
            items.map { it.target },
        )
        assertEquals("₹9,500 was due 3 days ago", items[0].detail)
        assertEquals("Tomorrow", items[1].badge)
        assertEquals("₹1,200 more than ₹5,000", items[3].detail)
    }

    @Test fun `an EMI shows from five days ahead, and never once the loan is cleared`() {
        fun shown(row: LoanRow) = needsYouItems(today, entries(), loans(row)).size
        assertEquals(0, shown(loan("l", today.plusDays(6))))
        assertEquals(1, shown(loan("l", today.plusDays(5))))
        assertEquals(0, shown(loan("l", today, owed = 0)))
    }

    @Test fun `an ended SIP asks for nothing, however many it missed`() {
        assertTrue(needsYouItems(today, entries(), invest = invest(SipRow("s", "Index", 5_000.rupees, "monthly", null, 2, 3, true))).isEmpty())
    }

    @Test fun `a month from before the first entry is not offered for closing`() {
        val september = Period(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))
        assertTrue(needsYouItems(today, TransactionsState(emptyList(), emptyList()), periodToClose = september).isEmpty())
        assertTrue(needsYouItems(today, entries(txn("a"), date = LocalDate.of(2026, 10, 2)), periodToClose = september).isEmpty())
        assertEquals("September 2026 can be closed", needsYouItems(today, entries(txn("a")), periodToClose = september).single().title)
    }
}
