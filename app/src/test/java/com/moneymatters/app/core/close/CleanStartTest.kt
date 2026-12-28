package com.moneymatters.app.core.close

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.moneymatters.app.core.invest.CapitalGainsRules
import com.moneymatters.app.core.invest.Compounding
import com.moneymatters.app.core.invest.Instrument
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.ClosedPeriodException
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.UnitPrice
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.feature.close.buildClose
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CleanStartTest {
    private val today = LocalDate.of(2026, 12, 5)
    private val october = Period(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))
    private val november = Period(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30))
    private lateinit var db: MoneyMattersDatabase
    private lateinit var ledger: LedgerRepository
    private lateinit var invest: InvestRepository
    private lateinit var clean: CleanStartRepository
    private lateinit var close: CloseRepository
    private lateinit var bank: String
    private lateinit var card: String
    private lateinit var food: String
    private lateinit var opening: String

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        ledger = LedgerRepository(db)
        invest = InvestRepository(db, ledger, CapitalGainsRules(listOf(CapitalGainsRules.Entry(LocalDate.of(2018, 4, 1), 12, 24))))
        clean = CleanStartRepository(db, ledger, invest, nowMillis = { 1_000L })
        close = CloseRepository(db, ledger, nowMillis = { 1_000L })
        runBlocking {
            bank = ledger.createAccount("HDFC Bank", AccountType.Asset, kind = AccountKind.Bank)
            card = ledger.createAccount("HDFC Card", AccountType.Liability, kind = AccountKind.CreditCard)
            food = ledger.createAccount("Expenses:Food", AccountType.Expense)
            opening = ledger.createAccount("Equity:Opening", AccountType.Equity)
        }
        move(bank, opening, 50_000, LocalDate.of(2026, 3, 1), "Opening balance: HDFC Bank")
        move(food, bank, 500, LocalDate.of(2026, 5, 4))
        move(food, card, 1_200, LocalDate.of(2026, 9, 9))
        move(food, bank, 300, LocalDate.of(2026, 12, 2))
    }

    @After fun tearDown() {
        val s = snapshot()
        assertTrue(s.postings.groupBy { it.transactionId }.values.all { l -> l.sumOf { it.debitPaise ?: 0 } == l.sumOf { it.creditPaise ?: 0 } })
        assertTrue(verifyChain(s.closedPeriods, s).all { it.ok })
        db.close()
    }

    private fun snapshot(): LedgerSnapshot = runBlocking { ledger.snapshot().first() }
    private fun move(debit: String, credit: String, amount: Long, on: LocalDate, payee: String = "Entry", status: TransactionStatus = TransactionStatus.Posted) =
        runBlocking { ledger.postTransaction(on, payee, listOf(PostingLine(debit, debit = amount.rupees), PostingLine(credit, credit = amount.rupees)), status = status) }
    private fun preview(cutoff: Period = november) = runBlocking { cleanStartPreview(ledger.snapshot().first(), invest.snapshot().first(), cutoff) }
    private fun start(figures: CleanStartFigures = CleanStartFigures(), cutoff: Period = november, typed: String = cutoff.label, on: LocalDate = today) = runBlocking { clean.start(cutoff, figures, typed, on) }
    private fun balanceOn(account: String, day: LocalDate = november.end) = runBlocking { ledger.balanceOn(account, day) }

    @Test fun `the ended months still open are offered, newest first`() {
        assertEquals(9, openMonths(snapshot(), today, 1).size) // March to November
        val offered = cleanStartCutoffs(snapshot(), today, 1)
        assertEquals(listOf(november, october), offered.take(2))
        assertEquals(6, offered.size)
    }

    @Test fun `balances become the real ones, against the opening balance, and everything up to the day locks at once`() {
        val locked = start(CleanStartFigures(mapOf(bank to 48_000.rupees, card to 1_350.rupees)))

        val s = snapshot()
        assertEquals(48_000.rupees, balanceOn(bank))
        assertEquals((-1_350).rupees, balanceOn(card))
        assertEquals(47_700.rupees, balanceOn(bank, today)) // December carries on from it
        assertEquals(5, locked) // three old entries and two differences
        assertEquals(setOf(TransactionStatus.Locked), s.transactions.filter { it.date <= "2026-11-30" }.map { it.status }.toSet())
        assertEquals(TransactionStatus.Posted, s.transactions.single { it.date == "2026-12-02" }.status)
        assertEquals(1_700.rupees, balanceOn(food)) // old gaps are not spending
        val period = s.closedPeriods.single()
        assertTrue(period.unchecked)
        assertEquals("2026-11-30", period.end)
        assertEquals(5, s.audit.count { it.after == "Locked" })
        assertEquals(november.end, s.checkedUpTo(bank))
    }

    @Test fun `an account left blank keeps the books' figure and isn't called checked`() {
        start()
        assertEquals(49_500.rupees, balanceOn(bank))
        assertNull(snapshot().checkedUpTo(bank))
        assertEquals(4, snapshot().transactions.size)
    }

    @Test fun `nothing can be added or changed before the day afterwards, and the next month closes as usual`() {
        start()
        assertThrows(ClosedPeriodException::class.java) { move(food, bank, 5, LocalDate.of(2020, 1, 1)) }
        assertThrows(ClosedPeriodException::class.java) { move(food, bank, 5, november.end) }

        val state = runBlocking { buildClose(ledger.snapshot().first(), invest.snapshot().first(), today, 1, emptySet()) }
        assertNull(state.period)
        assertEquals("Up to 30 Nov 2026", state.history.single().label)
        assertTrue(state.history.single().unchecked)

        val december = Period(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))
        val january = LocalDate.of(2027, 1, 3)
        assertEquals(december, nextPeriodToClose(snapshot(), january, 1))
        runBlocking { close.reconcileAll(december); close.close(december, december.label, january) }
        assertEquals(listOf(true, false), snapshot().closedPeriods.map { it.unchecked })
        assertEquals(snapshot().closedPeriods[0].hash, snapshot().closedPeriods[1].prevHash)
    }

    @Test fun `it carries on from months already closed`() {
        val march = Period(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31))
        runBlocking { close.reconcileAll(march); close.close(march, march.label, today) }
        start(CleanStartFigures(mapOf(bank to 49_000.rupees)))
        assertEquals(listOf("2026-03-01" to "2026-03-31", "2026-04-01" to "2026-11-30"), snapshot().closedPeriods.map { it.start to it.end })
        assertThrows(CloseNotAllowedException::class.java) { start() }
    }

    @Test fun `it needs the typed month, an ended month and no drafts, and a refusal changes nothing`() {
        val before = snapshot()
        assertThrows(CloseNotAllowedException::class.java) { start(typed = "yes") }
        assertThrows(CloseNotAllowedException::class.java) { start(on = november.end) }
        assertEquals(before, snapshot())

        move(food, bank, 40, LocalDate.of(2026, 7, 1), status = TransactionStatus.Draft)
        assertEquals(1, preview().drafts)
        assertThrows(CloseNotAllowedException::class.java) { start(CleanStartFigures(mapOf(bank to 1.rupees))) }
        assertEquals(before.transactions.size + 1, snapshot().transactions.size)
        assertTrue(snapshot().closedPeriods.isEmpty())
    }

    @Test fun `a deposit is set to its value, or to what the app expects when left blank`() {
        val begun = LocalDate.of(2026, 1, 1)
        val (given, blank) = runBlocking {
            listOf("Axis FD", "SBI FD").map { invest.openDeposit(it, 1_00_000.rupees, 700, Compounding.Quarterly, begun, begun.plusYears(2), opening); ledger.accountIdByName(it)!! }
        }
        val expected = preview().lines.filterIsInstance<CleanStartLine.Deposit>().first().expected
        start(CleanStartFigures(mapOf(given to 1_07_000.rupees)))
        assertEquals(1_07_000.rupees, balanceOn(given))
        assertEquals(expected, balanceOn(blank))
        val s = runBlocking { invest.snapshot().first() }
        assertEquals("2026-11-30", s.fixedDeposits.single { it.accountId == given }.confirmedOn)
        assertTrue(owingDeposits(snapshot(), s, november).isEmpty())
    }

    @Test fun `units that don't agree stop it, and every other figure is undone with it`() {
        val holding = runBlocking {
            val account = ledger.createAccount("Infosys (INFY)", AccountType.Asset, kind = AccountKind.Investment)
            invest.buy(invest.addHolding(account, Instrument.Stock, symbol = "INFY"), LocalDate.of(2026, 4, 3), Units.whole(10), UnitPrice.rupees(100), 1_000.rupees, bank, "Buy")
            account
        }
        val before = snapshot()
        assertThrows(CloseNotAllowedException::class.java) { start(CleanStartFigures(mapOf(bank to 1.rupees), mapOf(holding to Units.whole(11)))) }
        assertEquals(before, snapshot())
        start(CleanStartFigures(units = mapOf(holding to Units.whole(10))))
        assertEquals(november.end, snapshot().checkedUpTo(holding))
    }

    @Test fun `a real balance replaces an opening balance dated after the day, so the money isn't counted twice`() {
        val savings = runBlocking { ledger.createAccount("SBI Savings", AccountType.Asset, kind = AccountKind.Bank) }
        move(food, savings, 700, LocalDate.of(2026, 8, 8))
        move(savings, opening, 9_000, LocalDate.of(2026, 12, 1), "Opening balance: SBI Savings")
        assertEquals(LocalDate.of(2026, 12, 1), preview().lines.filterIsInstance<CleanStartLine.Balance>().single { it.accountId == savings }.openedLater)

        start(CleanStartFigures(mapOf(savings to 9_000.rupees)))

        assertEquals(9_000.rupees, balanceOn(savings))
        assertEquals(9_000.rupees, balanceOn(savings, today))
    }

    @Test fun `changing an entry it locked shows in the chain`() {
        start()
        db.openHelper.writableDatabase.execSQL("UPDATE transactions SET payee = 'Changed' WHERE date = '2026-05-04'")
        assertFalse(verifyChain(snapshot().closedPeriods, snapshot()).single().ok)
        db.openHelper.writableDatabase.execSQL("UPDATE transactions SET payee = 'Entry' WHERE date = '2026-05-04'")
    }
}
