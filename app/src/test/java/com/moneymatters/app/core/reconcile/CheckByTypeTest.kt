package com.moneymatters.app.core.reconcile

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.moneymatters.app.core.close.Period
import com.moneymatters.app.core.close.balanceLines
import com.moneymatters.app.core.close.checkedBy
import com.moneymatters.app.core.invest.CapitalGainsRules
import com.moneymatters.app.core.invest.Compounding
import com.moneymatters.app.core.invest.FixedDepositEntity
import com.moneymatters.app.core.invest.Instrument
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.invest.RestateKind
import com.moneymatters.app.core.invest.TDS_RECEIVABLE
import com.moneymatters.app.core.invest.accruedInterest
import com.moneymatters.app.core.invest.breakValue
import com.moneymatters.app.core.invest.interestTo
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.UnitPrice
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.rupees
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Each account is asked only what its own statement can answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CheckByTypeTest {
    private lateinit var db: MoneyMattersDatabase
    private lateinit var ledger: LedgerRepository
    private lateinit var invest: InvestRepository
    private lateinit var repo: ReconcileRepository
    private lateinit var bank: String
    private lateinit var opening: String
    private val start = LocalDate.of(2026, 1, 1)
    private val june = LocalDate.of(2026, 6, 30)
    private val september = LocalDate.of(2026, 9, 30)

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        ledger = LedgerRepository(db)
        invest = InvestRepository(db, ledger, CapitalGainsRules(listOf(CapitalGainsRules.Entry(LocalDate.of(2018, 4, 1), 12, 24))))
        repo = ReconcileRepository(ledger, invest)
        runBlocking {
            bank = ledger.createAccount("HDFC Bank", AccountType.Asset, kind = AccountKind.Bank)
            opening = ledger.createAccount("Equity:Opening", AccountType.Equity)
        }
    }

    /** Whatever a test did, every entry still balances. */
    @After fun everyEntryBalances() {
        val legs = runBlocking { ledger.snapshot().first() }.postings.groupBy { it.transactionId }.values
        assertTrue(legs.all { l -> l.sumOf { it.debitPaise ?: 0 } == l.sumOf { it.creditPaise ?: 0 } })
        db.close()
    }

    private fun snapshot() = runBlocking { ledger.snapshot().first() }
    private fun deposit(from: String = opening): String = runBlocking {
        invest.openDeposit("SBI FD", 1_00_000.rupees, 700, Compounding.Quarterly, start, start.plusYears(2), from, penaltyBps = 100)
        ledger.accountIdByName("SBI FD")!!
    }
    private fun fd(account: String): FixedDepositEntity = runBlocking { invest.snapshot().first() }.fixedDeposits.single { it.accountId == account }
    private fun balanceOn(account: String, day: LocalDate) = runBlocking { ledger.balanceOn(account, day) }
    private fun viewOn(account: String, day: LocalDate) = runBlocking { statementView(ledger.snapshot().first(), invest.snapshot().first(), account, day) }

    // ---- Fixed deposits ----

    @Test fun `a deposit is set to its statement and the gap is booked as interest that day`() {
        val account = deposit()
        val value = 1_04_315.rupees

        val booked = runBlocking { repo.confirmDeposit(account, value, june) }

        assertEquals(4_315.rupees, booked)
        assertEquals(value, balanceOn(account, june))
        val entry = snapshot().transactions.single { it.date == june.toString() }
        assertEquals(TransactionStatus.Reconciled, entry.status)
        assertEquals(value, fd(account).interestTo(june) + 1_00_000.rupees)
        assertEquals(june, snapshot().checkedUpTo(account))
    }

    @Test fun `later interest is worked out from the confirmed value, and a new rate leaves the past alone`() {
        val account = deposit()
        runBlocking { repo.confirmDeposit(account, 1_04_315.rupees, june) }
        val expected = accruedInterest(1_04_315.rupees, 700, Compounding.Quarterly, june, september, start.plusYears(2))
        assertEquals(4_315.rupees + expected, fd(account).interestTo(september))

        runBlocking { invest.updateDeposit(account, "SBI FD", 1_00_000.rupees, 800, Compounding.Quarterly, start, start.plusYears(2), false, 100) }
        runBlocking { invest.accrueInterest(account, september) }

        assertEquals(1_04_315.rupees, balanceOn(account, june))
        assertEquals(1_04_315.rupees + accruedInterest(1_04_315.rupees, 800, Compounding.Quarterly, june, september, start.plusYears(2)), balanceOn(account, september))
        assertNotEquals(expected, fd(account).interestTo(september) - 4_315.rupees)
    }

    @Test fun `confirming an earlier day keeps interest already booked later from counting twice`() {
        val account = deposit()
        runBlocking { invest.accrueInterest(account, september) }
        runBlocking { repo.confirmDeposit(account, 1_03_400.rupees, june) }

        assertEquals(1_03_400.rupees, balanceOn(account, june))
        assertEquals(1_00_000.rupees + fd(account).interestTo(september), balanceOn(account, september))
    }

    @Test fun `interest posted for a month before the confirmed day leaves that day as it was`() {
        val account = deposit()
        runBlocking { repo.confirmDeposit(account, 1_04_315.rupees, june) }
        runBlocking { invest.accrueInterest(account, september) }
        val atSeptember = balanceOn(account, september)

        runBlocking { invest.accrueInterest(account, LocalDate.of(2026, 3, 31)) }

        assertTrue(balanceOn(account, LocalDate.of(2026, 3, 31)) > 1_00_000.rupees)
        assertEquals(1_04_315.rupees, balanceOn(account, june))
        assertEquals(atSeptember, balanceOn(account, september))
    }

    @Test fun `a deposit refuses less than was put in, and a day before the last confirmed one`() {
        val account = deposit()
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.confirmDeposit(account, 4_315.rupees, june) } }
        runBlocking { repo.confirmDeposit(account, 1_04_315.rupees, june) }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.confirmDeposit(account, 1_02_000.rupees, june.minusMonths(1)) } }
        assertEquals(1_04_315.rupees, balanceOn(account, june))
    }

    @Test fun `breaking a deposit no statement has touched pays what it always did, and a confirmed one what it is worth less the penalty`() {
        val untouched = deposit()
        val plain = breakValue(1_00_000.rupees, 700, Compounding.Quarterly, start, start.plusYears(2), september, 100)
        assertEquals(plain.proceeds, runBlocking { invest.closeDeposit(untouched, september, bank) })

        val confirmed = runBlocking { invest.openDeposit("Axis FD", 1_00_000.rupees, 700, Compounding.Quarterly, start, start.plusYears(2), opening, penaltyBps = 100); ledger.accountIdByName("Axis FD")!! }
        runBlocking { repo.confirmDeposit(confirmed, 1_04_315.rupees, june) }
        val worth = 1_00_000.rupees + fd(confirmed).interestTo(september)
        assertEquals(worth - plain.penalty, runBlocking { invest.closeDeposit(confirmed, september, bank) })
        assertEquals(Paise.Zero, balanceOn(confirmed, september))
    }

    @Test fun `the money that left the bank to open a deposit still waits for the bank's own statement`() {
        val account = deposit(from = bank)
        runBlocking { repo.confirmDeposit(account, 1_04_315.rupees, june) }
        val s = snapshot()
        assertEquals(listOf(TransactionStatus.Posted, TransactionStatus.Reconciled), s.transactions.sortedBy { it.date }.map { it.status })
    }

    // ---- Stocks and funds ----

    private fun holding(): Pair<String, String> = runBlocking {
        val account = ledger.createAccount("Infosys (INFY)", AccountType.Asset, kind = AccountKind.Investment)
        val holding = invest.addHolding(account, Instrument.Stock, symbol = "INFY")
        invest.buy(holding, start, Units.whole(10), UnitPrice.rupees(100), 1_000.rupees, opening, "Buy INFY")
        account to holding
    }

    @Test fun `a holding is checked by units on the day, whatever its price did`() {
        val (account, holding) = holding()
        runBlocking { invest.buy(holding, september, Units.whole(5), UnitPrice.rupees(900), 4_500.rupees, opening, "Buy more") }
        assertEquals(Units.whole(10), (viewOn(account, june) as UnitsView).units)
        assertEquals(Units.whole(15), (viewOn(account, september) as UnitsView).units)

        runBlocking { repo.confirmUnits(account, Units.whole(10), june) }

        val s = snapshot()
        assertEquals(mapOf("Buy INFY" to TransactionStatus.Reconciled, "Buy more" to TransactionStatus.Posted), s.transactions.associate { it.payee to it.status })
        assertEquals(1_000.rupees, balanceOn(account, june)) // cost is untouched, and no rupees were booked
        assertEquals(2, s.transactions.size)
    }

    @Test fun `units before a split are the units held then`() {
        val (account, holding) = holding()
        runBlocking { invest.applyCorporateAction(holding, RestateKind.Split, Units.whole(2), september) }
        assertEquals(Units.whole(10), (viewOn(account, june) as UnitsView).units)
        assertEquals(Units.whole(20), (viewOn(account, september) as UnitsView).units)
    }

    @Test fun `units that don't agree confirm nothing`() {
        val (account, _) = holding()
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.confirmUnits(account, Units.whole(11), june) } }
        assertNull(snapshot().checkedUpTo(account))
        assertEquals(TransactionStatus.Posted, snapshot().transactions.single().status)
    }

    // ---- Balances ----

    private fun put(account: String, amount: Long, on: LocalDate, payee: String = "Entry") = runBlocking {
        ledger.postTransaction(on, payee, if (amount > 0) listOf(PostingLine(account, debit = amount.rupees), PostingLine(opening, credit = amount.rupees)) else listOf(PostingLine(opening, debit = (-amount).rupees), PostingLine(account, credit = (-amount).rupees)))
    }

    @Test fun `each reason books against its own account`() {
        val ppf = runBlocking { ledger.createAccount("PPF", AccountType.Asset) }
        val loan = runBlocking { ledger.createAccount("Car loan", AccountType.Liability, kind = AccountKind.Loan) }
        val expected = mapOf(
            (ppf to DifferenceReason.InterestEarned) to INTEREST_INCOME, (ppf to DifferenceReason.Contribution) to CONTRIBUTIONS,
            (loan to DifferenceReason.InterestCharged) to "Expenses:Interest", (bank to DifferenceReason.Charge) to BANK_CHARGES, (bank to DifferenceReason.TaxDeducted) to TDS_RECEIVABLE,
        )
        expected.forEach { (key, name) ->
            val (account, reason) = key
            val difference = if (reason == DifferenceReason.Charge || reason == DifferenceReason.TaxDeducted) (-115).rupees else 115.rupees
            val id = runBlocking { repo.postDifference(account, difference, "", june, reason) }
            val s = snapshot()
            val other = s.postings.single { it.transactionId == id && it.accountId != account }
            assertEquals(name, s.accounts.single { it.id == other.accountId }.name)
            assertEquals(june.toString(), s.transactions.single { it.id == id }.date)
        }
        assertEquals(230.rupees, balanceOn(ppf, june))
        assertEquals((-115).rupees, balanceOn(loan, june)) // more is owed
        assertEquals((-230).rupees, balanceOn(bank, june))
    }

    @Test fun `only reasons that fit the account and the direction are offered`() {
        fun view(account: String) = reconcileView(snapshot(), account)!!
        val epf = runBlocking { ledger.createAccount("EPF", AccountType.Asset) }
        val cash = runBlocking { ledger.createAccount("Cash", AccountType.Asset, kind = AccountKind.Cash) }
        val always = listOf(DifferenceReason.Missing, DifferenceReason.Unknown)
        assertEquals(listOf(DifferenceReason.InterestEarned) + always, reasonsFor(view(bank), 5.rupees))
        assertEquals(listOf(DifferenceReason.Charge, DifferenceReason.TaxDeducted) + always, reasonsFor(view(bank), (-5).rupees))
        assertEquals(listOf(DifferenceReason.InterestEarned, DifferenceReason.Contribution) + always, reasonsFor(view(epf), 5.rupees))
        assertEquals(always, reasonsFor(view(cash), (-5).rupees))
    }

    @Test fun `entries after the statement are kept out, and the app leaves out what the bank hasn't seen`() {
        val salary = put(bank, 50_000, LocalDate.of(2026, 6, 1))
        val rent = put(bank, -12_000, LocalDate.of(2026, 6, 5))
        val cheque = put(bank, -700, LocalDate.of(2026, 6, 29))
        put(bank, -300, LocalDate.of(2026, 7, 2))
        val view = viewOn(bank, june) as ReconcileView
        assertEquals(3, view.lines.size)
        assertEquals(1, view.laterCount)

        assertEquals(setOf(salary, rent, cheque), likelyTicks(view, 37_300.rupees))
        assertEquals(setOf(salary, rent), likelyTicks(view, 38_000.rupees)) // the cheque hasn't cleared
        assertEquals(setOf(salary), likelyTicks(view, 50_000.rupees)) // nor the rent
        assertEquals(setOf(salary, rent, cheque), likelyTicks(view, 37_250.rupees)) // no entry explains 50

        assertEquals(2, runBlocking { repo.finish(bank, 38_000.rupees, setOf(salary, rent), june) })
        assertEquals(june, snapshot().checkedUpTo(bank))
    }

    @Test fun `a checked account needs no second confirmation at the close, and holdings aren't asked for a rupee balance`() {
        put(bank, 100, LocalDate.of(2026, 6, 1))
        val (account, _) = holding()
        runBlocking { invest.buy(invest.snapshot().first().holdings.single().id, LocalDate.of(2026, 6, 2), Units.whole(1), UnitPrice.rupees(100), 100.rupees, bank, "Buy") }
        val month = Period(LocalDate.of(2026, 6, 1), june)
        assertEquals(listOf("HDFC Bank"), balanceLines(snapshot(), month).map { it.name })
        assertFalse(checkedBy(snapshot(), bank, month))
        runBlocking { repo.finish(bank, Paise.Zero, reconcileView(ledger.snapshot().first(), bank, june)!!.lines.map { it.transactionId }.toSet(), june) }
        assertTrue(checkedBy(snapshot(), bank, month))
        assertFalse(checkedBy(snapshot(), account, month))
    }
}
