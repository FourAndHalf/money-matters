package com.moneymatters.app.feature.settings

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.core.profile.ProfileStore
import com.moneymatters.app.core.profile.TaxRegime
import com.moneymatters.app.core.profile.UserProfile
import com.moneymatters.app.core.security.LockTimeout
import com.moneymatters.app.core.security.PasscodeStore
import com.moneymatters.app.feature.accounts.addAccountWithOpening
import com.moneymatters.app.feature.onboarding.NewAccountDraft
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsViewModelTest {

    private lateinit var db: MoneyMattersDatabase
    private lateinit var repo: LedgerRepository
    private lateinit var profiles: ProfileStore
    private lateinit var passcodes: PasscodeStore
    private lateinit var model: SettingsViewModel

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MoneyMattersDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        repo = LedgerRepository(db)
        profiles = ProfileStore(context.getSharedPreferences("settings_vm_profile", Context.MODE_PRIVATE).also { it.edit().clear().commit() })
        profiles.completeSetup(UserProfile(LocalDate.of(1995, 6, 1), 1, TaxRegime.New, null, false, setOf("Groceries"), false, false))
        passcodes = PasscodeStore(context.getSharedPreferences("settings_vm_passcode", Context.MODE_PRIVATE).also { it.edit().clear().commit() })
        passcodes.save("1234", biometricEnabled = false, timeout = LockTimeout.OneMinute)
        val prefs = SettingsPrefs(context)
        val ai = AiSettingsStore(context.getSharedPreferences("settings_vm_ai", Context.MODE_PRIVATE))
        // Unconfined hashing + Main.immediate on Robolectric's main thread: each check finishes inline (see AppLockTest).
        model = SettingsViewModel(repo, profiles, passcodes, prefs, ai, hashing = Dispatchers.Unconfined)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun `saveProfile persists the edited month start day`() {
        model.profileForm = model.profileForm.copy(monthStartDay = 5)
        model.saveProfile()
        idle()
        assertEquals(5, profiles.profile()!!.monthStartDay)
        assertFalse(model.isSavingProfile)
        assertFalse(model.profileSaveFailed)
    }

    @Test fun `toggling biometric writes straight through to the passcode store`() {
        assertFalse(model.biometricEnabled)
        model.updateBiometricEnabled(true)
        assertTrue(model.biometricEnabled)
        assertTrue(passcodes.isBiometricEnabled())
    }

    @Test fun `changing the lock timeout writes straight through`() {
        model.updateLockTimeout(LockTimeout.FiveMinutes)
        assertEquals(LockTimeout.FiveMinutes, model.lockTimeout)
        assertEquals(LockTimeout.FiveMinutes, passcodes.lockTimeout())
    }

    @Test fun `changing the passcode needs the right current one and a matching confirmation`() {
        model.currentPasscode = "wrong"
        model.newPasscode = "5678"
        model.confirmPasscode = "5678"
        model.changePasscode()
        idle()
        assertTrue(model.passcodeChangeFailed)
        assertTrue(passcodes.verify("1234"))

        model.currentPasscode = "1234"
        model.newPasscode = "5678"
        model.confirmPasscode = "0000"
        model.changePasscode()
        idle()
        assertTrue(model.passcodeChangeFailed)

        model.currentPasscode = "1234"
        model.newPasscode = "5678"
        model.confirmPasscode = "5678"
        model.changePasscode()
        idle()
        assertFalse(model.passcodeChangeFailed)
        assertTrue(model.passcodeChanged)
        assertTrue(passcodes.verify("5678"))
        assertEquals("", model.currentPasscode)
    }

    @Test fun `archiving and unarchiving an account round-trips`() = runBlocking {
        val id = repo.createAccount("HDFC Bank", AccountType.Asset)
        model.archiveAccount(id)
        idle()
        assertTrue(db.ledgerDao().getAccount(id)!!.isArchived)
        model.unarchiveAccount(id)
        idle()
        assertFalse(db.ledgerDao().getAccount(id)!!.isArchived)
    }

    @Test fun `toggling essential adds and removes the category from the profile`() {
        assertTrue("Groceries" in model.profileForm.essentialCategories)
        model.toggleEssential("Groceries")
        assertFalse("Groceries" in model.profileForm.essentialCategories)
        assertFalse("Groceries" in profiles.profile()!!.essentialCategories)
        model.toggleEssential("Dining")
        assertTrue("Dining" in model.profileForm.essentialCategories)
    }

    @Test fun `renaming a category keeps its prefix and carries the essential flag`() = runBlocking {
        val id = repo.createAccount("Expenses:Groceries", AccountType.Expense)
        var result: String? = "unset"
        model.renameCategory(db.ledgerDao().getAccount(id)!!, "  Food  ") { result = it }
        idle()
        assertEquals(null, result)
        assertEquals("Expenses:Food", db.ledgerDao().getAccount(id)!!.name)
        assertTrue("Food" in model.profileForm.essentialCategories)
        assertFalse("Groceries" in profiles.profile()!!.essentialCategories)
    }

    @Test fun `renaming a category refuses a blank or taken name and changes nothing`() = runBlocking {
        val id = repo.createAccount("Expenses:Groceries", AccountType.Expense)
        repo.createAccount("Expenses:Dining", AccountType.Expense)
        val account = db.ledgerDao().getAccount(id)!!
        var result: String? = null
        model.renameCategory(account, "   ") { result = it }
        idle()
        assertEquals("Give it a name", result)
        result = null
        model.renameCategory(account, "Dining") { result = it }
        idle()
        assertTrue(result!!.contains("already"))
        assertEquals("Expenses:Groceries", db.ledgerDao().getAccount(id)!!.name)
        assertTrue("Groceries" in model.profileForm.essentialCategories)
    }

    @Test fun `switching the app lock tells the widget to redraw`() {
        var redraws = 0
        val context = ApplicationProvider.getApplicationContext<Context>()
        val watched = SettingsViewModel(
            repo, profiles, passcodes, SettingsPrefs(context),
            AiSettingsStore(context.getSharedPreferences("settings_vm_ai", Context.MODE_PRIVATE)),
            hashing = Dispatchers.Unconfined, onLockChanged = { redraws++ },
        )
        watched.updateLockEnabled(false)
        watched.updateLockEnabled(true)
        assertEquals(2, redraws)
    }

    @Test fun `the app lock switch writes straight through and keeps the passcode`() {
        assertTrue(model.lockEnabled)
        model.updateLockEnabled(false)
        assertFalse(model.lockEnabled)
        assertFalse(passcodes.isLockEnabled())
        assertTrue(passcodes.isSet())
        model.updateLockEnabled(true)
        assertTrue(passcodes.isLockEnabled())
    }

    @Test fun `a lock switched on elsewhere, like the widget, shows up on refresh`() {
        model.updateLockEnabled(false)
        passcodes.setLockEnabled(true)
        assertFalse(model.lockEnabled)
        model.refreshLockEnabled()
        assertTrue(model.lockEnabled)
    }

    private fun deleteAccount(id: String): String? {
        var result: String? = "unset"
        model.deleteAccount(id) { result = it }
        idle()
        return result
    }

    @Test fun `deleting an account added by mistake removes it and its opening entry`() = runBlocking {
        addAccountWithOpening(repo, NewAccountDraft(name = "Oops Bank", kind = AccountKind.Bank, openingBalance = "5000"), LocalDate.of(2026, 10, 1))
        val id = repo.accountIdByName("Oops Bank")!!
        assertEquals(null, deleteAccount(id))
        assertEquals(null, db.ledgerDao().getAccount(id))
        assertTrue(db.ledgerDao().getAllTransactions().isEmpty())
        assertTrue(db.ledgerDao().getAllPostings().isEmpty())
        assertTrue(db.ledgerDao().getAllAuditLog().any { it.action == "Deleted" })
    }

    @Test fun `deleting a credit card also removes its limit details`() = runBlocking {
        addAccountWithOpening(
            repo,
            NewAccountDraft(name = "Oops Card", kind = AccountKind.CreditCard, creditLimit = "50000", statementDay = "10"),
            LocalDate.of(2026, 10, 1),
        )
        val id = repo.accountIdByName("Oops Card")!!
        assertEquals(null, deleteAccount(id))
        assertEquals(null, db.ledgerDao().getAccount(id))
        assertTrue(db.ledgerDao().getAllCreditCards().isEmpty())
    }

    @Test fun `an account with real entries can't be deleted and keeps everything`() = runBlocking {
        val bank = repo.createAccount("HDFC Bank", AccountType.Asset)
        val food = repo.createAccount("Expenses:Dining", AccountType.Expense)
        repo.postTransaction(
            LocalDate.of(2026, 10, 2), "Lunch",
            listOf(PostingLine(food, debit = 250.rupees), PostingLine(bank, credit = 250.rupees)),
        )
        assertTrue(deleteAccount(bank)!!.contains("archive"))
        assertTrue(deleteAccount(food)!!.contains("archive"))
        assertEquals(2, db.ledgerDao().getAllPostings().size)
        assertTrue(db.ledgerDao().getAccount(bank) != null)
    }

    @Test fun `investments and the opening balance account are refused`() = runBlocking {
        val deposit = repo.createAccount("FD Oops", AccountType.Asset, kind = AccountKind.FixedDeposit)
        assertTrue(deleteAccount(deposit)!!.contains("Invest"))
        val equity = repo.createAccountIfAbsent("Equity:Opening", AccountType.Equity)
        assertTrue(deleteAccount(equity)!!.contains("system"))
    }

    @Test fun `exportCsv lists every posting with its account and amount`() = runBlocking {
        val bank = repo.createAccount("HDFC Bank", AccountType.Asset)
        val dining = repo.createAccount("Expenses:Dining", AccountType.Expense)
        repo.postTransaction(
            LocalDate.of(2026, 10, 19),
            "Swiggy",
            listOf(
                PostingLine(dining, debit = 486.rupees),
                PostingLine(bank, credit = 486.rupees),
            ),
        )
        val csv = model.exportCsv()
        assertTrue(csv.contains("Swiggy"))
        assertTrue(csv.contains("486.00"))
        assertEquals(3, csv.trim().lines().size) // header + 2 postings
    }

    @Test fun `a name already in use is refused instead of making a second one`() = runBlocking {
        val results = mutableListOf<String?>()
        repeat(2) { model.addAccount("Expenses:Pets", AccountType.Expense) { results += it }; idle() }
        assertEquals(listOf(null, "There is already one called Pets"), results)
        assertEquals(1, db.ledgerDao().getAllAccounts().count { it.name == "Expenses:Pets" })
    }

    @Test fun `a bank account can be made a broker account and back, but only among places that hold money`() = runBlocking {
        val id = repo.createAccount("HDFC", AccountType.Asset)
        model.setKind(id, AccountKind.Bank)
        idle()
        assertEquals(AccountKind.Bank, db.ledgerDao().getAccount(id)!!.kind)
        model.setKind(id, AccountKind.Broker)
        idle()
        assertEquals(AccountKind.Broker, db.ledgerDao().getAccount(id)!!.kind)
        assertTrue(runCatching { repo.setKind(id, AccountKind.FixedDeposit) }.exceptionOrNull() is IllegalArgumentException)
        val deposit = repo.createAccount("SBI FD", AccountType.Asset, kind = AccountKind.FixedDeposit)
        assertTrue(runCatching { repo.setKind(deposit, AccountKind.Bank) }.exceptionOrNull() is IllegalArgumentException)
        val groceries = repo.createAccount("Expenses:Food", AccountType.Expense)
        assertTrue(runCatching { repo.setKind(groceries, AccountKind.Bank) }.exceptionOrNull() is IllegalArgumentException)
    }
}
