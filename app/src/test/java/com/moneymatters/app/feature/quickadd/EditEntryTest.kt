package com.moneymatters.app.feature.quickadd

import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.SUSPENSE_ACCOUNT
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.feature.transactions.EditEntryForm
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditEntryTest {
    private val today = LocalDate.of(2026, 10, 20)
    private lateinit var repo: LedgerRepository
    private lateinit var model: QuickAddViewModel
    private lateinit var bank: String
    private lateinit var equity: String
    private lateinit var dining: String

    @Before fun setUp() {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoneyMattersDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        repo = LedgerRepository(db)
        model = QuickAddViewModel(repo, today = { today })
        runBlocking {
            bank = repo.createAccount("State Bank of India", AccountType.Asset)
            equity = repo.createAccount("Equity:Opening", AccountType.Equity)
            dining = repo.createAccount("Expenses:Dining", AccountType.Expense)
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun opening(status: TransactionStatus = TransactionStatus.Posted) = runBlocking {
        repo.postTransaction(today, "Opening balance: State Bank of India", listOf(PostingLine(bank, debit = 22_658.rupees), PostingLine(equity, credit = 22_658.rupees)), status = status)
    }

    @Test fun `an opening balance can be edited, payee and amount, and stays balanced`() = runBlocking {
        val id = opening()
        model.startEdit(id)
        idle()
        val form = model.editForm!!
        assertTrue(form.amountEditable)
        assertEquals("22658", form.amountText)
        model.editForm = form.copy(payee = "Opening balance: SBI", amountText = "25,000.50")
        var saved = false
        model.saveEdit { saved = true }
        idle()
        assertTrue(saved)
        assertNull(model.editForm)
        assertEquals(2_500_050L, repo.accountBalance(bank).value)
        assertEquals("Opening balance: SBI", repo.transactions().first().first { it.id == id }.payee)
    }

    @Test fun `a split entry keeps its postings and only the date, payee and note change`() = runBlocking {
        val id = runBlocking {
            repo.postTransaction(today, "Dinner", listOf(PostingLine(dining, debit = 300.rupees), PostingLine(equity, debit = 200.rupees), PostingLine(bank, credit = 500.rupees)))
        }
        model.startEdit(id)
        idle()
        val form = model.editForm!!
        assertFalse(form.amountEditable)
        assertEquals(form.postings().size, 3)
        model.editForm = form.copy(note = "with friends")
        model.saveEdit {}
        idle()
        assertEquals(-50_000L, repo.accountBalance(bank).value)
        assertEquals("with friends", repo.transactions().first().first { it.id == id }.memo)
    }

    @Test fun `a reconciled entry can't be edited and says why`() = runBlocking {
        val id = opening()
        repo.reconcile(id)
        model.startEdit(id)
        idle()
        model.saveEdit {}
        idle()
        assertNotNull(model.editError)
        assertNotNull(model.editForm)
    }

    @Test fun `the form needs a payee, a real date and a positive amount`() {
        val id = opening()
        model.startEdit(id)
        idle()
        val form = model.editForm!!
        assertTrue(form.canSave)
        assertFalse(form.copy(payee = " ").canSave)
        assertFalse(form.copy(dateText = "20/10/2026").canSave)
        assertFalse(form.copy(amountText = "0").canSave)
        assertFalse(form.copy(amountText = "abc").canSave)
    }

    private fun edit(id: String): EditEntryForm {
        model.startEdit(id)
        idle()
        return model.editForm!!
    }

    private fun saveEdit(post: Boolean = false) {
        model.saveEdit(post) {}
        idle()
        assertNull(model.editError)
    }

    @Test fun `posting a draft makes it count, once, and the audit log says so`() = runBlocking {
        val id = opening(TransactionStatus.Draft)
        assertEquals(0L, repo.accountBalance(bank).value)
        val form = edit(id)
        assertTrue(form.isDraft)
        model.editForm = form.copy(amountText = "20000+658")
        saveEdit(post = true)
        assertEquals(TransactionStatus.Posted, repo.transaction(id)!!.status)
        assertEquals(2_065_800L, repo.accountBalance(bank).value)
        assertEquals(1, repo.snapshot().first().audit.count { it.transactionId == id && it.summary == "Draft → Posted" })
        // Posting again (a second edit) changes nothing about its status.
        edit(id)
        saveEdit(post = true)
        assertEquals(1, repo.snapshot().first().audit.count { it.transactionId == id && it.summary == "Draft → Posted" })
    }

    @Test fun `saving a draft leaves it a draft`() = runBlocking {
        val id = opening(TransactionStatus.Draft)
        model.editForm = edit(id).copy(note = "check")
        saveEdit()
        assertEquals(TransactionStatus.Draft, repo.transaction(id)!!.status)
        assertEquals(0L, repo.accountBalance(bank).value)
    }

    @Test fun `a reconciled entry can't be posted back through an edit`() = runBlocking {
        val id = opening()
        repo.reconcile(id)
        edit(id)
        model.saveEdit(post = true) {}
        idle()
        assertNotNull(model.editError)
        assertEquals(TransactionStatus.Reconciled, repo.transaction(id)!!.status)
    }

    @Test fun `an uncategorized entry can be given its category, and the books move with it`() = runBlocking {
        val hdfc = repo.createAccount("HDFC", AccountType.Asset, kind = AccountKind.Bank)
        val suspense = repo.createAccount(SUSPENSE_ACCOUNT, AccountType.Expense)
        val id = repo.postTransaction(today, "UPI 98214", listOf(PostingLine(suspense, debit = 250.rupees), PostingLine(hdfc, credit = 250.rupees)))
        val form = edit(id)
        assertEquals(EntryKind.Expense, form.kind)
        assertEquals(listOf(dining), form.to!!.choices.map { it.id }) // Suspense itself isn't an answer
        model.editForm = form.withTo(dining)
        saveEdit()
        assertEquals(0L, repo.accountBalance(suspense).value)
        assertEquals(250.rupees, repo.accountBalance(dining))
        assertEquals((-250).rupees, repo.accountBalance(hdfc))
    }

    @Test fun `accounts something else keeps track of stay as they are`() = runBlocking {
        val hdfc = repo.createAccount("HDFC", AccountType.Asset, kind = AccountKind.Bank)
        val fixed = listOf(
            repo.createAccount("SBI FD", AccountType.Asset, kind = AccountKind.FixedDeposit),
            repo.createAccount("Car loan", AccountType.Liability, kind = AccountKind.Loan),
            repo.createAccount("Index fund", AccountType.Asset, kind = AccountKind.Investment), equity,
        )
        fixed.forEach { account ->
            val form = edit(repo.postTransaction(today, "x", listOf(PostingLine(account, debit = 100.rupees), PostingLine(hdfc, credit = 100.rupees))))
            assertTrue(form.amountEditable)
            assertNull(form.to)
            assertNull(form.from)
            assertEquals(form.postings().map { it.accountId }, listOf(account, hdfc))
        }
    }

    @Test fun `a transfer named after its accounts follows them, a typed name stays`() = runBlocking {
        val hdfc = repo.createAccount("HDFC", AccountType.Asset, kind = AccountKind.Bank)
        val wallet = repo.createAccount("Wallet", AccountType.Asset, kind = AccountKind.Cash)
        val card = repo.createAccount("Regalia", AccountType.Liability, kind = AccountKind.CreditCard)
        val form = edit(repo.postTransaction(today, "HDFC to Wallet", listOf(PostingLine(wallet, debit = 100.rupees), PostingLine(hdfc, credit = 100.rupees))))
        assertEquals("Regalia payment", form.withTo(card).payee)
        assertEquals("ATM", form.copy(payee = "ATM").withTo(card).payee)
        assertEquals("Choose two different accounts", form.withTo(hdfc).missing)
        assertEquals(form, form.withTo("nowhere"))
    }
}
