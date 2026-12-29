package com.moneymatters.app.feature.budgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.budget.FourNumber
import com.moneymatters.app.core.budget.MonthNumbers
import com.moneymatters.app.core.budget.NumbersPlan
import com.moneymatters.app.core.budget.monthNumbers
import com.moneymatters.app.core.budget.numbersState
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h1500dp-xxhdpi")
class NumbersScreenTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 10, 20)

    private fun months(vararg savings: Int, current: MonthNumbers): Array<MonthNumbers> =
        (savings.mapIndexed { i, s -> monthNumbers(100_000, 52_000, s, 6_000 + 900 * i, 24_000, LocalDate.of(2026, 10, 1).minusMonths((savings.size - i).toLong())) } + current).toTypedArray()

    private val current = monthNumbers(100_000, 48_000, 13_400, 7_100, 16_500).copy(
        spentOn = mapOf("rent" to 30_000.rupees, "food" to 8_500.rupees, "loan" to 9_500.rupees, "dining" to 11_000.rupees, "travel" to 5_500.rupees),
        fixedAccounts = setOf("rent", "food", "loan"), setAsideIn = mapOf("broker" to 12_000.rupees, "fd" to 5_000.rupees, "sip" to 3_500.rupees), movedToInvestments = 3_600.rupees,
    )
    private val state = numbersState(*months(6_000, 11_000, 9_000, 12_500, 10_500, 14_200, 12_000, current = current)).copy(
        names = mapOf("rent" to "Rent", "food" to "Groceries", "loan" to "Car loan", "dining" to "Dining", "travel" to "Travel", "broker" to "My Broker", "fd" to "SBI FD", "sip" to "Index fund"),
        loanIds = setOf("loan"), investmentIds = setOf("sip"), everydayAccounts = listOf(EverydayAccount("b1", "HDFC Bank"), EverydayAccount("b2", "Trading account")),
    )

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) = compose.setContent {
        MoneyMattersTheme(darkTheme = dark) { Box(Modifier.background(MoneyTheme.colors.canvas)) { content() } }
    }

    @Test fun `progress names the next thing in rupees`() {
        val p = state.savings
        assertEquals(NextGoal.Beat(800.rupees + Paise(1), "August"), p.next())
        assertEquals(NextGoal.Record(200.rupees, "August"), p.next(1_000.rupees))
        assertEquals(NextGoal.Plan(400.rupees), numbersState(monthNumbers(100_000, 0, 9_600, 0, 0)).savings.next())
        assertEquals("Plan met. ₹801 more beats August, your best month", goalLine(p.next(), p.target))
    }

    @Test fun `a running month can't break a streak, but adds to it once it meets the plan`() {
        assertEquals(5, state.savings.streak) // June to September, and October itself
        assertEquals(2, numbersState(*months(6_000, 11_000, 12_000, current = monthNumbers(100_000, 0, 1_000, 0, 0))).savings.streak)
    }

    @Test fun `trying an amount shows what it does to the month`() {
        val w = whatIf(state, FourNumber.Savings, 2_000.rupees)
        assertEquals(15, w.share)
        assertEquals(6_500.rupees, w.guiltFreeAfter)
        assertEquals(8, w.daysCovered) // 15,400 of the usual 52,000 a month
        assertEquals(184_800.rupees, w.overAYear)
        assertNull(whatIf(state, FourNumber.Investments, 2_000.rupees).daysCovered)
    }

    @Test fun `steps are sized to the plan`() {
        assertEquals(listOf(1_000, 2_000, 5_000).map { it.rupees }, trySteps(10_000.rupees))
        assertEquals(listOf(100, 200, 500).map { it.rupees }, trySteps(500.rupees))
    }

    @Test fun `the overview shows the four numbers and opens one`() {
        var opened: FourNumber? = null
        show { NumbersOverview(state, today, { opened = it }, {}, {}) }
        compose.onNodeWithText("Guilt-free money left").assertIsDisplayed()
        compose.onNodeWithText("₹8,500").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/numbers_overview_light.png")
        compose.onNodeWithText("₹2,900 more reaches your plan of ₹10,000").performClick()
        assertEquals(FourNumber.Investments, opened)
    }

    @Test fun `the overview in dark`() {
        show(dark = true) { NumbersOverview(state, today, {}, {}, {}) }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/numbers_overview_dark.png")
    }

    @Test fun `savings - trying an amount, moving it, and marking the broker account`() {
        var moved: Paise? = null
        val counted = mutableListOf<Pair<String, Boolean>>()
        show { SetAsideDetail(state, FourNumber.Savings, { moved = it }, { id, broker -> counted += id to broker }, {}) }
        compose.onNodeWithText("+₹2,000").performClick()
        compose.onNodeWithText("Your best month, ₹1,200 ahead of August").assertIsDisplayed()
        compose.onNodeWithText("Trading account").performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/numbers_savings_light.png")
        compose.onNodeWithText("Move ₹2,000").performClick()
        assertEquals(2_000.rupees, moved)
        compose.onNodeWithText("A broker account").performClick()
        assertEquals(listOf("b2" to true), counted)
    }

    @Test fun `investments in dark`() {
        show(dark = true) { SetAsideDetail(state, FourNumber.Investments, {}, { _, _ -> }, {}) }
        compose.onNodeWithText("Bought with this month's savings").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/numbers_investments_dark.png")
    }

    @Test fun `a category moves to the other number, a loan can't`() {
        var moved: String? = null
        show { SpendingDetail(state, FourNumber.Fixed, today, { moved = it }, {}) }
        compose.onNodeWithText("Groceries").performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/numbers_fixed_light.png")
        compose.onNodeWithText("Move to guilt-free").performClick()
        assertEquals("Groceries", moved)
        compose.onNodeWithText("Car loan").performClick()
        compose.onNodeWithText("Move to guilt-free").assertDoesNotExist()
    }

    @Test fun `the plan changes one share at a time`() {
        val changes = mutableListOf<Pair<FourNumber, Int>>()
        show { PlanContent(NumbersPlan(55, 10, 10), state, { n, p -> changes += n to p }, {}, {}) }
        compose.onNodeWithContentDescription("More for Savings").performClick()
        compose.onNodeWithContentDescription("Less for Fixed costs").performClick()
        assertEquals(listOf(FourNumber.Savings to 11, FourNumber.Fixed to 54), changes)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/numbers_plan_light.png")
    }

    @Test fun `with no pay it asks for some instead of showing shares`() {
        show { NumbersOverview(numbersState(monthNumbers(0, 0, 0, 0, 700)), today, {}, {}, {}) }
        compose.onNodeWithText("Add this month's income to see each number as a share of it.").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("₹700").fetchSemanticsNodes().isNotEmpty())
    }
}
