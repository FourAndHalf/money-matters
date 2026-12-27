package com.moneymatters.app.feature.reconcile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.core.reconcile.DepositView
import com.moneymatters.app.core.reconcile.DifferenceReason
import com.moneymatters.app.core.reconcile.ReconcileLine
import com.moneymatters.app.core.reconcile.ReconcileView
import com.moneymatters.app.core.reconcile.UnitsView
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
@Config(sdk = [35], qualifiers = "w392dp-h1400dp-xxhdpi")
class ReconcileScreenTest {
    @get:Rule val compose = createComposeRule()

    private val day = LocalDate.of(2026, 11, 30)

    private val view = ReconcileView(
        "bank", "HDFC Bank", isLiability = false, cleared = 40_000.rupees,
        lines = listOf(
            ReconcileLine("a", LocalDate.of(2026, 10, 1), "Salary", 10_000.rupees),
            ReconcileLine("b", LocalDate.of(2026, 10, 5), "Lunch", (-500).rupees),
        ),
    )

    private fun show(state: ReconcileScreenState, note: String = "", onFinish: () -> Unit = {}, onPost: () -> Unit = {}, onToggle: (String) -> Unit = {}, onReason: (DifferenceReason) -> Unit = {}, onAdd: () -> Unit = {}, dark: Boolean = false) {
        compose.setContent { MoneyMattersTheme(darkTheme = dark) {
                Box(Modifier.background(MoneyTheme.colors.canvas)) {
                    ReconcileContent(state, day, note, null, {}, {}, onToggle, {}, onReason, {}, onPost, onAdd, onFinish, {})
                }
            } }
    }

    @Test fun `typed balances accept a minus for an overdrawn account`() {
        assertEquals(48_250.rupees, parseSignedRupees("48,250"))
        assertEquals(Paise(-12_345), parseSignedRupees("-123.45"))
        assertEquals(Paise(-12_345), parseSignedRupees("−123.45"))
        assertNull(parseSignedRupees("abc"))
        assertNull(parseSignedRupees(""))
    }

    @Test fun `the state is balanced only when the statement, cleared and ticked entries agree`() {
        val s = ReconcileScreenState(view, "49500", setOf("a", "b"))
        assertTrue(s.matches)
        assertTrue(s.canFinish)
        assertFalse(ReconcileScreenState(view, "49500", setOf("a")).matches)
        assertFalse(ReconcileScreenState(view, "", setOf("a", "b")).canFinish) // no statement yet
        assertTrue(ReconcileScreenState(view.copy(lines = emptyList()), "40000", emptySet()).canFinish) // nothing new, but the balance can be confirmed
        assertEquals(1, ReconcileScreenState(view, "", setOf("a")).leftOut)
    }

