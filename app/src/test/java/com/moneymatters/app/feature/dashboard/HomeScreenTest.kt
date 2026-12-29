package com.moneymatters.app.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.budget.monthNumbers
import com.moneymatters.app.core.budget.numbersState
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.feature.books.SampleBooks
import com.moneymatters.app.feature.books.buildBooks
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.ui.components.Tone
import androidx.compose.ui.test.onNodeWithContentDescription
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h1400dp-xxhdpi")
class HomeScreenTest {

    @get:Rule val compose = createComposeRule()

    private var opened: String? = null
    private var target: NeedsYouTarget? = null

    /** What the sample books have waiting, plus late money, as the app would work it out. */
    private val waiting = listOf(NeedsYouItem("Car loan EMI", "₹9,500 was due 2 days ago", "Overdue", Tone.Negative, NeedsYouTarget.Loan("car-loan"))) +
        needsYouItems(LocalDate.of(2026, 10, 20), SampleBooks.state.transactions)

    private fun show(state: HomeState, dark: Boolean = false, attention: List<NeedsYouItem> = waiting, numbers: com.moneymatters.app.feature.budgets.NumbersState? = null) = compose.setContent {
        MoneyMattersTheme(darkTheme = dark) {
            // The app shell paints the canvas; do the same so the dark render is true to life.
            Box(Modifier.background(MoneyTheme.colors.canvas)) {
                HomeScreen(state, attention = attention, onAttention = { target = it }, numbers = numbers, onOpenNumbers = { opened = "numbers" }, onOpenAccounts = { opened = "accounts" }, onOpenAccount = { opened = it }, onOpenTransactions = { opened = "transactions" }, onOpenTransaction = { opened = it })
            }
        }
    }

    @Test fun `with pay to measure against, Home leads with the guilt-free money left`() {
        show(SampleBooks.state.home, numbers = numbersState(monthNumbers(100_000, 48_000, 8_000, 5_000, 16_500)))
        compose.onNodeWithText("Guilt-free money left").assertIsDisplayed()
        compose.onNodeWithText("₹8,500").assertIsDisplayed()
        compose.onNodeWithText("₹13,000 put away this month").performClick()
        assertEquals("numbers", opened)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home_numbers_light.png")
    }

    @Test fun `the month leads, then what is waiting, accounts and recent entries`() {
        show(SampleBooks.state.home)
        compose.onNodeWithText("Net worth").assertIsDisplayed()
        compose.onNodeWithText("Spent since 1 Oct").assertIsDisplayed()
        compose.onNodeWithText("Needs you").assertIsDisplayed()
        compose.onAllNodesWithText("₹72,000")[0].assertIsDisplayed()
        compose.onNodeWithText("1 draft waiting").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home_light.png")
    }

    @Test fun `rows open their pages`() {
        show(SampleBooks.state.home)
        compose.onNodeWithContentDescription("Account cards", substring = true).performClick()
        assertEquals("hdfc-bank", opened)
        compose.onNodeWithText("1 draft waiting").performClick()
        assertEquals(NeedsYouTarget.Drafts, target)
        compose.onAllNodesWithText("View all")[0].performClick()
        assertEquals("accounts", opened)
        opened = null
        compose.onNodeWithText("Net worth").performClick()
        assertEquals("accounts", opened)
    }

    @Test fun `with nothing waiting there is no Needs you module`() {
        show(SampleBooks.state.home, attention = emptyList())
        compose.onNodeWithText("Needs you").assertDoesNotExist()
    }

    @Test fun `a long list folds after three, and opens on a tap`() {
        show(SampleBooks.state.home, attention = List(6) { NeedsYouItem("Thing $it", "", "Due", Tone.Info, NeedsYouTarget.Numbers) })
        compose.onNodeWithText("Thing 2").assertIsDisplayed()
        compose.onNodeWithText("Thing 3").assertDoesNotExist()
        compose.onNodeWithText("3 more").performClick()
        compose.onNodeWithText("Thing 5").assertExists()
    }

    @Test fun `spending more than came in says by how much`() {
        show(SampleBooks.state.home.copy(income = 10_000.rupees, spent = 12_500.rupees))
        compose.onNodeWithText("Over by").assertIsDisplayed()
        compose.onNodeWithText("₹2,500").assertIsDisplayed()
    }

    @Test fun `an empty ledger says so instead of showing zeros everywhere`() {
        show(buildBooks(LedgerSnapshot(emptyList(), emptyList(), emptyList(), emptyList()), LocalDate.of(2026, 10, 20)).home, attention = emptyList())
        compose.onNodeWithText("No pinned accounts. Pin one from its card in Accounts.").assertIsDisplayed()
        compose.onNodeWithText("No transactions yet. Tap + to add one.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home_empty.png")
    }

    @Test fun `dark theme renders`() {
        show(SampleBooks.state.home, dark = true)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/home_dark.png")
    }
}
