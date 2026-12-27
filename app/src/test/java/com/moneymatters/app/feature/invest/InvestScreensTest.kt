package com.moneymatters.app.feature.invest

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.invest.TradeSide
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import java.time.LocalDate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val Manual = PriceTag("✍ Manual", Tone.Info)

private fun row(id: String, name: String, symbol: String, units: String, cost: Long, market: Long?, tag: PriceTag = Manual) = HoldingRow(
    id = id, name = name, symbol = symbol, unitsLabel = units, cost = cost.rupees, avgCostLabel = "₹1,234.00",
    marketValue = market?.rupees, gain = market?.let { (it - cost).rupees }, gainPercent = market?.let { (it - cost).toDouble() / cost },
    priceLabel = market?.let { "₹1,512.35" }, priceTag = if (market == null) PriceTag("No price", Tone.Neutral) else tag, hasUnits = true,
)

private val infy = row("h1", "Infosys (INFY)", "INFY", "12.5", 1_00_000, 1_20_000)
private val tcs = row("h2", "Tata Consultancy (TCS)", "TCS", "4", 60_000, 54_000)
private val wipro = row("h3", "Wipro (WIPRO)", "WIPRO", "100", 25_000, null)

private val state = InvestState(
    holdings = listOf(infy, tcs, wipro),
    cost = 1_85_000.rupees, value = (1_20_000 + 54_000 + 25_000).rupees, gain = 14_000.rupees, gainPercent = 14_000.0 / 1_60_000,
    xirr = 0.1234, unpricedCount = 1, details = emptyMap(),
)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h1400dp-xxhdpi")
class InvestScreensTest {

    @get:Rule val compose = createComposeRule()

    @Test fun `portfolio shows value, return, each stock with its price status and a warning for unpriced ones`() {
        compose.setContent { MoneyMattersTheme { InvestScreen(state, onOpenHolding = {}) } }
        compose.onNodeWithText("Portfolio value").assertIsDisplayed()
        compose.onNodeWithText("Infosys (INFY)").assertIsDisplayed()
        compose.onNodeWithText("Wipro (WIPRO)").assertIsDisplayed()
        compose.onNodeWithText("No price").assertIsDisplayed()
        compose.onNodeWithText("1 without a price, counted at cost").assertIsDisplayed()
        compose.onNodeWithText("+12.34%").assertIsDisplayed().also { }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_portfolio_light.png")
    }

