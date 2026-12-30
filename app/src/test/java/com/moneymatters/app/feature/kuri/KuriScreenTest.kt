package com.moneymatters.app.feature.kuri

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.kuri.KuriEntity
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.feature.dashboard.NeedsYouTarget
import com.moneymatters.app.feature.dashboard.needsYouItems
import com.moneymatters.app.feature.transactions.TransactionsState
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h1500dp-xxhdpi")
class KuriScreenTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 10, 20)
    private val row = KuriRow(
        KuriEntity("k", 300.rupees.value, 40, "2026-08-04", true, 11_700.rupees.value, 0, "bank", 900.rupees.value, 200.rupees.value, 8), "Town kuri", "HDFC Bank",
        listOf(
            KuriNumber("c", "64", NumberStatus.Waiting, Paise.Zero, null), KuriNumber("d", "103", NumberStatus.Waiting, Paise.Zero, null), KuriNumber("e", "112", NumberStatus.Waiting, Paise.Zero, null, "21"),
            KuriNumber("a", "8", NumberStatus.PaidOut, Paise.Zero, LocalDate.of(2026, 9, 1)), KuriNumber("b", "21", NumberStatus.PassedOn, 900.rupees, LocalDate.of(2026, 9, 15), "112"),
        ),
        (11..40).toList(), (-1_200).rupees, today,
    )

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) = compose.setContent {
        MoneyMattersTheme(darkTheme = dark) { Box(Modifier.background(MoneyTheme.colors.canvas)) { content() } }
    }

    @Composable
    private fun Detail(picked: String?, onPay: (Int) -> Unit = {}, onPassOn: () -> Unit = {}) =
        KuriDetailContent(row, picked, today, "700", "37", null, {}, {}, {}, onPay, {}, {}, onPassOn, {}, {})

    @Test fun `weeks due can be paid together`() {
        var paid = 0
        show { Detail(null, onPay = { paid = it }) }
        compose.onNodeWithText("2 weeks to pay").assertIsDisplayed() // weeks 11 and 12, on 13 and 20 October
        compose.onNodeWithText("Pay all 2 weeks").performClick()
        assertEquals(2, paid)
        compose.onNodeWithText("Still to pay for payouts taken").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/kuri_detail_light.png")
    }

    @Test fun `a drawn number is taken or passed on for its fee`() {
        var passed = false
        show { Detail("c", onPassOn = { passed = true }) }
        compose.onNodeWithText("I took the ₹11,700").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/kuri_drawn_light.png")
        compose.onNodeWithText("Swap 64 for 37").performClick()
        assertEquals(true, passed)
    }

    @Test fun `a number passed on says what came in its place`() {
        show(dark = true) { Detail("b") }
        compose.onNodeWithText("Number 21 was drawn and passed on, 15 Sep 2026, for ₹900. You hold number 112 in its place.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/kuri_passed_dark.png")
    }

    @Test fun `the list says what is due, and Home does too`() {
        show(dark = true) { KuriListContent(KuriState(listOf(row)), {}, {}, {}) }
        compose.onNodeWithText("Week 12 of 40 · 3 of 4 to be drawn").assertIsDisplayed()
        compose.onNodeWithText("2 weeks due").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/kuri_list_dark.png")
        val item = needsYouItems(today, TransactionsState(emptyList(), emptyList()), kuri = KuriState(listOf(row))).single()
        assertEquals(NeedsYouTarget.Kuri("k"), item.target)
        assertEquals("₹2,400", item.detail)
    }

    @Test fun `the form asks for the terms and what happened so far`() {
        val form = KuriForm(name = "Town kuri", weeklyText = "300", weeksText = "40", numbersText = "8, 21, 64", startDate = LocalDate.of(2026, 8, 4), paidOut = setOf("8"), payFromId = "bank")
        show { KuriFormContent(form, listOf(AccountEntity("bank", "HDFC Bank", AccountType.Asset, kind = AccountKind.Bank)), today, null, {}, {}, {}, {}) }
        compose.onNodeWithText("₹11,700, unless you type another").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/kuri_form_light.png")
    }
}
