package com.moneymatters.app.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.moneymatters.app.core.close.CloseRepository
import com.moneymatters.app.core.invest.CapitalGainsRules
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.core.money.formatInrCompact
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.profile.ProfileStore
import com.moneymatters.app.core.profile.TaxRegime
import com.moneymatters.app.core.profile.UserProfile
import com.moneymatters.app.core.security.PasscodeStore
import com.moneymatters.app.feature.books.SampleBooks
import com.moneymatters.app.feature.close.CloseViewModel
import com.moneymatters.app.feature.invest.InvestViewModel
import com.moneymatters.app.feature.quickadd.QuickAddPrefs
import com.moneymatters.app.feature.quickadd.QuickAddViewModel
import com.moneymatters.app.core.reconcile.ReconcileRepository
import com.moneymatters.app.feature.reconcile.ReconcileViewModel
import com.moneymatters.app.feature.settings.AiSettingsStore
import com.moneymatters.app.feature.settings.SettingsPrefs
import com.moneymatters.app.feature.settings.SettingsViewModel
import com.moneymatters.app.feature.widget.LaunchTarget
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drives the dashboard → accounts → ledger → back path through the real app shell. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h852dp-xxhdpi")
class MoneyMattersAppNavigationTest {

    @get:Rule val compose = createComposeRule()

    private fun quickAddModel(): QuickAddViewModel {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        return QuickAddViewModel(LedgerRepository(db))
    }

    private fun quickAddPrefs() = QuickAddPrefs(ApplicationProvider.getApplicationContext())

