package com.moneymatters.app.feature.accounts

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import com.moneymatters.app.core.money.formatInr
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h2600dp-xxhdpi")
class AccountsScreenTest {

    @get:Rule val compose = createComposeRule()

    @Test fun `shows net worth and every account group`() {
        compose.setContent { MoneyMattersTheme { AccountsScreen(SampleAccounts.state, onOpenAccount = {}) } }
        compose.onNodeWithText("Net worth").assertIsDisplayed()
        compose.onNodeWithText("Bank & cash").assertIsDisplayed()
        compose.onNodeWithText("Credit cards").assertIsDisplayed()
        compose.onNodeWithText("Loans").assertIsDisplayed()
        compose.onNodeWithText("Earmarks").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/accounts_light.png")
    }

    @Test fun `dark theme renders`() {
        compose.setContent { MoneyMattersTheme(darkTheme = true) { AccountsScreen(SampleAccounts.state, onOpenAccount = {}) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/accounts_dark.png")
    }

    @Test fun `tapping an account row opens its ledger`() {
        var opened: String? = null
        compose.setContent { MoneyMattersTheme { AccountsScreen(SampleAccounts.state, onOpenAccount = { opened = it }) } }
        // The name also appears on the stack card and its panel; the list row comes last.
        compose.onAllNodesWithText("HDFC Bank").onLast().performClick()
        assertEquals("hdfc-bank", opened)
    }

    @Test fun `only the group of the account up front is open, the rest are collapsed`() {
        var opened: String? = null
        compose.setContent { MoneyMattersTheme { AccountsScreen(SampleAccounts.state, onOpenAccount = { opened = it }) } }
        // HDFC Bank leads the stack, so Bank & cash is open and Loans is not. A loan has no card, so its name is nowhere.
        compose.onNodeWithText("Car loan").assertDoesNotExist()
        compose.onAllNodesWithText("HDFC Bank").onLast().performClick()
        assertEquals("hdfc-bank", opened)
    }

    @Test fun `tapping a group header opens it and closes the one that was open`() {
        var opened: String? = null
        compose.setContent { MoneyMattersTheme { AccountsScreen(SampleAccounts.state, onOpenAccount = { opened = it }) } }
        compose.onNodeWithText("Loans").performClick()
        compose.onAllNodesWithText("Car loan").onLast().performClick()
        assertEquals("car-loan", opened)
        assertEquals(1, compose.onAllNodesWithText("HDFC Bank").fetchSemanticsNodes().size) // only its card is left; its row folded away
        compose.onNodeWithText("Loans").performClick()
        compose.onNodeWithText("Car loan").assertDoesNotExist()
    }

    @Test fun `the stack has a card for each bank, cash and credit card account and no other`() {
        compose.setContent { MoneyMattersTheme { AccountsScreen(SampleAccounts.state, onOpenAccount = {}) } }
        val withCard = SampleAccounts.state.groups.flatMap { it.items }.count { it.kind in setOf(AccountKind.Bank, AccountKind.Cash, AccountKind.CreditCard) }
        compose.onNodeWithContentDescription("Account cards, 1 of $withCard", substring = true).assertIsDisplayed()
    }

    @Test fun `with only loans and deposits there is no stack, just their groups`() {
        val state = SampleAccounts.state.let { s -> s.copy(groups = s.groups.map { g -> g.copy(items = g.items.filterNot { it.kind.hasCard }) }.filter { it.items.isNotEmpty() }) }
        compose.setContent { MoneyMattersTheme { AccountsScreen(state, onOpenAccount = {}) } }
        compose.onNodeWithContentDescription("Account cards", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Loans").assertIsDisplayed()
    }

    @Test fun `every group shows its total while folded, and loans lead to their schedules`() {
        var loans = false
        compose.setContent { MoneyMattersTheme { AccountsScreen(SampleAccounts.state, onOpenAccount = {}, onOpenLoans = { loans = true }) } }
        val owed = SampleAccounts.state.groups.single { it.title == "Loans" }.items.sumOf { it.balance.value }
        compose.onNodeWithText("−" + com.moneymatters.app.core.money.Paise(owed).formatInr()).assertIsDisplayed()
        compose.onNodeWithText("Loans").performClick()
        compose.onNodeWithText("EMIs and schedules").performClick()
        assertEquals(true, loans)
    }

    @Test fun `net worth is assets minus liabilities`() {
        val s = SampleAccounts.state
        assertEquals(s.assetsTotal - s.liabilitiesTotal, s.netWorth)
    }
}
