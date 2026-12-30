package com.moneymatters.app.ui.components

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInrCompact
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.feature.accounts.AccountLedgerScreen
import com.moneymatters.app.feature.accounts.SampleLedgers
import com.moneymatters.app.feature.accounts.SampleAccounts
import com.moneymatters.app.feature.accounts.AccountsScreen
import com.moneymatters.app.feature.transactions.SampleTransactions
import com.moneymatters.app.feature.transactions.TransactionDetailScreen
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.onAllNodesWithText
import com.moneymatters.app.feature.books.SampleBooks
import com.moneymatters.app.feature.dashboard.HomeScreen
import com.moneymatters.app.feature.invest.DepositRow
import com.moneymatters.app.feature.invest.InvestScreen
import com.moneymatters.app.feature.invest.InvestState
import com.moneymatters.app.feature.invest.PriceTag
import com.moneymatters.app.feature.loans.LoanRow
import com.moneymatters.app.feature.loans.LoansListContent
import com.moneymatters.app.feature.loans.LoansState
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h2600dp-xxhdpi")
class CompactNumbersTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a signed compact figure carries its sign, and small ones stay whole`() {
        assertEquals("+₹2.4L", 2_40_000.rupees.formatInrCompact(signed = true))
        assertEquals("+₹1.25Cr", 1_25_00_000.rupees.formatInrCompact(signed = true))
        assertEquals("−₹2.4L", (-2_40_000).rupees.formatInrCompact(signed = true))
        assertEquals("+₹72,000", 72_000.rupees.formatInrCompact(signed = true))
        assertEquals("₹0", Paise.Zero.formatInrCompact(signed = true))
        assertEquals("₹2.4L", 2_40_000.rupees.formatInrCompact())
    }

    @Test fun `displayInr follows the setting`() {
        compose.setContent {
            MoneyMattersTheme(compactNumbers = true) { Text(2_40_000.rupees.displayInr()) }
        }
        compose.onNodeWithText("₹2.4L").assertIsDisplayed()
    }

    @Test fun `displayInr is exact when compact numbers are off`() {
        compose.setContent { MoneyMattersTheme { Text(2_40_000.rupees.displayInr()) } }
        compose.onNodeWithText("₹2,40,000").assertIsDisplayed()
    }

    @Test fun `summary figures go compact but an account's own ledger stays exact`() {
        val ledger = SampleLedgers.byAccountId.getValue("hdfc-bank")
        compose.setContent {
            MoneyMattersTheme(compactNumbers = true) { AccountLedgerScreen(ledger, onBack = {}) }
        }
        compose.onNodeWithText("Bal ₹1,84,250").assertIsDisplayed() // the running balance is a record, never shortened
        compose.onNodeWithText("₹1,84,250").assertIsDisplayed() // and so is the balance up top
        compose.onNodeWithText("₹1.84L").assertDoesNotExist()
    }

    @Test fun `the Accounts page shortens its group totals`() {
        compose.setContent { MoneyMattersTheme(compactNumbers = true) { AccountsScreen(SampleAccounts.state, onOpenAccount = {}) } }
        val total = SampleAccounts.state.groups.first().items.sumOf { it.balance.value }
        compose.onNodeWithText(Paise(total).formatInrCompact()).assertIsDisplayed()
    }

    @Test fun `a transaction's detail stays exact`() {
        val big = SampleTransactions.byId.getValue("t2").copy(amount = (-2_40_000).rupees)
        compose.setContent {
            MoneyMattersTheme(compactNumbers = true) { TransactionDetailScreen(big, onBack = {}) }
        }
        compose.onNodeWithText("−₹2,40,000").assertExists()
        compose.onNodeWithText("₹2.4L").assertDoesNotExist()
    }

    @Test fun `Home shortens its net worth`() {
        val home = SampleBooks.state.home.copy(netWorth = 2_40_000.rupees)
        compose.setContent { MoneyMattersTheme(compactNumbers = true) { HomeScreen(home, onOpenAccounts = {}, onOpenAccount = {}, onOpenTransactions = {}, onOpenTransaction = {}) } }
        assertTrue(compose.onAllNodesWithText("₹2.4L").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `the portfolio shortens its value`() {
        val deposit = DepositRow("d1", "HDFC FD 1", "7.00% · quarterly", 1_00_000.rupees, 1_03_500.rupees, PriceTag("Matures in 21 days", Tone.Warning))
        val state = InvestState(emptyList(), 1_00_000.rupees, 2_40_000.rupees, 3_500.rupees, 0.035, 0.07, 0, emptyMap(), deposits = listOf(deposit))
        compose.setContent { MoneyMattersTheme(compactNumbers = true) { InvestScreen(state, onOpenHolding = {}) } }
        assertTrue(compose.onAllNodesWithText("₹2.4L").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `the loans list shortens what is owed`() {
        val due = LocalDate.of(2026, 11, 5)
        val row = LoanRow("l", "Car loan", 900, 9_500.rupees, 5_00_000.rupees, 3_00_000.rupees, 2_00_000.rupees, 40_000.rupees, due, false, 30, 20_000.rupees, due, "HDFC Bank", 7_000.rupees, 2_500.rupees)
        compose.setContent { MoneyMattersTheme(compactNumbers = true) { LoansListContent(LoansState(listOf(row), emptyMap()), {}, {}, {}) } }
        assertTrue(compose.onAllNodesWithText("₹3L").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `a footnote stays folded until asked, and folds again`() {
        compose.setContent { MoneyMattersTheme { FootnoteToggle("Details") { Text("The small print") } } }
        compose.onNodeWithText("The small print").assertDoesNotExist()
        compose.onNodeWithText("Details").performClick()
        compose.onNodeWithText("The small print").assertIsDisplayed()
        compose.onNodeWithText("Details").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("The small print").assertDoesNotExist()
    }

    @Test fun `the theme token reads what the theme was given`() {
        var seen = false
        compose.setContent { MoneyMattersTheme(compactNumbers = true) { seen = MoneyTheme.compactNumbers } }
        assertEquals(true, seen)
    }
}