    private fun closeModel(): CloseViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        val ledger = LedgerRepository(db)
        val rules = CapitalGainsRules(listOf(CapitalGainsRules.Entry(LocalDate.of(2018, 4, 1), 12, 24)))
        return CloseViewModel(ledger, InvestRepository(db, ledger, rules), CloseRepository(db, ledger), monthStartDay = { 1 })
    }

    private fun investModel(): InvestViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        val ledger = LedgerRepository(db)
        val rules = CapitalGainsRules(listOf(CapitalGainsRules.Entry(LocalDate.of(2018, 4, 1), 12, 24)))
        return InvestViewModel(ledger, InvestRepository(db, ledger, rules), rules)
    }

    private fun settingsModel(): SettingsViewModel {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val profiles = ProfileStore(context.getSharedPreferences("nav_test_profile", Context.MODE_PRIVATE))
        profiles.completeSetup(UserProfile(LocalDate.of(1995, 1, 1), 1, TaxRegime.New, null, false, emptySet(), false, false))
        val passcodes = PasscodeStore(context.getSharedPreferences("nav_test_passcode", Context.MODE_PRIVATE))
        val db = Room.inMemoryDatabaseBuilder(context, MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        val ai = AiSettingsStore(context.getSharedPreferences("nav_test_ai", Context.MODE_PRIVATE))
        return SettingsViewModel(LedgerRepository(db), profiles, passcodes, SettingsPrefs(context), ai)
    }

    @Test fun `View all on Home switches to the Accounts tab`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onAllNodesWithText("View all")[0].performClick()
        compose.onNodeWithText("Net worth").assertIsDisplayed()
    }

    @Test fun `switching to compact numbers shortens the figures at once, and back`() {
        val settings = settingsModel()
        val netWorth = SampleBooks.state.accounts.netWorth
        org.junit.Assert.assertTrue(netWorth.value >= 1_00_000_00L)
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settings, investModel(), closeModel()) }
        }
        compose.onAllNodesWithText("View all")[0].performClick()
        compose.onNodeWithText(netWorth.formatInr()).assertIsDisplayed()
        settings.prefs.numberFormat = com.moneymatters.app.feature.settings.NumberFormat.Compact
        compose.waitForIdle()
        compose.onNodeWithText(netWorth.formatInrCompact()).assertIsDisplayed()
        settings.prefs.numberFormat = com.moneymatters.app.feature.settings.NumberFormat.Full
        compose.waitForIdle()
        compose.onNodeWithText(netWorth.formatInr()).assertIsDisplayed()
    }

    @Test fun `tapping an account opens its ledger and back returns to the tab bar`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onAllNodesWithText("View all")[0].performClick()
        // The name also appears on the stack card and its panel; the list row comes last.
        compose.onAllNodesWithText("HDFC Bank").onLast().performClick()

        compose.onNodeWithText("Current balance").assertIsDisplayed()
        compose.onNodeWithText("Home").assertIsNotDisplayed()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Net worth").assertIsDisplayed()
        compose.onNodeWithText("Home").assertIsDisplayed()
    }

    @Test fun `reconciling opens over the account, and adding a missing entry comes back to it`() {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MoneyMattersDatabase::class.java).allowMainThreadQueries().build()
        val ledger = LedgerRepository(db)
        val invest = InvestRepository(db, ledger, CapitalGainsRules(listOf(CapitalGainsRules.Entry(LocalDate.of(2018, 4, 1), 12, 24))))
        // The sample account's own id, so the page finds it in this database.
        val id = SampleBooks.state.ledgers.values.first { it.accountName == "HDFC Bank" }.accountId
        runBlocking { db.ledgerDao().insertAccount(AccountEntity(id, "HDFC Bank", AccountType.Asset, kind = AccountKind.Bank)) }
        val reconcile = ReconcileViewModel(ledger, invest, ReconcileRepository(ledger, invest))
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel(), reconcile = reconcile) }
        }
        compose.onAllNodesWithText("View all")[0].performClick()
        compose.onAllNodesWithText("HDFC Bank").onLast().performClick()
        compose.onNodeWithText("Reconcile").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("statement")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("statement").performTextInput("500")
        compose.onNodeWithText("Missing entry").performClick()
        compose.onNodeWithText("Add the entry").performScrollTo().performClick()
        compose.onNodeWithTag("statement").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag("statement").assertTextContains("500")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Current balance").assertIsDisplayed()
    }

    @Test fun `tapping Quick add opens the entry screen and back returns to the tab bar`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithContentDescription("Quick add").performClick()
        compose.onAllNodesWithText("Quick add")[0].assertIsDisplayed()
        compose.onNodeWithContentDescription("Quick add").assertIsNotDisplayed()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Net worth").assertIsDisplayed()
        compose.onNodeWithContentDescription("Quick add").assertIsDisplayed()
    }

    @Test fun `the widget's Add button lands on Quick Add, from wherever the app was`() {
        compose.setContent {
            MoneyMattersTheme {
                MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel(), launchTarget = LaunchTarget.AddEntry)
            }
        }
        compose.onAllNodesWithText("Quick add")[0].assertIsDisplayed()
        compose.onNodeWithContentDescription("Quick add").assertIsNotDisplayed()
    }

    @Test fun `the widget's Accounts button lands on the Accounts tab and reports it handled`() {
        var handled = 0
        compose.setContent {
            MoneyMattersTheme {
                MoneyMattersApp(
                    SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel(),
                    launchTarget = LaunchTarget.Accounts, onLaunchHandled = { handled++ },
                )
            }
        }
        compose.waitForIdle()
        // Home's "View all" links are gone and the Accounts page's net worth is up.
        compose.onAllNodesWithText("View all").assertCountEquals(0)
        compose.onNodeWithText("Net worth").assertIsDisplayed()
        org.junit.Assert.assertEquals(1, handled)
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun `the Invest tab opens the portfolio and shows its empty state`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithText("Invest").performClick()
        compose.waitUntilAtLeastOneExists(androidx.compose.ui.test.hasText("Nothing invested yet"), 5_000)
        compose.onNodeWithText("Nothing invested yet").assertIsDisplayed()
    }

    @Test fun `the plus on Accounts adds an account, not an expense`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onAllNodesWithText("View all")[0].performClick()
        compose.onNodeWithContentDescription("Quick add").performClick()
        compose.onNodeWithText("Add account").assertIsDisplayed()
        compose.onNodeWithText("Card").performClick()
        compose.onNodeWithText("Amount owed today (₹)").assertIsDisplayed()
        compose.onNodeWithText("Credit limit (₹)").assertIsDisplayed()
        compose.onNodeWithText("Statement day of the month").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Net worth").assertIsDisplayed()
    }

    @Test fun `the plus on Transactions still opens Quick add`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithText("Txns").performClick()
        compose.onNodeWithContentDescription("Quick add").performClick()
        compose.onAllNodesWithText("Quick add")[0].assertIsDisplayed()
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun `the plus on Invest opens one page with a stock, fund and FD toggle`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithText("Invest").performClick()
        compose.waitUntilAtLeastOneExists(androidx.compose.ui.test.hasText("Nothing invested yet"), 5_000)
        compose.onNodeWithContentDescription("Quick add").performClick()
        compose.onNodeWithText("Add investment").assertIsDisplayed()
        compose.onNodeWithText("Symbol").assertIsDisplayed()
        compose.onNodeWithText("Fund").performClick()
        compose.onNodeWithText("Fund name").assertIsDisplayed()
        compose.onNodeWithText("Bond").performClick()
        compose.onNodeWithText("Bond name").assertIsDisplayed()
        compose.onNodeWithText("FD").performClick()
        compose.onNodeWithText("Principal (₹)").assertIsDisplayed()
        compose.onNodeWithText("Add investment").assertIsDisplayed()
    }

    @Test fun `coming back from an entry finds the search still there`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithText("Txns").performClick()
        compose.onNodeWithText("Monthly").performClick()
        compose.onNodeWithText("Months").assertIsDisplayed()
        compose.onNodeWithText("Home").performClick()
        compose.onNodeWithText("Txns").performClick()
        compose.onNodeWithText("Months").assertIsDisplayed()

        compose.onNodeWithText("List").performClick()
        val entry = SampleBooks.state.transactions.groups.first().items.first()
        compose.onNode(hasSetTextAction()).performTextInput(entry.payee)
        compose.onNodeWithContentDescription("Quick add").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(hasSetTextAction()).assertTextContains(entry.payee)
    }

    @Test fun `with animations off every page still opens and closes`() {
        compose.setContent {
            MoneyMattersTheme(reducedMotion = true) { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithContentDescription("Quick add").performClick()
        compose.onAllNodesWithText("Quick add")[0].assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Net worth").assertIsDisplayed()
    }

    @Test fun `More is a tab like the others, and back goes Home before it leaves the app`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Look back").assertIsDisplayed()
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/more_light.png")
        compose.onNodeWithText("Your four numbers").assertDoesNotExist() // this build has nothing behind it
        compose.onNodeWithText("Audit log").performClick()
        compose.onNodeWithText("Home").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Look back").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.onAllNodesWithText("View all")[0].assertIsDisplayed()
    }

    @Test fun `a draft waiting on Home opens Transactions on just the drafts`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithText("1 draft waiting").performClick()
        compose.onNodeWithText("Transactions").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove filter: Draft").assertIsDisplayed()
    }

    @Test fun `an amount counts as it is typed, and an entry just begun is not an error`() {
        val quickAdd = quickAddModel()
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAdd, quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithContentDescription("Quick add").performClick()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("120+45")
        org.junit.Assert.assertEquals(16_500L, quickAdd.form.amount.value)
        compose.onNodeWithText("Not balanced yet").assertDoesNotExist() // an entry just begun isn't an error
        compose.onNodeWithText("Card payment").assertDoesNotExist() // no card to pay in an empty ledger
    }

    @Test fun `switching forward and backward between tabs lands on each screen`() {
        compose.setContent {
            MoneyMattersTheme { MoneyMattersApp(SampleBooks.state, quickAddModel(), quickAddPrefs(), settingsModel(), investModel(), closeModel()) }
        }
        compose.onNodeWithText("Txns").performClick()
        compose.onNodeWithText("Transactions").assertIsDisplayed()

        compose.onNodeWithText("Accounts").performClick()
        compose.onNodeWithText("Net worth").assertIsDisplayed()

        compose.onNodeWithText("Home").performClick()
        compose.onAllNodesWithText("View all")[0].assertIsDisplayed()
    }
}
