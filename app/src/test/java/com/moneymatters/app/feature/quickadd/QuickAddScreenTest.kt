package com.moneymatters.app.feature.quickadd

import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h852dp-xxhdpi")
class QuickAddScreenTest {

    @get:Rule val compose = createComposeRule()

    private var today = LocalDate.of(2026, 10, 20)
    private lateinit var repo: LedgerRepository
    private lateinit var model: QuickAddViewModel
    private lateinit var bank: String
    private lateinit var card: String
    private lateinit var dining: String
    private var saved: String? = null
    private var closed = false

    @Before fun setUp() {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoneyMattersDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        repo = LedgerRepository(db)
        model = QuickAddViewModel(repo, today = { today })
        runBlocking {
            bank = repo.createAccount("HDFC Bank", AccountType.Asset, kind = AccountKind.Bank)
            repo.createAccount("Wallet", AccountType.Asset, kind = AccountKind.Cash)
            card = repo.createAccount("HDFC Regalia", AccountType.Liability, kind = AccountKind.CreditCard)
            dining = repo.createAccount("Expenses:Dining", AccountType.Expense)
            listOf("Groceries", "Transport", "Bills", "Shopping", "Health", "Travel", "Gifts", "Education").forEach { repo.createAccount("Expenses:$it", AccountType.Expense) }
            val salary = repo.createAccount("Income:Salary", AccountType.Income)
            repo.postTransaction(LocalDate.of(2026, 10, 1), "Acme Corp", listOf(PostingLine(bank, debit = 72_000.rupees), PostingLine(salary, credit = 72_000.rupees)))
            repo.postTransaction(LocalDate.of(2026, 10, 12), "Swiggy", listOf(PostingLine(dining, debit = 486.rupees), PostingLine(card, credit = 486.rupees)))
        }
    }

    private fun show(dark: Boolean = false) = compose.setContent {
        MoneyMattersTheme(darkTheme = dark) {
            Surface(color = MoneyTheme.colors.canvas) {
                QuickAddScreen(model, QuickAddPrefs(ApplicationProvider.getApplicationContext()), onClose = { closed = true }, onSaved = { saved = it })
            }
        }
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    @Test fun `a repeat expense is an amount and two taps`() {
        show()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithContentDescription("Amount").assertIsFocused() // open and type, no tap first
        compose.onNodeWithContentDescription("Amount").performTextInput("250")
        shot("quick_add_amount")
        compose.onNodeWithText("Acme Corp").assertDoesNotExist() // who pays you isn't who you pay
        compose.onNodeWithText("Swiggy").performClick()
        compose.onAllNodes(hasText("Dining"))[0].assertIsSelected()
        compose.onAllNodes(hasText("HDFC Regalia"))[0].assertIsSelected()
        compose.onNodeWithText("Today").assertIsDisplayed()
        shot("quick_add_ready")
        compose.onNodeWithText("Post").performClick()
        compose.waitForIdle()
        assertEquals("Posted ₹250 · Swiggy", saved)
        assertEquals(true, closed)
        assertEquals(736.rupees, runBlocking { repo.accountBalance(dining) })
    }

    @Test fun `the amount is typed into the figure itself, and a sum turns into its answer when you move on`() {
        show()
        compose.onNodeWithContentDescription("Amount").performTextInput("120+45")
        compose.onNodeWithText("= ₹165").assertIsDisplayed()
        shot("quick_add_sum")
        compose.onNodeWithContentDescription("Amount").performImeAction()
        compose.onNodeWithTag("payee").assertIsFocused()
        compose.onNodeWithText("165").assertIsDisplayed()
        compose.onNodeWithText("= ₹165").assertDoesNotExist()
        assertEquals(Paise(16_500), model.form.amount)
    }

    @Test fun `a new payee needs only a category, because the account is the usual one`() {
        show()
        compose.onNodeWithContentDescription("Amount").performTextInput("90")
        compose.onNodeWithTag("payee").performTextInput("Metro")
        compose.onNodeWithText("Transport").performClick()
        assertEquals(null, missingFrom(model.form))
        assertEquals(card, model.form.fromAccountId)
    }

    @Test fun `a category that isn't among the pills is searched for, then shows as chosen`() {
        show()
        compose.onNodeWithText("Education").assertDoesNotExist()
        compose.onAllNodes(hasText("More"))[0].performScrollTo().performClick()
        compose.onNodeWithTag("search-field").performTextInput("edu")
        compose.onNodeWithText("Education").performScrollTo().performClick()
        compose.onNodeWithTag("search-field").assertDoesNotExist()
        compose.onNodeWithText("Education").assertIsSelected()
    }

    @Test fun `a transfer needs no name`() {
        show(dark = true)
        compose.onNodeWithText("Transfer").performClick()
        compose.onNodeWithContentDescription("Amount").performTextInput("2000")
        compose.onAllNodes(hasText("HDFC Bank"))[0].performScrollTo().performClick()
        compose.onAllNodes(hasText("Wallet"))[1].performScrollTo().performClick()
        shot("quick_add_transfer_dark")
        compose.onNodeWithText("Post").performClick()
        compose.waitForIdle()
        assertEquals("Posted ₹2,000 · HDFC Bank to Wallet", saved)
    }

    @Test fun `posting too early says what is missing and goes there`() {
        show()
        compose.onNodeWithTag("payee").performClick()
        compose.onNodeWithText("Post").performClick()
        compose.onNodeWithText("Enter an amount").assertIsDisplayed()
        compose.onNodeWithContentDescription("Amount").assertIsFocused()
        compose.onNodeWithContentDescription("Amount").performTextInput("90")
        compose.onNodeWithText("Post").performClick()
        compose.onNodeWithText("Add who you paid").assertIsDisplayed()
        compose.onNodeWithTag("payee").assertIsFocused()
        assertEquals(null, saved)
    }

    @Test fun `yesterday is one tap`() {
        show()
        compose.onNodeWithText("Yesterday").performScrollTo().performClick()
        assertEquals(LocalDate.of(2026, 10, 19), model.form.date)
    }

    @Test fun `an untouched form left open overnight is dated today, one already begun keeps its day`() {
        today = today.plusDays(1)
        model.start()
        assertEquals(today, model.form.date)
        model.form = model.form.copy(payee = "Swiggy")
        today = today.plusDays(1)
        model.start()
        assertEquals(today.minusDays(1), model.form.date)
    }

    @Test fun `splitting carries over what was entered, and its lines replace the amount`() {
        show()
        compose.onNodeWithContentDescription("Amount").performTextInput("500")
        compose.onNodeWithText("Swiggy").performClick()
        compose.onNodeWithText("Note, tags, split").performScrollTo().performClick()
        compose.onNodeWithText("Split across accounts").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Amount").assertDoesNotExist()
        compose.onNodeWithText("Total").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("✓ Balanced").assertExists()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(6) // payee, two lines of Dr and Cr, note
        shot("quick_add_split")
        compose.onNodeWithText("Remove split").performScrollTo().performClick()
        assertEquals(500.rupees, model.form.amount)
    }
}