    @Test fun `portfolio renders in dark`() {
        compose.setContent { MoneyMattersTheme(darkTheme = true) { InvestScreen(state, onOpenHolding = {}) } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_portfolio_dark.png")
    }

    @Test fun `an empty portfolio points at the plus button`() {
        val empty = InvestState(emptyList(), 0.rupees, 0.rupees, 0.rupees, null, null, 0, emptyMap())
        compose.setContent { MoneyMattersTheme { InvestScreen(empty, onOpenHolding = {}) } }
        compose.onNodeWithText("Nothing invested yet").assertIsDisplayed()
        compose.onNodeWithText("Tap + to add a stock, a mutual fund or a fixed deposit.").assertIsDisplayed()
        compose.onNodeWithText("Import").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_empty.png")
    }

    @Test fun `tapping a stock opens it`() {
        var opened: String? = null
        compose.setContent { MoneyMattersTheme { InvestScreen(state, onOpenHolding = { opened = it }) } }
        compose.onNodeWithText("Tata Consultancy (TCS)").performClick()
        assertEquals("h2", opened)
    }

    private val detail = HoldingDetail(
        row = infy,
        lots = listOf(
            LotRow("10 Jan 2025", "10", 40_000.rupees, "Long-term", true),
            LotRow("1 Jun 2026", "2.5", 10_000.rupees, "Short-term", false),
        ),
        transactions = listOf(
            HoldingTxn("t2", "1 Jun 2026", true, "2.5", 10_000.rupees),
            HoldingTxn("t1", "10 Jan 2025", true, "10", 40_000.rupees),
        ),
        prices = listOf(PricePoint("17 Oct 2026", "₹1,512.35", "manual", Manual)),
        xirr = 0.1234,
    )

    @Test fun `holding detail shows facts, lots with holding period, trades and prices`() {
        var sell = false
        compose.setContent { MoneyMattersTheme { HoldingDetailScreen(detail, onBack = {}, onBuy = {}, onSell = { sell = true }, onUpdatePrice = {}) } }
        compose.onNodeWithText("Current value").assertIsDisplayed()
        compose.onNodeWithText("Long-term").assertIsDisplayed()
        compose.onNodeWithText("Short-term").assertIsDisplayed()
        compose.onNodeWithText("Price history").assertIsDisplayed()
        compose.onNodeWithText("Sell").performClick()
        assertTrue(sell)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_holding_light.png")
    }

    @Test fun `a fully sold holding offers no sell button`() {
        val sold = detail.copy(row = infy.copy(hasUnits = false))
        compose.setContent { MoneyMattersTheme { HoldingDetailScreen(sold, onBack = {}, onBuy = {}, onSell = {}, onUpdatePrice = {}) } }
        assertEquals(0, compose.onAllNodesWithText("Sell").fetchSemanticsNodes().size)
    }

    @Test fun `the buy form shows the implied price once units and amount are typed`() {
        val form = TradeForm(TradeSide.Buy, LocalDate.of(2026, 10, 20), symbol = "INFY", unitsText = "10", amountText = "15,123.50", accountId = "bank")
        compose.setContent { MoneyMattersTheme { TradeContent(form, emptyList(), null, false, {}, {}, {}) } }
        compose.onNodeWithText("Buy stock").assertIsDisplayed()
        compose.onNodeWithText("≈ ₹1,512.35 per unit").assertIsDisplayed()
        compose.onNodeWithText("Add a bank or cash account first.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_buy_form.png")
    }

    @Test fun `the sell form for a held stock asks for no symbol`() {
        val form = TradeForm(TradeSide.Sell, LocalDate.of(2026, 10, 20), holdingId = "h1")
        compose.setContent { MoneyMattersTheme { TradeContent(form, emptyList(), "That's more than you held on that date.", false, {}, {}, {}) } }
        compose.onNodeWithText("Sell stock").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Symbol").fetchSemanticsNodes().size)
        compose.onNodeWithText("That's more than you held on that date.").assertIsDisplayed()
    }

    @Test fun `the price form renders`() {
        compose.setContent { MoneyMattersTheme { PriceContent("Infosys (INFY)", PriceForm("h1", LocalDate.of(2026, 10, 20), "1512.35"), null, {}, {}, {}) } }
        compose.onNodeWithText("Update price").assertIsDisplayed()
        compose.onNodeWithText("Save price").assertIsDisplayed()
    }

    @Test fun `the dividend and corporate action forms render`() {
        compose.setContent {
            MoneyMattersTheme {
                DividendContent("Infosys (INFY)", DividendForm("h1", LocalDate.of(2026, 10, 20), "1,800", "200", "bank"), emptyList(), null, {}, {}, {})
            }
        }
        compose.onNodeWithText("Received in your account (₹)").assertIsDisplayed()
        compose.onNodeWithText("Save dividend").assertIsDisplayed()
    }

    @Test fun `the corporate action form words its ratio for a split and for a bonus`() {
        var form by androidx.compose.runtime.mutableStateOf(ActionForm("h1", com.moneymatters.app.core.invest.RestateKind.Split, LocalDate.of(2026, 10, 20), "5"))
        compose.setContent { MoneyMattersTheme { ActionContent("Infosys (INFY)", form, null, { form = it }, {}, {}) } }
        compose.onNodeWithText("New units for each unit held").assertIsDisplayed()
        compose.onNodeWithText("Bonus").performClick()
        compose.onNodeWithText("Bonus units for each unit held").assertIsDisplayed()
    }

    @Test fun `holding detail lists dividends and actions`() {
        val withActions = detail.copy(
            actions = listOf(ActionRow("1 Jun 2026", "Dividend", 2_000.rupees), ActionRow("1 Jan 2026", "Split ×5", null)),
            dividendTotal = 2_000.rupees,
        )
        compose.setContent { MoneyMattersTheme { HoldingDetailScreen(withActions, onBack = {}, onBuy = {}, onSell = {}, onUpdatePrice = {}) } }
        compose.onNodeWithText("Dividends & actions").assertIsDisplayed()
        compose.onNodeWithText("Split ×5").assertIsDisplayed()
        compose.onNodeWithText("₹2,000 received so far").assertIsDisplayed()
    }

    @Test fun `the portfolio groups stocks and funds and lists orders In Transit with their actions`() {
        val fund = row("h9", "PPFAS Flexi Cap", "", "123.456", 10_000, 11_000).copy(instrument = com.moneymatters.app.core.invest.Instrument.MutualFund, classLabel = "Equity")
        val withFund = state.copy(holdings = state.holdings + fund, pending = listOf(PendingRow("p1", "PPFAS Flexi Cap", "19 Oct 2026", 5_000.rupees)))
        var allotted: String? = null
        var cancelled: String? = null
        compose.setContent {
            MoneyMattersTheme { InvestScreen(withFund, onOpenHolding = {}, onAllot = { allotted = it }, onCancelOrder = { cancelled = it }) }
        }
        compose.onNodeWithText("Stocks").assertIsDisplayed()
        compose.onNodeWithText("Mutual funds").assertIsDisplayed()
        compose.onNodeWithText("In transit").assertIsDisplayed()
        compose.onNodeWithText("Allot").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals("p1", allotted)
        assertEquals("p1", cancelled)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_funds_portfolio.png")
    }

    @Test fun `the fund buy form asks for a name and a type, and says when it goes In Transit`() {
        val form = TradeForm(TradeSide.Buy, LocalDate.of(2026, 10, 20), instrument = com.moneymatters.app.core.invest.Instrument.MutualFund, name = "PPFAS Flexi Cap", amountText = "10,000", accountId = "bank")
        compose.setContent { MoneyMattersTheme { TradeContent(form, emptyList(), null, false, {}, {}, {}) } }
        compose.onNodeWithText("Buy fund").assertIsDisplayed()
        compose.onNodeWithText("Fund name").assertIsDisplayed()
        compose.onNodeWithText("ELSS").assertIsDisplayed()
        compose.onNodeWithText("The money moves to In Transit until the units are allotted.").assertIsDisplayed()
        compose.onNodeWithText("Send to In Transit").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_fund_buy_form.png")
    }

    @Test fun `the allot form renders`() {
        compose.setContent {
            MoneyMattersTheme { AllotContent(PendingRow("p1", "PPFAS Flexi Cap", "19 Oct 2026", 5_000.rupees), AllotForm("p1", LocalDate.of(2026, 10, 20), "61.5"), null, {}, {}, {}) }
        }
        compose.onNodeWithText("Units allotted").assertIsDisplayed()
        assertEquals(2, compose.onAllNodesWithText("Allot units").fetchSemanticsNodes().size) // the title and the button
    }

    @Test fun `a lot shows its lock note`() {
        val locked = detail.copy(lots = listOf(LotRow("10 Jan 2025", "10", 40_000.rupees, "Long-term", true, note = "Locked until 10 Jan 2028")))
        compose.setContent { MoneyMattersTheme { HoldingDetailScreen(locked, onBack = {}, onBuy = {}, onSell = {}, onUpdatePrice = {}) } }
        compose.onNodeWithText("10 Jan 2025 · Locked until 10 Jan 2028").assertIsDisplayed()
    }

    @Test fun `the first section starts open, the others closed, and opening one closes the rest`() {
        val fund = row("h9", "PPFAS Flexi Cap", "", "123.456", 10_000, 11_000).copy(instrument = com.moneymatters.app.core.invest.Instrument.MutualFund, classLabel = "Equity")
        val both = state.copy(holdings = state.holdings + fund, pending = listOf(PendingRow("p1", "PPFAS Flexi Cap", "19 Oct 2026", 5_000.rupees)))
        compose.setContent { MoneyMattersTheme { InvestScreen(both, onOpenHolding = {}) } }
        // In transit comes first, so it is the open one.
        compose.onNodeWithText("Allot").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Tata Consultancy (TCS)").fetchSemanticsNodes().size)
        compose.onNodeWithText("Stocks").performClick()
        compose.onNodeWithText("Tata Consultancy (TCS)").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Allot").fetchSemanticsNodes().size)
        // Tapping the open section closes it, leaving none open.
        compose.onNodeWithText("Stocks").performClick()
        assertEquals(0, compose.onAllNodesWithText("Tata Consultancy (TCS)").fetchSemanticsNodes().size)
    }

    private val depositRow = DepositRow("d1", "HDFC FD 1", "7.00% · quarterly", 1_00_000.rupees, 1_03_500.rupees, PriceTag("Matures in 21 days", Tone.Warning))
    private val depositDetail = DepositDetail(
        row = depositRow, rateLabel = "7.00%", compoundingLabel = "Quarterly", startLabel = "1 Jan 2026", maturityLabel = "1 Jan 2027",
        accruedInterest = 3_500.rupees, postedInterest = 2_000.rupees, unpostedInterest = 1_500.rupees,
        maturityValue = 1_07_186.rupees, breakProceeds = 1_02_900.rupees, breakPenalty = 600.rupees,
        autoRenew = true, isClosed = false, matured = false, closedLabel = null, payout = null,
    )

    @Test fun `the portfolio lists fixed deposits and opens one`() {
        val withDeposit = state.copy(deposits = listOf(depositRow))
        var opened: String? = null
        compose.setContent { MoneyMattersTheme { InvestScreen(withDeposit, onOpenHolding = {}, onOpenDeposit = { opened = it }) } }
        compose.onNodeWithText("Fixed deposits").performClick()
        compose.onNodeWithText("Matures in 21 days").assertIsDisplayed()
        compose.onNodeWithText("HDFC FD 1").performClick()
        assertEquals("d1", opened)
    }

    @Test fun `a portfolio with only a deposit still shows its summary`() {
        val onlyDeposit = InvestState(emptyList(), 1_00_000.rupees, 1_03_500.rupees, 3_500.rupees, 0.035, 0.07, 0, emptyMap(), deposits = listOf(depositRow))
        compose.setContent { MoneyMattersTheme { InvestScreen(onlyDeposit, onOpenHolding = {}) } }
        compose.onNodeWithText("Portfolio value").assertIsDisplayed()
    }

    @Test fun `the deposit form validates dates and switches funding for a running deposit`() {
        val form = DepositForm(name = "HDFC FD", start = LocalDate.of(2026, 1, 1), maturity = LocalDate.of(2026, 1, 1), principalText = "1,00,000", rateText = "7.25")
        compose.setContent { MoneyMattersTheme { DepositContent(form, emptyList(), null, false, {}, {}, {}) } }
        compose.onNodeWithText("New fixed deposit").assertIsDisplayed()
        compose.onNodeWithText("Must be after the start date").assertIsDisplayed()
        compose.onNodeWithText("Paid from").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_deposit_form.png")
    }

    @Test fun `an existing deposit's form explains that no money moves`() {
        val form = DepositForm(start = LocalDate.of(2025, 1, 1), maturity = LocalDate.of(2027, 1, 1), existing = true)
        compose.setContent { MoneyMattersTheme { DepositContent(form, emptyList(), null, false, {}, {}, {}) } }
        compose.onNodeWithText("Recorded against your opening balances, so no bank balance changes. Interest earned so far is counted from the start date.").assertIsDisplayed()
    }

    @Test fun `deposit detail shows value, terms, break value and its actions`() {
        var posted = false
        var closed = false
        compose.setContent { MoneyMattersTheme { DepositDetailScreen(depositDetail, onBack = {}, onPostInterest = { posted = true }, onClose = { closed = true }) } }
        compose.onNodeWithText("Value today").assertIsDisplayed()
        compose.onNodeWithText("Breaking early costs ₹600.00").assertIsDisplayed()
        compose.onNodeWithText("Post interest").performClick()
        compose.onNodeWithText("Break early").performClick()
        assertTrue(posted && closed)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_deposit_detail.png")
    }

    @Test fun `a matured deposit offers Mature and a closed one offers no actions`() {
        compose.setContent { MoneyMattersTheme { DepositDetailScreen(depositDetail.copy(matured = true, unpostedInterest = 0.rupees), onBack = {}, onPostInterest = {}, onClose = {}) } }
        compose.onNodeWithText("Mature").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Post interest").fetchSemanticsNodes().size)
    }

    @Test fun `a closed deposit shows what it paid out`() {
        val closed = depositDetail.copy(isClosed = true, closedLabel = "1 Jan 2027", payout = 1_07_186.rupees, row = depositRow.copy(value = 1_07_186.rupees, badge = PriceTag("Closed", Tone.Neutral)))
        compose.setContent { MoneyMattersTheme { DepositDetailScreen(closed, onBack = {}, onPostInterest = {}, onClose = {}) } }
        compose.onNodeWithText("Paid out").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Break early").fetchSemanticsNodes().size)
    }

    @Test fun `the close form words itself for maturing or breaking`() {
        val form = DepositCloseForm("d1", LocalDate.of(2026, 7, 1))
        compose.setContent { MoneyMattersTheme { DepositCloseContent(depositDetail, form, emptyList(), null, false, {}, {}, {}) } }
        assertEquals(2, compose.onAllNodesWithText("Break deposit").fetchSemanticsNodes().size) // the title and the button
        compose.onNodeWithText("Renew into a new deposit").assertIsDisplayed()
        compose.onNodeWithText("Paid into").assertIsDisplayed()
    }

    private val sipRow = SipRow("s1", "PPFAS Flexi Cap", 10_000.rupees, "on the 5th of every month", "5 Nov 2026", dueCount = 2, missedCount = 1, ended = false)
    private val sipDetail = SipDetail(
        row = sipRow, fromAccountName = "HDFC Bank",
        dues = listOf(DueRow(LocalDate.of(2026, 10, 5), "5 Oct 2026", com.moneymatters.app.core.invest.InstalmentState.Missed), DueRow(LocalDate.of(2026, 11, 5), "5 Nov 2026", com.moneymatters.app.core.invest.InstalmentState.Due)),
        paidCount = 4, missedImpact = 52_000.rupees, goalLabel = "20 Nov 2029",
    )

    @Test fun `the portfolio lists SIPs with their status and offers a new one`() {
        var opened: String? = null
        var added = false
        val withSip = state.copy(sips = listOf(sipRow, sipRow.copy(planId = "s2", fundName = "Index Fund", missedCount = 0, dueCount = 0)), hasFunds = true)
        compose.setContent { MoneyMattersTheme { InvestScreen(withSip, onOpenHolding = {}, onNewSip = { added = true }, onOpenSip = { opened = it }) } }
        compose.onNodeWithText("2 SIPs · 1 missed · 2 due").assertIsDisplayed() // says so while folded
        compose.onNodeWithText("SIPs").performClick()
        compose.onNodeWithText("1 missed").assertIsDisplayed()
        compose.onNodeWithText("On track").assertIsDisplayed()
        compose.onNodeWithText("PPFAS Flexi Cap").performClick()
        compose.onNodeWithText("+ New").performClick()
        assertEquals("s1", opened)
        assertTrue(added)
    }

    @Test fun `a portfolio with a fund but no SIP invites starting one`() {
        compose.setContent { MoneyMattersTheme { InvestScreen(state.copy(hasFunds = true), onOpenHolding = {}) } }
        compose.onNodeWithText("Monthly investments into a fund").assertIsDisplayed()
    }

    @Test fun `SIP detail shows what's waiting, the goal impact, and Paid, Skip and Stop work`() {
        var paid: LocalDate? = null
        var skipped: LocalDate? = null
        var stopped = false
        compose.setContent { MoneyMattersTheme { SipDetailScreen(sipDetail, onBack = {}, onPay = { paid = it.due }, onSkip = { skipped = it.due }, onStop = { stopped = true }) } }
        compose.onNodeWithText("Missed instalments cost your goal").assertIsDisplayed()
        compose.onNodeWithText("They would have grown to about ₹52,000 by 20 Nov 2029.").assertIsDisplayed()
        compose.onNodeWithText("Missed").assertIsDisplayed()
        compose.onAllNodesWithText("Paid")[0].performClick()
        compose.onAllNodesWithText("Skip")[0].performClick()
        compose.onNodeWithText("Stop this SIP").performClick()
        assertEquals(false, stopped) // one tap only asks for confirmation
        compose.onNodeWithText("Tap again to stop this SIP").performClick()
        assertEquals(LocalDate.of(2026, 10, 5), paid)
        assertEquals(LocalDate.of(2026, 10, 5), skipped)
        assertTrue(stopped)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_sip_detail.png")
    }

    @Test fun `an ended SIP offers no stop button, and a skipped instalment offers no skip`() {
        val ended = sipDetail.copy(
            row = sipRow.copy(ended = true),
            dues = listOf(DueRow(LocalDate.of(2026, 7, 5), "5 Jul 2026", com.moneymatters.app.core.invest.InstalmentState.Skipped)),
        )
        compose.setContent { MoneyMattersTheme { SipDetailScreen(ended, onBack = {}, onPay = {}, onSkip = {}, onStop = {}) } }
        assertEquals(0, compose.onAllNodesWithText("Stop this SIP").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Skip").fetchSemanticsNodes().size)
        compose.onNodeWithText("Skipped").assertIsDisplayed()
    }

    @Test fun `the SIP form lists funds to choose from, or says to buy one first`() {
        val form = SipForm(LocalDate.of(2026, 10, 20))
        compose.setContent { MoneyMattersTheme { SipFormContent(form, listOf(infy.copy(name = "PPFAS Flexi Cap")), emptyList(), null, {}, {}, {}) } }
        compose.onNodeWithText("PPFAS Flexi Cap").assertIsDisplayed()
        compose.onNodeWithText("Start SIP").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_sip_form.png")
    }

    @Test fun `the SIP form with no funds says to buy one first`() {
        compose.setContent { MoneyMattersTheme { SipFormContent(SipForm(LocalDate.of(2026, 10, 20)), emptyList(), emptyList(), null, {}, {}, {}) } }
        compose.onNodeWithText("Buy a mutual fund first, then set up its SIP.").assertIsDisplayed()
    }

    private val pricesState = PricesState(
        sources = listOf(
            SourceStatus(com.moneymatters.app.core.invest.PriceSourceId.Nse, "NSE", Tone.Negative, "✕ Failing since 19 Oct", "Last success 15 Oct · File not found (404)"),
            SourceStatus(com.moneymatters.app.core.invest.PriceSourceId.Amfi, "AMFI", Tone.Positive, "✓ Updated 22 Oct", "NAVs for 2026-10-22: matched 2 of 2 funds"),
        ),
        rows = listOf(
            PriceRow("h1", "Infosys (INFY)", "₹1,168.00", "22 Oct 2026 · manual", PriceTag("⚠ Mismatch", Tone.Warning), 5, "2026-10-22", com.moneymatters.app.core.invest.PriceStatus.Mismatch, true),
            PriceRow("h2", "Tata Consultancy (TCS)", "₹2,529.00", "22 Oct 2026 · nse", PriceTag("✕ Suspicious", Tone.Negative), 7, "2026-10-22", com.moneymatters.app.core.invest.PriceStatus.Suspicious, true),
            PriceRow("h3", "PPFAS Flexi Cap", "₹81.2345", "22 Oct 2026 · amfi", PriceTag("✓ Verified", Tone.Positive), 9, "2026-10-22", com.moneymatters.app.core.invest.PriceStatus.Verified, false),
        ),
        log = listOf(LogRow("22 Oct, 09:00", "AMFI", true, "NAVs for 2026-10-22: matched 2 of 2 funds"), LogRow("19 Oct, 09:00", "NSE", false, "File not found (404)")),
    )

    @Test fun `the prices screen shows source health, statuses and the log, and its actions work`() {
        var refreshed = false
        var confirmed: Long? = null
        var resolved: Triple<String, String, Boolean>? = null
        var manual: String? = null
        compose.setContent {
            MoneyMattersTheme {
                PricesScreen(
                    pricesState, com.moneymatters.app.core.invest.PriceSources.Default, isRefreshing = false,
                    onBack = {}, onRefresh = { refreshed = true }, onUpdateManual = { manual = it },
                    onConfirm = { confirmed = it }, onResolve = { h, d, keep -> resolved = Triple(h, d, keep) }, onSaveSources = {},
                )
            }
        }
        compose.onNodeWithText("2 to review").assertIsDisplayed()
        compose.onNodeWithText("✕ Failing since 19 Oct").assertIsDisplayed()
        compose.onNodeWithText("Last success 15 Oct · File not found (404)").assertIsDisplayed()
        compose.onNodeWithText("✓ Updated 22 Oct").assertIsDisplayed()
        compose.onNodeWithText("Download log").assertIsDisplayed()
        compose.onNodeWithText("Refresh").performClick()
        compose.onNodeWithText("Use download").performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.onNodeWithText("Tata Consultancy (TCS)").performClick()
        assertTrue(refreshed)
        assertEquals(Triple("h1", "2026-10-22", true), resolved)
        assertEquals(7L, confirmed)
        assertEquals("h2", manual)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_prices.png")
    }

    @Test fun `keeping your own price resolves the other way`() {
        var resolved: Triple<String, String, Boolean>? = null
        compose.setContent {
            MoneyMattersTheme {
                PricesScreen(pricesState, com.moneymatters.app.core.invest.PriceSources.Default, false, {}, {}, {}, {}, { h, d, keep -> resolved = Triple(h, d, keep) }, {})
            }
        }
        compose.onNodeWithText("Keep mine").performClick()
        assertEquals(Triple("h1", "2026-10-22", false), resolved)
    }

    @Test fun `the prices screen says when everything is verified, and shows refreshing while it works`() {
        val clean = pricesState.copy(rows = pricesState.rows.filter { !it.needsAttention })
        compose.setContent { MoneyMattersTheme { PricesScreen(clean, com.moneymatters.app.core.invest.PriceSources.Default, true, {}, {}, {}, {}, { _, _, _ -> }, {}) } }
        compose.onNodeWithText("All prices verified").assertIsDisplayed()
        compose.onNodeWithText("Refreshing…").assertIsDisplayed()
    }

    @Test fun `source addresses can be edited, saved, and reset to the defaults`() {
        var saved: com.moneymatters.app.core.invest.PriceSources? = null
        val custom = com.moneymatters.app.core.invest.PriceSources("https://x/{yyyyMMdd}.zip", "https://y/nav.txt")
        compose.setContent { MoneyMattersTheme { PricesScreen(pricesState, custom, false, {}, {}, {}, {}, { _, _, _ -> }, { saved = it }) } }
        compose.onNodeWithText("Change addresses").performClick()
        compose.onNodeWithText("Reset").performClick()
        compose.onNodeWithText("Save").performClick()
        assertEquals(com.moneymatters.app.core.invest.PriceSources.Default, saved)
    }

    @Test fun `the portfolio links to prices and counts what needs review`() {
        var opened = false
        val withPrices = state.copy(prices = pricesState)
        compose.setContent { MoneyMattersTheme { InvestScreen(withPrices, onOpenHolding = {}, onOpenPrices = { opened = true }) } }
        compose.onNodeWithText("2 to review").assertIsDisplayed()
        compose.onNodeWithText("Prices").performClick()
        assertTrue(opened)
    }

    @Test fun `allocation shows drift and concentration, and the gains register totals each year`() {
        val analytics = AnalyticsState(
            allocation = listOf(AllocationRow("Equity", 1_20_000.rupees, 0.7), AllocationRow("Debt & FDs", 51_000.rupees, 0.3)),
            targetEquityPercent = 60,
            driftMessage = "Equity is 10.0 points above your 60% target",
            concentration = listOf(ConcentrationRow("h1", "Infosys (INFY)", "62.0% of equity")),
        )
        var nudged = 0
        compose.setContent {
            MoneyMattersTheme {
                InvestScreen(state.copy(analytics = analytics), onOpenHolding = {}, onNudgeTarget = { nudged += it })
            }
        }
        compose.onNodeWithText("Allocation").performClick()
        compose.onNodeWithText("Equity target 60%").assertIsDisplayed()
        compose.onNodeWithText("Equity is 10.0 points above your 60% target").assertIsDisplayed()
        compose.onNodeWithText("62.0% of equity").assertIsDisplayed()
        compose.onNodeWithText("+5").performClick()
        assertEquals(5, nudged)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_allocation_light.png")
    }

    @Test fun `the capital gains screen lists sales under their financial year`() {
        val sale = SaleRow("t1", "1 Mar 2026", "Infosys (INFY)", "4", 600.rupees, 400.rupees, 200.rupees, "Long-term")
        compose.setContent { MoneyMattersTheme { GainsScreen(listOf(YearGains("FY 2025-26", 0.rupees, 200.rupees, 0.rupees, listOf(sale))), onBack = {}) } }
        compose.onNodeWithText("FY 2025-26").assertIsDisplayed()
        compose.onNodeWithText("1 Mar 2026 · 4 units · Long-term").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_gains_light.png")
    }

    @Test fun `holding detail draws the price chart with its range and your average cost`() {
        val chart = PriceChartData(listOf(1_200f, 1_260f, 1_180f, 1_320f, 1_512f), "1 Sep 2026", "20 Oct 2026", "₹1,180.00", "₹1,512.00", 1_234f, "₹1,234.00")
        compose.setContent { MoneyMattersTheme { HoldingDetailScreen(detail.copy(chart = chart), onBack = {}, onBuy = {}, onSell = {}, onUpdatePrice = {}) } }
        compose.onNodeWithText("5 prices, 1 Sep 2026 to 20 Oct 2026").assertIsDisplayed()
        compose.onNodeWithText("Low ₹1,180.00").assertIsDisplayed()
        compose.onNodeWithText("High ₹1,512.00").assertIsDisplayed()
        compose.onNodeWithText("- - Your average cost ₹1,234.00").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_holding_chart.png")
    }

    @Test fun `the portfolio shows the maturity ladder`() {
        val ladder = listOf(MaturityRung("Matured", 1, 50_000.rupees, 0.5f), MaturityRung("Mar 2027", 2, 1_00_000.rupees, 1f))
        compose.setContent { MoneyMattersTheme { InvestScreen(state.copy(deposits = listOf(depositRow), ladder = ladder), onOpenHolding = {}) } }
        compose.onNodeWithText("Maturity ladder").performClick()
        compose.onNodeWithText("3 deposits maturing, ₹1,50,000 in all").assertIsDisplayed()
        compose.onNodeWithText("Mar 2027").assertIsDisplayed()
        compose.onNodeWithText("2 deposits").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_ladder.png")
    }

    @Test fun `the SIP calendar opens on this month and pages through the months the SIP has`() {
        val marks = mapOf(
            LocalDate.of(2026, 9, 5) to com.moneymatters.app.ui.components.CalendarMark.Done,
            LocalDate.of(2026, 10, 5) to com.moneymatters.app.ui.components.CalendarMark.Missed,
            LocalDate.of(2026, 11, 5) to com.moneymatters.app.ui.components.CalendarMark.Upcoming,
        )
        val cal = SipCalendar(java.time.YearMonth.of(2026, 9), java.time.YearMonth.of(2026, 11), LocalDate.of(2026, 10, 20), marks)
        compose.setContent { MoneyMattersTheme { SipDetailScreen(sipDetail.copy(calendar = cal), onBack = {}, onPay = {}, onSkip = {}, onStop = {}) } }
        compose.onNodeWithText("October 2026").assertIsDisplayed()
        compose.onNodeWithContentDescription("5, missed").assertIsDisplayed()
        compose.onNodeWithContentDescription("20, today").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_sip_calendar.png")
        compose.onNodeWithContentDescription("Next month").performClick()
        compose.onNodeWithText("November 2026").assertIsDisplayed()
        compose.onNodeWithContentDescription("5, upcoming").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next month").assertDoesNotExist() // November is the last month
        compose.onNodeWithContentDescription("Previous month").performClick()
        compose.onNodeWithContentDescription("Previous month").performClick()
        compose.onNodeWithText("September 2026").assertIsDisplayed()
        compose.onNodeWithContentDescription("5, done").assertIsDisplayed()
    }

    @Test fun `the holding page offers to edit or delete each trade and the whole holding, asking first`() {
        var editedTrade: String? = null
        var deletedTrade: String? = null
        var deletedHolding = false
        var edited = false
        val withTrades = detail.copy(transactions = listOf(HoldingTxn("t2", "1 Jun 2026", true, "2.5", 10_000.rupees, canDelete = true, canEdit = true)))
        compose.setContent {
            MoneyMattersTheme {
                HoldingDetailScreen(
                    withTrades, onBack = {}, onBuy = {}, onSell = {}, onUpdatePrice = {},
                    onEdit = { edited = true }, onDelete = { deletedHolding = true }, onEditTrade = { editedTrade = it }, onDeleteTrade = { deletedTrade = it },
                )
            }
        }
        compose.onNodeWithText("Edit details").performClick()
        assertTrue(edited)
        compose.onNodeWithText("Edit").performClick()
        assertEquals("t2", editedTrade)
        // Deleting a trade asks first; cancelling does nothing.
        compose.onAllNodesWithText("Delete")[0].performClick()
        compose.onNodeWithText("Delete this trade?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(null, deletedTrade)
        compose.onAllNodesWithText("Delete")[0].performClick()
        compose.onAllNodesWithText("Delete").onLast().performClick()
        assertEquals("t2", deletedTrade)
        compose.onNodeWithText("Delete stock").performClick()
        compose.onNodeWithText("Delete Infosys (INFY)?").assertIsDisplayed()
        compose.onAllNodesWithText("Delete").onLast().performClick()
        assertTrue(deletedHolding)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_holding_manage.png")
    }

    @Test fun `a trade that can't be edited or deleted shows no buttons, and a refusal is shown on the page`() {
        compose.setContent { MoneyMattersTheme { HoldingDetailScreen(detail, onBack = {}, onBuy = {}, onSell = {}, onUpdatePrice = {}, error = "\"Sell INFY\" on 2026-01-01 is reconciled, so it can't be deleted; reverse it instead") } }
        compose.onNodeWithText("\"Sell INFY\" on 2026-01-01 is reconciled, so it can't be deleted; reverse it instead").assertIsDisplayed()
        compose.onNodeWithText("Edit").assertDoesNotExist()
    }

    @Test fun `a bond shows its coupon and maturity, says coupon instead of dividend, and has no split`() {
        val bond = detail.copy(row = infy.copy(name = "REC 7.5% 2030", instrument = com.moneymatters.app.core.invest.Instrument.Bond), bond = BondFacts("7.50%", "15 Mar 2030"))
        compose.setContent { MoneyMattersTheme { HoldingDetailScreen(bond, onBack = {}, onBuy = {}, onSell = {}, onUpdatePrice = {}) } }
        compose.onNodeWithText("7.50%").assertIsDisplayed()
        compose.onNodeWithText("15 Mar 2030").assertIsDisplayed()
        compose.onAllNodesWithText("Coupon")[0].assertExists()
        compose.onNodeWithText("Dividend").assertDoesNotExist()
        compose.onNodeWithText("Split / bonus").assertDoesNotExist()
        compose.onNodeWithText("Delete bond").assertIsDisplayed()
    }

    @Test fun `the bond form asks for a name, coupon and maturity`() {
        val form = TradeForm.empty(TradeSide.Buy, LocalDate.of(2026, 10, 20), instrument = com.moneymatters.app.core.invest.Instrument.Bond)
        compose.setContent { MoneyMattersTheme { TradeContent(form, emptyList(), null, false, {}, {}, {}) } }
        compose.onNodeWithText("Bond name").assertIsDisplayed()
        compose.onNodeWithText("Coupon (% a year, optional)").assertIsDisplayed()
        compose.onNodeWithText("Maturity date (optional)").assertIsDisplayed()
        compose.onNodeWithText("Buy bond").assertIsDisplayed()
    }

    @Test fun `editing a trade says so and keeps the identity fields out of the way`() {
        val form = TradeForm(TradeSide.Buy, LocalDate.of(2026, 10, 20), holdingId = "h1", unitsText = "10", amountText = "1000", accountId = "a", editingTransactionId = "t1")
        compose.setContent { MoneyMattersTheme { TradeContent(form, emptyList(), null, false, {}, {}, {}) } }
        compose.onNodeWithText("Edit trade").assertIsDisplayed()
        compose.onNodeWithText("Save changes").assertIsDisplayed()
        compose.onNodeWithText("Symbol").assertDoesNotExist()
    }

    @Test fun `the holding edit page shows the fields that fit what it is`() {
        compose.setContent { MoneyMattersTheme { HoldingEditContent(HoldingEditForm("h1", com.moneymatters.app.core.invest.Instrument.Stock, "Infosys", "INFY"), null, false, {}, {}, {}) } }
        compose.onNodeWithText("Symbol").assertIsDisplayed()
        compose.onNodeWithText("Share").assertIsDisplayed()
        compose.onNodeWithText("Price on 31 Jan 2018 (optional)").assertDoesNotExist()
        compose.onNodeWithText("Exit load window in days (optional)").assertDoesNotExist()
    }

    @Test fun `the holding edit page for a fund offers its type and exit load, and for a bond its coupon`() {
        compose.setContent { MoneyMattersTheme { HoldingEditContent(HoldingEditForm("h1", com.moneymatters.app.core.invest.Instrument.MutualFund, "Flexi Cap"), null, false, {}, {}, {}) } }
        compose.onNodeWithText("Type").assertIsDisplayed()
        compose.onNodeWithText("Exit load window in days (optional)").assertIsDisplayed()
    }

    @Test fun `a deposit page offers edit and delete, and a closed one only delete`() {
        var deleted = false
        compose.setContent { MoneyMattersTheme { DepositDetailScreen(depositDetail, onBack = {}, onPostInterest = {}, onClose = {}, onDelete = { deleted = true }) } }
        compose.onNodeWithText("Edit deposit").assertIsDisplayed()
        compose.onNodeWithText("Delete deposit").performClick()
        compose.onNodeWithText("Delete HDFC FD 1?").assertIsDisplayed()
        compose.onAllNodesWithText("Delete").onLast().performClick()
        assertTrue(deleted)
    }

    @Test fun `a closed deposit can't be edited`() {
        compose.setContent { MoneyMattersTheme { DepositDetailScreen(depositDetail.copy(isClosed = true, closedLabel = "1 Jan 2027", payout = 1_07_000.rupees), onBack = {}, onPostInterest = {}, onClose = {}) } }
        compose.onNodeWithText("Edit deposit").assertDoesNotExist()
        compose.onNodeWithText("Delete deposit").assertIsDisplayed()
    }

    @Test fun `a SIP page offers edit and delete`() {
        var deleted = false
        var edited = false
        compose.setContent { MoneyMattersTheme { SipDetailScreen(sipDetail, onBack = {}, onPay = {}, onSkip = {}, onStop = {}, onEdit = { edited = true }, onDelete = { deleted = true }) } }
        compose.onNodeWithText("Edit SIP").performClick()
        assertTrue(edited)
        compose.onNodeWithText("Delete SIP").performClick()
        compose.onNodeWithText("Delete this SIP?").assertIsDisplayed()
        compose.onAllNodesWithText("Delete").onLast().performClick()
        assertTrue(deleted)
    }

    @Test fun `a date field shows the date and opens a calendar to change it`() {
        var picked: LocalDate? = null
        compose.setContent { MoneyMattersTheme { com.moneymatters.app.ui.components.DateField("Date", LocalDate.of(2026, 10, 20), { picked = it }) } }
        compose.onNodeWithText("20 Oct 2026").assertIsDisplayed()
        compose.onNodeWithText("20 Oct 2026").performClick()
        compose.onNodeWithText("OK").assertExists()
        compose.onNodeWithText("Cancel").assertExists()
        compose.onNodeWithText("OK").performClick()
        // Confirming without moving keeps the same day, whatever the time zone.
        assertEquals(LocalDate.of(2026, 10, 20), picked)
    }

    // ---- Overall or the latest day, freshness, tax ----

    private val verified = PriceTag("✓ Verified", Tone.Positive)
    private val moved = state.copy(
        holdings = listOf(infy.copy(move = 1_200.rupees, movePercent = 0.0101, priceTag = verified), tcs.copy(move = (-450).rupees, movePercent = -0.0083, priceTag = verified), wipro),
        move = MoveRow("24 Dec", 750.rupees, 0.0043), pricesAsOf = "24 Dec",
        harvest = HarvestRow("FY 2026-27", 85_000.rupees, 20_000.rupees),
    )

    @Test fun `one switch turns every gain on the page to the latest day`() {
        compose.setContent { MoneyMattersTheme { InvestScreen(moved, onOpenHolding = {}, onRefresh = {}) } }
        compose.onNodeWithText("Prices of 24 Dec").assertIsDisplayed()
        compose.onNodeWithText("▲ ₹14,000 (+8.75%)").assertIsDisplayed()
        compose.onNodeWithText("▲ ₹20,000 (+20.00%)").assertIsDisplayed()
        compose.onNodeWithText("✓ Verified").assertDoesNotExist()
        compose.onNodeWithText("₹20,000 more can be booked tax-free").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_overall.png")
        compose.onNodeWithText("24 Dec").performClick()
        compose.onNodeWithText("▲ ₹750 (+0.43%)").assertIsDisplayed()
        compose.onNodeWithText("▲ ₹1,200 (+1.01%)").assertIsDisplayed()
        compose.onNodeWithText("▼ ₹450 (-0.83%)").assertIsDisplayed()
        compose.onNodeWithText("▲ ₹20,000 (+20.00%)").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_latest_day.png")
    }

    @Test fun `the latest day in dark`() {
        compose.setContent { MoneyMattersTheme(darkTheme = true) { InvestScreen(moved, onOpenHolding = {}, onRefresh = {}) } }
        compose.onNodeWithText("24 Dec").performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_latest_day_dark.png")
    }

    @Test fun `refreshing says so, can't be asked twice, and settles when done`() {
        var refreshing by androidx.compose.runtime.mutableStateOf(false)
        var asked = 0
        compose.setContent { MoneyMattersTheme { InvestScreen(moved, onOpenHolding = {}, isRefreshing = refreshing, onRefresh = { asked++; refreshing = true }) } }
        compose.onNodeWithContentDescription("Update prices").performClick()
        compose.onNodeWithText("Updating prices…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Updating prices").performClick()
        assertEquals(1, asked)
        refreshing = false
        compose.waitForIdle()
        compose.onNodeWithText("Prices of 24 Dec").assertIsDisplayed()
    }

    @Test fun `a failed update shows beside the value and opens Prices`() {
        var opened = false
        compose.setContent { MoneyMattersTheme { InvestScreen(moved.copy(prices = pricesState), onOpenHolding = {}, onOpenPrices = { opened = true }) } }
        compose.onNodeWithText("⚠ Last update failed").performClick()
        assertTrue(opened)
    }

    @Test fun `a year of gains shows the set-off, what carries on, and what the estimate leaves out`() {
        val sale = SaleRow("t1", "1 Jun 2026", "Infosys (INFY)", "4", 3_00_000.rupees, 1_00_000.rupees, 2_00_000.rupees, "Long-term")
        val tax = TaxRow(0.rupees, 1_60_000.rupees, 0.rupees, 12_000.rupees, 1_25_000.rupees, 1_25_000.rupees, 4_550.rupees, 0.rupees, 30_000.rupees, basis = "Income-tax Act 2025, sections 196 to 198")
        val year = YearGains("FY 2026-27", 0.rupees, 1_60_000.rupees, 12_000.rupees, listOf(sale), tax, relief = 40_000.rupees)
        compose.setContent { MoneyMattersTheme { GainsScreen(listOf(year), onBack = {}, harvest = null) } }
        compose.onNodeWithText("₹2,12,000").assertIsDisplayed()
        compose.onNodeWithText("₹1,25,000 of ₹1,25,000").assertIsDisplayed()
        compose.onNodeWithText("Long-term loss carried on").assertIsDisplayed()
        compose.onNodeWithText("Equity, short-term").assertDoesNotExist()
        compose.onNodeWithText("Each sale at the rate on its day, with cess. Leaves out slab-rate gains, any surcharge or rebate. Income-tax Act 2025, sections 196 to 198.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_gains_tax.png")
    }

    @Test fun `the allot form offers the units the NAV works out to, and fills them in`() {
        var form by androidx.compose.runtime.mutableStateOf(AllotForm("p1", LocalDate.of(2026, 12, 27)))
        val expected = com.moneymatters.app.core.invest.ExpectedAllotment(LocalDate.of(2026, 12, 22), com.moneymatters.app.core.money.UnitPrice(812_345), Units(61_547_000))
        compose.setContent { MoneyMattersTheme { AllotContent(PendingRow("p1", "PPFAS Flexi Cap", "21 Dec 2026", 5_000.rupees), form, null, { form = it }, {}, {}, expected = expected) } }
        compose.onNodeWithText("61.547 units expected").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_allot_expected.png")
        compose.onNodeWithText("Use").performClick()
        assertEquals(Units(61_547_000), form.units)
        assertEquals(812_345L, form.nav!!.tenThousandths)
        assertEquals(LocalDate.of(2026, 12, 22), form.date)
    }

    @Test fun `editing an old share asks what kind it is and for its 2018 price`() {
        var form by androidx.compose.runtime.mutableStateOf(HoldingEditForm("h1", com.moneymatters.app.core.invest.Instrument.Stock, "Nippon Gold", symbol = "GOLDBEES", heldIn2018 = true))
        compose.setContent { MoneyMattersTheme { HoldingEditContent(form, null, false, { form = it }, {}, {}) } }
        compose.onNodeWithText("Price on 31 Jan 2018 (optional)").assertIsDisplayed()
        compose.onNodeWithText("Gold & silver ETF").performClick()
        assertEquals(com.moneymatters.app.core.invest.FundClass.Gold, form.etfClass)
        compose.onNodeWithText("Gold and silver funds.").assertIsDisplayed()
        compose.onNodeWithText("Price on 31 Jan 2018 (optional)").assertDoesNotExist() // only equity had those gains let off
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/invest_edit_etf.png")
    }
}
