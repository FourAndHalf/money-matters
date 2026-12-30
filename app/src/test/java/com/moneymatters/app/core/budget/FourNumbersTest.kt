package com.moneymatters.app.core.budget

import com.moneymatters.app.core.invest.TDS_RECEIVABLE
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountGoal
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.CountsAs
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.PostingEntity
import com.moneymatters.app.core.ledger.TransactionEntity
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.rupees
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FourNumbersTest {
    private fun asset(id: String, kind: AccountKind?, name: String = id, countsAs: CountsAs? = null, goal: AccountGoal? = null) = AccountEntity(id, name, AccountType.Asset, kind = kind, countsAs = countsAs, goal = goal)
    private fun income(id: String, name: String) = AccountEntity(id, name, AccountType.Income)
    private fun expense(id: String, name: String) = AccountEntity(id, name, AccountType.Expense)

    private val accounts = listOf(
        asset("bank", AccountKind.Bank), asset("broker", AccountKind.Broker), asset("fd", AccountKind.FixedDeposit), asset("fd2", AccountKind.FixedDeposit),
        asset("stock", AccountKind.Investment), asset("epf", null), asset("kuri", AccountKind.Kuri), asset("tds", null, TDS_RECEIVABLE),
        AccountEntity("card", "card", AccountType.Liability, kind = AccountKind.CreditCard), AccountEntity("loan", "loan", AccountType.Liability, kind = AccountKind.Loan),
        income("salary", "Income:Salary"), income("interest", "Income:Interest"), income("gains", "Income:Capital Gains"),
        expense("rent", "Expenses:Rent"), expense("dining", "Expenses:Dining"), expense("tax", "Expenses:Tax"), expense("loanint", "Expenses:Interest"),
        AccountEntity("opening", "Equity:Opening", AccountType.Equity),
    )
    private val today = LocalDate.of(2026, 10, 20)

    /** One entry: positive amounts are debits, negative are credits, in rupees. */
    private class Entry(val date: String, val legs: List<Pair<String, Int>>, val status: TransactionStatus = TransactionStatus.Posted)
    private fun on(date: String, vararg legs: Pair<String, Int>) = Entry(date, legs.toList()).also { check(legs.sumOf { it.second } == 0) }

    private fun measure(vararg entries: Entry, accounts: List<AccountEntity> = this.accounts, plans: List<NumbersPlanEntity> = emptyList(), stated: Paise? = null, startDay: Int = 1): FourNumbers {
        val txns = entries.mapIndexed { i, e -> TransactionEntity("t$i", e.date, "x", null, e.status) }
        val posts = entries.flatMapIndexed { i, e -> e.legs.map { (a, r) -> PostingEntity(transactionId = "t$i", accountId = a, debitPaise = if (r > 0) r * 100L else null, creditPaise = if (r < 0) -r * 100L else null) } }
        return fourNumbers(LedgerSnapshot(accounts, txns, posts, emptyList()), setOf("Rent"), plans, today, startDay, stated)
    }

    private fun MonthNumbers.assertNumbers(fixed: Int, savings: Int, investments: Int, guiltFree: Int) =
        assertEquals(listOf(fixed, savings, investments, guiltFree).map { it.rupees }, FourNumber.entries.map { amount(it) })

    private val pay = on("2026-10-01", "bank" to 100_000, "salary" to -100_000)

    @Test fun `a plain month splits into the four, and the rest is not placed`() {
        val m = measure(pay, on("2026-10-02", "rent" to 30_000, "bank" to -30_000), on("2026-10-03", "dining" to 5_000, "card" to -5_000), on("2026-10-04", "fd" to 10_000, "bank" to -10_000), on("2026-10-05", "stock" to 8_000, "bank" to -8_000)).current
        m.assertNumbers(30_000, 10_000, 8_000, 5_000)
        assertEquals(47_000.rupees, m.unplaced)
        assertEquals(30, m.share(FourNumber.Fixed))
        assertEquals(20_000.rupees, m.left(FourNumber.GuiltFree))
    }

    @Test fun `money left in the bank is not savings, and paying a card is not spending twice`() {
        measure(pay, on("2026-10-03", "dining" to 5_000, "card" to -5_000), on("2026-10-10", "card" to 5_000, "bank" to -5_000)).current.assertNumbers(0, 0, 0, 5_000)
    }

    @Test fun `money sent to the broker is savings, and moves to investments once it buys something`() {
        val sent = on("2026-10-04", "broker" to 20_000, "bank" to -20_000)
        measure(pay, sent).current.assertNumbers(0, 20_000, 0, 0)
        val m = measure(pay, sent, on("2026-10-06", "stock" to 12_000, "broker" to -12_000)).current
        m.assertNumbers(0, 8_000, 12_000, 0)
        assertEquals(12_000.rupees, m.movedToInvestments)
    }

    @Test fun `stocks bought with money sent to the broker last month don't count twice`() {
        val n = measure(on("2026-09-01", "bank" to 100_000, "salary" to -100_000), on("2026-09-04", "broker" to 20_000, "bank" to -20_000), pay, on("2026-10-06", "stock" to 12_000, "broker" to -12_000))
        n.finished.single().assertNumbers(0, 20_000, 0, 0)
        n.current.assertNumbers(0, 0, 0, 0)
        assertEquals(12_000.rupees, n.current.boughtFromEarlier)
    }

    @Test fun `marking a bank account as a broker counts its past transfers`() {
        val entries = arrayOf(on("2026-09-01", "bank" to 50_000, "salary" to -50_000), on("2026-09-04", "zerodha" to 9_000, "bank" to -9_000))
        measure(*entries, accounts = accounts + asset("zerodha", AccountKind.Bank)).finished.single().assertNumbers(0, 0, 0, 0)
        measure(*entries, accounts = accounts + asset("zerodha", AccountKind.Broker)).finished.single().assertNumbers(0, 9_000, 0, 0)
        measure(*entries, accounts = accounts + asset("zerodha", AccountKind.Bank, countsAs = CountsAs.Savings)).finished.single().assertNumbers(0, 9_000, 0, 0)
    }

    @Test fun `interest and gains kept inside don't count, only new money does`() {
        val m = measure(pay, on("2026-10-05", "fd" to 700, "interest" to -700), on("2026-10-08", "broker" to 15_000, "stock" to -10_000, "gains" to -5_000)).current
        m.assertNumbers(0, 0, 0, 0)
        assertEquals(100_000.rupees, m.takeHome)
    }

    @Test fun `taking savings back out undoes them, but never below nothing`() {
        val sent = on("2026-10-04", "broker" to 20_000, "bank" to -20_000)
        measure(pay, sent, on("2026-10-06", "bank" to 5_000, "broker" to -5_000)).current.assertNumbers(0, 15_000, 0, 0)
        measure(pay, on("2026-10-06", "bank" to 5_000, "broker" to -5_000)).current.assertNumbers(0, 0, 0, 0)
    }

    @Test fun `a matured deposit doesn't undo the month, isn't pay, and putting it back isn't new`() {
        val matured = on("2026-10-05", "bank" to 53_000, "fd" to -50_000, "interest" to -3_000)
        val opening = on("2026-01-01", "fd" to 50_000, "opening" to -50_000)
        val m = measure(opening, pay, on("2026-10-02", "broker" to 4_000, "bank" to -4_000), matured, on("2026-10-08", "fd2" to 60_000, "bank" to -60_000)).current
        assertEquals(103_000.rupees, m.takeHome)
        assertEquals(50_000.rupees, m.cameBack)
        assertEquals(50_000.rupees, m.putBack)
        m.assertNumbers(0, 14_000, 0, 0) // 4,000 to the broker and the 10,000 added to the old deposit
    }

    @Test fun `a deposit opened and broken in the same month counts for nothing`() {
        measure(pay, on("2026-10-04", "fd" to 20_000, "bank" to -20_000), on("2026-10-09", "bank" to 20_000, "fd" to -20_000)).current.assertNumbers(0, 0, 0, 0)
    }

    @Test fun `a whole EMI is fixed, with its interest, and a loan arriving isn't pay`() {
        val m = measure(pay, on("2026-10-05", "loan" to 7_000, "loanint" to 2_500, "bank" to -9_500), on("2026-10-07", "bank" to 200_000, "loan" to -200_000)).current
        m.assertNumbers(9_500, 0, 0, 0)
        assertEquals(100_000.rupees, m.takeHome)
    }

    @Test fun `a payslip counts what reached the bank, not the tax and EPF held back`() {
        val m = measure(on("2026-10-01", "bank" to 80_000, "tax" to 12_000, "epf" to 8_000, "salary" to -100_000)).current
        assertEquals(80_000.rupees, m.takeHome)
        m.assertNumbers(0, 0, 0, 0)
    }

    @Test fun `a refund lowers what was spent`() {
        measure(pay, on("2026-10-03", "dining" to 5_000, "bank" to -5_000), on("2026-10-09", "bank" to 1_200, "dining" to -1_200)).current.assertNumbers(0, 0, 0, 3_800)
    }

    @Test fun `kuri instalments are savings until its payouts are more than was paid in, and then they repay`() {
        val m = measure(pay, on("2026-10-02", "kuri" to 3_000, "bank" to -3_000), on("2026-10-05", "bank" to 10_000, "kuri" to -10_000), on("2026-10-09", "kuri" to 3_000, "bank" to -3_000)).current
        m.assertNumbers(3_000, 3_000, 0, 0)
        assertEquals(10_000.rupees, m.cameBack)
        assertEquals(100_000.rupees, m.takeHome)
    }

    @Test fun `before pay is in, the shares use the usual pay, and a finished month never does`() {
        val n = measure(on("2026-08-01", "bank" to 80_000, "salary" to -80_000), on("2026-09-01", "bank" to 100_000, "salary" to -100_000), on("2026-10-02", "rent" to 9_000, "bank" to -9_000))
        assertTrue(n.current.isEstimate)
        assertEquals(90_000.rupees, n.current.base)
        assertEquals(10, n.current.share(FourNumber.Fixed))
        assertFalse(n.finished.any { it.isEstimate })
        assertEquals(70_000.rupees, measure(on("2026-10-02", "rent" to 9_000, "bank" to -9_000), stated = 70_000.rupees).current.base)
        assertNull(measure(on("2026-10-02", "rent" to 9_000, "bank" to -9_000)).current.share(FourNumber.Fixed))
    }

    @Test fun `each month keeps the plan it had`() {
        val plans = listOf(NumbersPlanEntity("2026-09-01", 60, 5, 5), NumbersPlanEntity("2026-10-01", 50, 15, 10))
        val n = measure(on("2026-08-01", "bank" to 1_000, "salary" to -1_000), pay, plans = plans)
        assertEquals(listOf(30, 30, 25), n.months.map { it.plan.guiltFree })
    }

    @Test fun `drafts and later dates are left out, and months follow the first day chosen`() {
        val n = measure(pay, on("2026-10-25", "rent" to 9_000, "bank" to -9_000), Entry("2026-10-04", listOf("rent" to 9_000, "bank" to -9_000), TransactionStatus.Draft))
        n.current.assertNumbers(0, 0, 0, 0)
        assertEquals(LocalDate.of(2026, 9, 25), measure(pay, startDay = 25).current.period.start)
    }

    @Test fun `every set-aside amount shown adds up to its number`() {
        val m = measure(pay, on("2026-10-04", "broker" to 20_000, "bank" to -20_000), on("2026-10-06", "stock" to 12_000, "broker" to -12_000), on("2026-10-08", "epf" to 3_000, "bank" to -3_000)).current
        assertEquals(m.savings + m.investments, Paise(m.setAsideIn.values.sumOf { it.value }))
    }

    @Test fun `what an account counts as follows its kind until it is changed`() {
        assertEquals(CountsAs.Savings, effectiveCountsAs(asset("a", AccountKind.Bank, goal = AccountGoal.EmergencyFund)))
        assertEquals(CountsAs.Everyday, effectiveCountsAs(asset("a", AccountKind.Bank)))
        assertEquals(CountsAs.Investments, effectiveCountsAs(asset("gold", null)))
        assertEquals(CountsAs.Everyday, effectiveCountsAs(asset("tds", null, TDS_RECEIVABLE)))
        assertEquals(CountsAs.Everyday, effectiveCountsAs(asset("gold", null, countsAs = CountsAs.Everyday)))
    }

    @Test fun `a plan always adds up to all of the pay`() {
        val plan = NumbersPlan(55, 10, 10)
        assertEquals(25, plan.guiltFree)
        assertEquals(20, plan.with(FourNumber.Savings, 15)!!.guiltFree)
        assertNull(plan.with(FourNumber.Savings, 36))
        assertNull(plan.with(FourNumber.Fixed, -1))
    }
}