    @Test fun `the screen lists the entries and what is already reconciled`() {
        show(ReconcileScreenState(view, "", emptySet()))
        compose.onNodeWithText("Salary").assertIsDisplayed()
        compose.onNodeWithText("Lunch").assertIsDisplayed()
        compose.onNodeWithText("Already reconciled: ₹40,000.00").assertIsDisplayed()
        compose.onNodeWithText("0 of 2 ticked. Untick what the statement doesn't show.").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("What explains the difference?").fetchSemanticsNodes().size) // nothing until a statement balance is typed
    }

    @Test fun `a matching statement shows a tick and enables finishing`() {
        var finished = false
        show(ReconcileScreenState(view, "49500", setOf("a", "b")), onFinish = { finished = true })
        compose.onNodeWithText("✓ Matches").assertIsDisplayed()
        compose.onNodeWithText("Reconcile 2 entries").performClick()
        assertTrue(finished)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/reconcile_match.png")
    }

    @Test fun `a difference is shown with the reasons that fit, and finishing is blocked`() {
        var finished = false
        var picked: DifferenceReason? = null
        show(ReconcileScreenState(view, "49700", setOf("a", "b")), onFinish = { finished = true }, onReason = { picked = it })
        compose.onNodeWithText("₹200.00 out").assertIsDisplayed()
        compose.onNodeWithText("Interest").performClick()
        assertEquals(DifferenceReason.InterestEarned, picked)
        assertEquals(0, compose.onAllNodesWithText("Bank charge").fetchSemanticsNodes().size) // a charge can't raise the balance
        compose.onNodeWithText("Reconcile 2 entries").performClick()
        assertFalse(finished)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/reconcile_difference.png")
    }

    @Test fun `interest books in one tap`() {
        var posted = false
        show(ReconcileScreenState(view, "49700", setOf("a", "b"), DifferenceReason.InterestEarned), onPost = { posted = true })
        compose.onNodeWithText("Book ₹200.00").performClick()
        assertTrue(posted)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/reconcile_interest.png")
    }

    @Test fun `a difference nobody can explain needs a note`() {
        var posted = 0
        val state = ReconcileScreenState(view, "49700", setOf("a", "b"), DifferenceReason.Unknown)
        var note by mutableStateOf("")
        compose.setContent { MoneyMattersTheme { ReconcileContent(state, day, note, null, {}, {}, {}, {}, {}, {}, { posted++ }, {}, {}, {}) } }
        compose.onNodeWithText("Book ₹200.00").performClick()
        assertEquals(0, posted)
        note = "Asked the bank"
        compose.onNodeWithText("Book ₹200.00").performClick()
        assertEquals(1, posted)
    }

    @Test fun `a missing entry goes to the entry page`() {
        var added = false
        show(ReconcileScreenState(view, "49300", setOf("a", "b"), DifferenceReason.Missing), onAdd = { added = true }, dark = true)
        compose.onNodeWithText("Add the entry").performClick()
        assertTrue(added)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/reconcile_missing_dark.png")
    }

    @Test fun `a picked reason that no longer fits is dropped`() {
        assertNull(ReconcileScreenState(view, "49300", setOf("a", "b"), DifferenceReason.InterestEarned).reason)
        assertNull(ReconcileScreenState(view, "49500", setOf("a", "b"), DifferenceReason.Unknown).reason)
    }

    @Test fun `the app's ticks give way to the investor's`() {
        assertEquals(setOf("a", "b"), tickedFor(view, null, emptyMap()))
        assertEquals(setOf("a"), tickedFor(view, 50_000.rupees, emptyMap())) // lunch hasn't reached the bank
        assertEquals(setOf("a", "b"), tickedFor(view, 50_000.rupees, mapOf("b" to true)))
    }

    private val deposit = DepositView("fd", "SBI FD", 1_00_000.rupees, booked = 1_02_000.rupees, expected = 1_04_200.rupees, startedOn = LocalDate.of(2026, 4, 1), confirmedOn = null)

    @Test fun `a deposit takes its value or its interest, and says what it will book`() {
        val byValue = DepositCheckState(deposit, "1,04,315", DepositFigure.Value)
        assertEquals(2_315.rupees, byValue.toBook)
        assertEquals(115.rupees, byValue.offBy)
        assertEquals(byValue.value, DepositCheckState(deposit, "4315", DepositFigure.Interest).value)
        assertFalse(DepositCheckState(deposit, "4315", DepositFigure.Value).canFinish) // the interest typed as the value
        assertFalse(DepositCheckState(deposit, "", DepositFigure.Value).canFinish)

        var finished = false
        compose.setContent { MoneyMattersTheme { DepositCheckContent(byValue, day, null, {}, {}, {}, { finished = true }, {}) } }
        compose.onNodeWithText("Books ₹2,315.00 as interest").assertIsDisplayed()
        compose.onNodeWithText("Confirm value").performClick()
        assertTrue(finished)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/reconcile_deposit.png")
    }

    private val units = UnitsView("inf", "Infosys (INFY)", "h", Units.whole(10), null)

    @Test fun `a holding compares units and leads to the holding when they differ`() {
        assertTrue(UnitsCheckState(units, "10").canFinish)
        var opened = false
        var finished = false
        compose.setContent { MoneyMattersTheme { UnitsCheckContent(UnitsCheckState(units, "12"), day, null, {}, {}, { opened = true }, { finished = true }, {}) } }
        compose.onNodeWithText("2 more than your books").assertIsDisplayed()
        compose.onNodeWithText("Confirm units").performClick()
        assertFalse(finished)
        compose.onNodeWithText("Open the holding").performClick()
        assertTrue(opened)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/reconcile_units.png")
    }

    @Test fun `tapping an entry ticks it`() {
        var toggled: String? = null
        show(ReconcileScreenState(view, "", emptySet()), onToggle = { toggled = it })
        compose.onNodeWithText("Lunch").performClick()
        assertEquals("b", toggled)
    }

    @Test fun `a card asks for the amount owed`() {
        show(ReconcileScreenState(view.copy(isLiability = true), "", emptySet()))
        compose.onNodeWithText("Amount owed on the statement (₹)").assertIsDisplayed()
    }

    @Test fun `with nothing waiting the screen says so`() {
        show(ReconcileScreenState(view.copy(lines = emptyList()), "", emptySet()))
        compose.onNodeWithText("Nothing is waiting to be reconciled.").assertIsDisplayed()
    }
}
