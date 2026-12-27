package com.moneymatters.app.feature.reconcile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.close.CleanStartRepository
import com.moneymatters.app.core.invest.CapitalGainsRules
import com.moneymatters.app.core.invest.Compounding
import com.moneymatters.app.core.invest.Instrument
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.money.UnitPrice
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.core.reconcile.INTEREST_INCOME
import com.moneymatters.app.core.reconcile.ReconcileRepository
import com.moneymatters.app.feature.close.CleanStartScreen
import com.moneymatters.app.feature.close.CleanStartViewModel
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The two pages driven as a person would, over a real database. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h1500dp-xxhdpi")
class ReconcileFlowTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 12, 5)
    private lateinit var ledger: LedgerRepository
    private lateinit var invest: InvestRepository
    private lateinit var db: MoneyMattersDatabase
    private lateinit var bank: String
    private lateinit var deposit: String
    private lateinit var holding: String

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        ledger = LedgerRepository(db)
        invest = InvestRepository(db, ledger, CapitalGainsRules(listOf(CapitalGainsRules.Entry(LocalDate.of(2018, 4, 1), 12, 24))))
        runBlocking {
            bank = ledger.createAccount("HDFC Bank", AccountType.Asset, kind = AccountKind.Bank)
            val food = ledger.createAccount("Expenses:Food", AccountType.Expense)
            val opening = ledger.createAccount("Equity:Opening", AccountType.Equity)
            ledger.postTransaction(LocalDate.of(2026, 9, 1), "Salary", listOf(PostingLine(bank, debit = 50_000.rupees), PostingLine(opening, credit = 50_000.rupees)))
            ledger.postTransaction(LocalDate.of(2026, 11, 28), "Dinner", listOf(PostingLine(food, debit = 1_200.rupees), PostingLine(bank, credit = 1_200.rupees)))
            invest.openDeposit("SBI FD", 1_00_000.rupees, 700, Compounding.Quarterly, LocalDate.of(2026, 1, 1), LocalDate.of(2028, 1, 1), opening)
            deposit = ledger.accountIdByName("SBI FD")!!
            holding = ledger.createAccount("Infosys (INFY)", AccountType.Asset, kind = AccountKind.Investment)
            invest.buy(invest.addHolding(holding, Instrument.Stock, symbol = "INFY"), LocalDate.of(2026, 10, 3), Units.whole(10), UnitPrice.rupees(100), 1_000.rupees, opening, "Buy")
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `typing a balance matches the entries, books the interest and finishes`() {
        val model = ReconcileViewModel(ledger, invest, ReconcileRepository(ledger, invest)) { today }
        var done: String? = null
        compose.setContent { MoneyMattersTheme { ReconcileScreen(model, onBack = {}, onDone = { done = it }) } }
        model.open(bank, LocalDate.of(2026, 11, 30))
        waitFor("Dinner")
        compose.onNodeWithTag("statement").performTextInput("48915")
        waitFor("₹115.00 out")
        compose.onNodeWithText("Interest").performClick()
        waitFor("Book ₹115.00")
        compose.onNodeWithText("Book ₹115.00").performClick()
        waitFor("✓ Matches")
        compose.onNodeWithText("Reconcile 3 entries").performClick()
        compose.waitUntil(10_000) { compose.waitForIdle(); done != null }
        assertEquals("HDFC Bank agrees up to 30 Nov 2026", done)
        val s = runBlocking { ledger.snapshot().first() }
        assertEquals((-115).rupees, runBlocking { ledger.accountBalance(s.accounts.single { it.name == INTEREST_INCOME }.id) })
    }

    @Test fun `a statement can't be dated after today`() {
        val model = ReconcileViewModel(ledger, invest, ReconcileRepository(ledger, invest)) { today }
        model.setStatementDate(today.plusDays(3))
        assertEquals(today, model.date)
    }

    @Test fun `a clean start takes the real figures and locks what came before`() {
        cleanStart(dark = false)
        compose.onNodeWithTag("figure-$bank").performTextInput("48915")
        compose.onNodeWithTag("figure-$deposit").performTextInput("106700")
        compose.onNodeWithTag("figure-$holding").performTextInput("10")
        waitFor("+₹115.00 to book")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/clean_start.png")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Start clean").and(hasText("From").not()))
        compose.onNodeWithTag("clean-start-name").performTextInput("november 2026")
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/clean_start_ready.png")
        compose.onAllNodesWithText("Start clean")[1].performClick()
        compose.waitUntil(10_000) { compose.waitForIdle(); done != null }
        assertEquals("Clean start from 30 Nov 2026", done)
        assertEquals(48_915.rupees, runBlocking { ledger.accountBalance(bank) })
        assertEquals(1_06_700.rupees, runBlocking { ledger.accountBalance(deposit) })
        assertTrue(runBlocking { ledger.snapshot().first() }.closedPeriods.single().unchecked)
    }

    @Test fun `units that differ are explained and nothing starts`() {
        cleanStart(dark = true)
        compose.onNodeWithTag("figure-$holding").performTextInput("12")
        waitFor("Your books hold a different number. Add the missing buy or sale on the Invest page first.")
        compose.onAllNodesWithText("Fix the figures marked above first").onFirst().assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/clean_start_dark.png")
    }

    private var done by mutableStateOf<String?>(null)

    private fun cleanStart(dark: Boolean) {
        val model = CleanStartViewModel(ledger, invest, CleanStartRepository(db, ledger, invest), monthStartDay = { 1 }) { today }
        compose.setContent {
            MoneyMattersTheme(darkTheme = dark) { Box(Modifier.background(MoneyTheme.colors.canvas)) { CleanStartScreen(model, onBack = {}, onDone = { done = it }, onBackup = {}) } }
        }
        waitFor("Fixed deposits")
    }
}
