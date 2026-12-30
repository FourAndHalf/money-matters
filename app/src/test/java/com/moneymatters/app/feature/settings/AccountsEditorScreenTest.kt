package com.moneymatters.app.feature.settings

import android.content.Context
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.invest.TDS_RECEIVABLE
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.profile.ProfileStore
import com.moneymatters.app.core.profile.TaxRegime
import com.moneymatters.app.core.profile.UserProfile
import com.moneymatters.app.core.security.LockTimeout
import com.moneymatters.app.core.security.PasscodeStore
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h900dp-xxhdpi")
class AccountsEditorScreenTest {
    @get:Rule val compose = createComposeRule()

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

    @After fun tearDown() = db.close()

    private var asked: AccountKind? = null

    private suspend fun fill() {
        repo.createAccount("HDFC Bank", AccountType.Asset, kind = AccountKind.Bank)
        repo.createAccount("Wallet", AccountType.Asset, kind = AccountKind.Cash)
        repo.createAccount("HDFC Regalia", AccountType.Liability, kind = AccountKind.CreditCard)
        repo.createAccount("SBI deposit", AccountType.Asset, kind = AccountKind.FixedDeposit)
        repo.createAccount("Gold", AccountType.Asset)
        repo.createAccount("EPF", AccountType.Asset, inNetWorth = false)
        repo.createAccount("Equity:Opening", AccountType.Equity)
        repo.createAccount(TDS_RECEIVABLE, AccountType.Asset)
        listOf("Groceries", "Dining", "Shopping", "Subscriptions").forEach { repo.createAccount("Expenses:$it", AccountType.Expense) }
        listOf("Salary", "Capital Gains").forEach { repo.createAccount("Income:$it", AccountType.Income) }
    }

    private fun show(dark: Boolean = false) {
        runBlocking { fill() }
        compose.setContent {
            MoneyMattersTheme(darkTheme = dark) { Surface(color = MoneyTheme.colors.canvas) { AccountsEditorScreen(model, onBack = {}, onAddAccount = { asked = it }) } }
        }
        compose.waitForIdle()
    }

    private fun scrollTo(text: String) = compose.onNode(hasScrollAction()).performScrollToNode(hasText(text))
    private fun capture(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    private fun account(name: String) = runBlocking { db.ledgerDao().getAllAccounts().single { it.name == name } }

    @Test fun `accounts are grouped, and an asset can say it is a bank`() {
        show()
        compose.onNodeWithText("Bank & cash").assertIsDisplayed()
        capture("accounts_editor")
        compose.onNodeWithText("Groceries").assertDoesNotExist()
        compose.onNodeWithText("HDFC Regalia").assertDoesNotExist()
        compose.onNodeWithText("Liabilities").performClick()
        compose.onNodeWithText("HDFC Regalia").assertIsDisplayed()
        compose.onNodeWithText("HDFC Bank").assertDoesNotExist()
        capture("accounts_editor_liabilities")
        compose.onNodeWithText("+ Card or loan").performClick()
        assertEquals(AccountKind.CreditCard, asked)
        compose.onNodeWithText("Assets").performClick()
        scrollTo("Gold")
        compose.onNodeWithText("Gold").performClick()
        capture("accounts_editor_open")
        compose.onNodeWithText("Bank account").performClick()
        compose.waitForIdle()
        assertEquals(AccountKind.Bank, account("Gold").kind)
        scrollTo("Broker account")
        compose.onNodeWithText("Broker account").performClick()
        compose.waitForIdle()
        assertEquals(AccountKind.Broker, account("Gold").kind)
        capture("accounts_editor_broker")
        scrollTo("Kept by the app")
        compose.onNodeWithText("TDS Receivable").assertDoesNotExist()
        compose.onNodeWithText("Kept by the app").performClick()
        scrollTo("Kept by the app")
        compose.onNodeWithText("TDS Receivable").assertExists()
    }

    @Test fun `opening a category shows what can be changed`() {
        show(dark = true)
        compose.onNodeWithText("Categories").performClick()
        compose.onNodeWithText("Everything else").assertIsDisplayed()
        compose.onNodeWithText("Archive").assertDoesNotExist()
        compose.onNodeWithText("Dining").performClick()
        capture("categories_editor_dark")
        compose.onNodeWithText("Archive").performClick()
        compose.waitForIdle()
        assertTrue(account("Expenses:Dining").isArchived)
    }

    @Test fun `new categories go to the side they were added on`() {
        show()
        compose.onNodeWithText("Categories").performClick()
        capture("categories_editor")
        compose.onNodeWithText("+ Add category").performClick()
        compose.onNodeWithTag("new-name").performTextInput("Dining")
        compose.onNodeWithText("Add").performClick()
        compose.onNodeWithText("There is already one called Dining").assertIsDisplayed()
        compose.onAllNodes(hasText("Income"))[0].performClick()
        capture("categories_editor_income")
        compose.onNodeWithText("+ Add category").performClick()
        compose.onNodeWithTag("new-name").performTextInput("Tips")
        compose.onNodeWithText("Add").performClick()
        compose.waitForIdle()
        assertTrue(runBlocking { db.ledgerDao().getAllAccounts() }.any { it.type == AccountType.Income && it.name == "Income:Tips" })
    }

    @Test fun `adding a card comes back to the liabilities it was opened from`() {
        runBlocking { fill() }
        compose.setContent { MoneyMattersTheme { Surface(color = MoneyTheme.colors.canvas) { SettingsScreen(model, onClose = {}) } } }
        compose.onNodeWithText("Accounts & categories").performClick()
        compose.onNodeWithText("Liabilities").performClick()
        compose.onNodeWithText("+ Card or loan").performClick()
        compose.onNodeWithText("Save account").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("HDFC Regalia").assertIsDisplayed()
        // Left for good, it opens on Assets again.
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Accounts & categories").performClick()
        compose.onNodeWithText("HDFC Bank").assertIsDisplayed()
    }

    @Test fun `making a category essential moves it to the essentials`() {
        show()
        compose.onNodeWithText("Categories").performClick()
        compose.onNodeWithText("Dining").performClick()
        compose.onNode(isToggleable()).performClick()
        compose.onAllNodes(hasText("Dining"))[0].assertIsDisplayed()
        assertTrue("Dining" in model.profileForm.essentialCategories)
    }
}
