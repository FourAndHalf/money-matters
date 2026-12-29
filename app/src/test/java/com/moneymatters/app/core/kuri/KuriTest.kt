package com.moneymatters.app.core.kuri

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.feature.kuri.KuriForm
import com.moneymatters.app.feature.kuri.KuriRow
import com.moneymatters.app.feature.kuri.NumberStatus
import com.moneymatters.app.feature.kuri.buildKuris
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KuriTest {
    private lateinit var db: MoneyMattersDatabase
    private lateinit var ledger: LedgerRepository
    private lateinit var repo: KuriRepository
    private lateinit var bank: String

    private val start = LocalDate.of(2026, 9, 7)
    private val today = LocalDate.of(2026, 9, 21) // week 3
    // Six weeks at 100, the first for the organisers: 500 comes back.
    private fun terms(before: Int = 0, payout: Int = 500) = KuriEntity("", 100.rupees.value, 6, start.toString(), true, payout.rupees.value, before, bank, 90.rupees.value, 40.rupees.value, 2)

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        ledger = LedgerRepository(db)
        repo = KuriRepository(db, ledger)
        bank = ledger.createAccount("Bank", AccountType.Asset, kind = AccountKind.Bank)
    }

    @After fun tearDown() = db.close()

    private suspend fun row(on: LocalDate = today): KuriRow = buildKuris(repo.kuris().first(), repo.numbers().first(), repo.payments().first(), ledger.read(), on).rows.single()
    private suspend fun balanceOf(name: String) = ledger.accountBalance(ledger.accountIdByName(name)!!)
    private fun refused(block: suspend () -> Unit) = assertTrue(runBlocking { runCatching { block() } }.exceptionOrNull() is IllegalArgumentException)

    @Test fun `weeks are paid in order for every number, and the first goes to the organisers`() = runBlocking {
        val id = repo.add("Town", terms(), listOf("8", "21"), emptySet(), today)
        assertEquals(listOf(1, 2, 3), row().due)
        repo.payWeeks(id, 2, today)
        assertEquals(listOf(3), row().due)
        assertEquals(200.rupees, ledger.accountBalance(id))
        assertEquals(200.rupees, balanceOf(KURI_CHARGES_ACCOUNT))
        assertEquals((-400).rupees, ledger.accountBalance(bank))
    }

    @Test fun `a finished kuri leaves nothing in its account`() = runBlocking {
        val id = repo.add("Town", terms(), listOf("8", "21"), emptySet(), today)
        row().numbers.forEach { repo.receivePayout(it.id, today) }
        assertEquals((-1_000).rupees, ledger.accountBalance(id)) // both payouts taken, all still to be paid
        repo.payWeeks(id, 6, today)
        assertEquals(Paise.Zero, ledger.accountBalance(id))
        assertTrue(row().isFinished)
        refused { repo.payWeeks(id, 1, today) }
        refused { repo.receivePayout(row().numbers[0].id, today) }
    }

    @Test fun `a payout short of what was paid in is a charge, and one above it is income`() = runBlocking {
        val short = repo.add("Short", terms(payout = 450), listOf("1"), emptySet(), today)
        repo.receivePayout(repo.numbers().first().single().id, today)
        assertEquals((-500).rupees, ledger.accountBalance(short))
        assertEquals(50.rupees, balanceOf(KURI_CHARGES_ACCOUNT))
        val more = repo.add("More", terms(payout = 560), listOf("2"), emptySet(), today)
        repo.receivePayout(repo.numbers().first().first { it.accountId == more }.id, today)
        assertEquals((-500).rupees, ledger.accountBalance(more))
        assertEquals((-60).rupees, balanceOf(KURI_FEES_ACCOUNT))
    }

    @Test fun `passing on earns the fee and swaps the number for the one they gave`() = runBlocking {
        val id = repo.add("Town", terms(), listOf("8", "21"), emptySet(), today)
        val number = row().numbers.first()
        repo.passOn(number.id, " 37 ", 90.rupees, today)
        assertEquals(listOf("21" to NumberStatus.Waiting, "37" to NumberStatus.Waiting, "8" to NumberStatus.PassedOn), row().numbers.map { it.label to it.status })
        assertEquals(listOf(null, "8", "37"), row().numbers.map { it.swappedWith })
        assertEquals(90.rupees, row().fees)
        assertEquals(2, row().waiting)
        assertEquals(200.rupees, row().weekly) // still two numbers to pay for
        assertEquals(Paise.Zero, ledger.accountBalance(id))
        refused { repo.passOn(number.id, "40", 90.rupees, today) } // gone
        refused { repo.receivePayout(number.id, today) }
        val new = row().numbers.first { it.label == "37" }
        refused { repo.passOn(new.id, "21", 90.rupees, today) } // already held
        refused { repo.passOn(new.id, "", 90.rupees, today) }
        refused { repo.passOn(new.id, "40", Paise.Zero, today) }
        repo.receivePayout(new.id, today)
        assertEquals(590.rupees, ledger.accountBalance(bank))
        repo.receivePayout(row().numbers.first { it.label == "21" }.id, today)
        repo.payWeeks(id, 6, today)
        assertEquals(Paise.Zero, ledger.accountBalance(id))
        assertTrue(row().isFinished)
    }

    @Test fun `a number got in a swap can be swapped again, and undoing the last one gives it back`() = runBlocking {
        val id = repo.add("Town", terms(), listOf("8"), emptySet(), today)
        suspend fun held() = row().numbers.filter { it.status != NumberStatus.PassedOn }.map { it.label }
        repo.passOn(row().numbers.single().id, "37", 90.rupees, today)
        repo.passOn(row().numbers.first { it.label == "37" }.id, "40", 50.rupees, today)
        assertEquals(listOf("40"), held())
        assertEquals(140.rupees, row().fees)
        fun feeOf(label: String) = runBlocking { db.kuriDao().numbersOf(id).first { it.label == label }.feeTransactionId!! }
        ledger.deleteEntries(listOf(feeOf("37")), "wrong")
        assertEquals(listOf("37"), held())
        repo.passOn(row().numbers.first { it.label == "37" }.id, "41", 50.rupees, today)
        assertEquals(listOf("41"), held())
        // Once the new number has been paid out, losing a fee entry can't bring the old one back.
        repo.receivePayout(row().numbers.first { it.label == "41" }.id, today)
        ledger.deleteEntries(listOf(feeOf("37"), feeOf("8")), "wrong")
        assertEquals(listOf("41"), held())
        assertEquals(1, row().held)
    }

    @Test fun `deleting or reversing an entry undoes what it recorded`() = runBlocking {
        val id = repo.add("Town", terms(), listOf("8"), emptySet(), today)
        repo.payWeeks(id, 2, today)
        repo.passOn(row().numbers.single().id, "37", 90.rupees, today)
        val number = db.kuriDao().numbersOf(id).first { it.label == "8" }
        ledger.deleteEntries(listOf(number.feeTransactionId!!), "wrong")
        assertEquals(listOf("8" to NumberStatus.Waiting), row().numbers.map { it.label to it.status })
        val week2 = db.kuriDao().paymentsOf(id).first { it.week == 2 }.transactionId
        ledger.reconcile(week2)
        ledger.reverse(week2, "wrong")
        assertEquals(listOf(2, 3), row().due)
        repo.payWeeks(id, 1, today)
        assertEquals(100.rupees, ledger.accountBalance(id))
    }

    @Test fun `one already running comes in as an opening balance and moves no bank money`() = runBlocking {
        val id = repo.add("Town", terms(before = 3), listOf("8", "21"), setOf("21"), today)
        assertEquals((400 - 500).rupees, ledger.accountBalance(id)) // two shared weeks for two numbers, less one payout
        assertEquals(Paise.Zero, ledger.accountBalance(bank))
        assertEquals(4, row().next)
        assertEquals(listOf(NumberStatus.Waiting, NumberStatus.PaidOut), row().numbers.map { it.status })
    }

    @Test fun `removing one with only its opening balance leaves no trace, and any other is archived with its entries`() = runBlocking {
        val first = repo.add("Mistake", terms(before = 3), listOf("8"), emptySet(), today)
        repo.remove(first)
        assertNull(ledger.accountIdByName("Mistake"))
        val id = repo.add("Town", terms(), listOf("8"), emptySet(), today)
        repo.payWeeks(id, 2, today)
        repo.remove(id)
        assertTrue(db.ledgerDao().getAccount(id)!!.isArchived)
        assertEquals(100.rupees, ledger.accountBalance(id))
        assertEquals(0, repo.kuris().first().size)
    }

    @Test fun `the fee drops in steps and never goes below nothing`() {
        val k = terms().copy(weeks = 20)
        assertEquals(listOf(90, 90, 50, 50, 10, 10, 0).map { it.rupees }, (1..7).map { k.feeIn(it) })
    }

    @Test fun `weeks run from the first payment day`() {
        val k = terms()
        assertEquals(listOf(0, 1, 1, 2, 6), listOf(start.minusDays(1), start, start.plusDays(6), start.plusDays(7), start.plusYears(1)).map { k.weekOn(it) })
    }

    @Test fun `what can't be right is refused`() {
        refused { repo.add("Bank", terms(), listOf("8"), emptySet(), today) }
        refused { repo.add("Town", terms(), listOf("8", "8"), emptySet(), today) }
        refused { repo.add("Town", terms(), emptyList(), emptySet(), today) }
        refused { repo.add("Town", terms(before = 7), listOf("8"), emptySet(), today) }
        assertNull(runBlocking { ledger.accountIdByName("Town") }) // nothing is left behind
    }

    @Test fun `the form works out the payout and the weeks already paid`() {
        val f = KuriForm(name = "Town", weeklyText = "100", weeksText = "6", numbersText = "8, 21 64", startDate = start, payFromId = "b")
        assertEquals(500.rupees, f.payout)
        assertEquals(listOf("8", "21", "64"), f.labels)
        assertEquals(2, f.weeksPaid(today)) // the third is due today
        assertTrue(f.canSave(today))
        assertEquals(false, f.copy(weeksPaidText = "9").canSave(today))
    }
}
