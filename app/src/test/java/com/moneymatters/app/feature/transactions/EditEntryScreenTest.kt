package com.moneymatters.app.feature.transactions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.TransactionTags
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import org.junit.Assert.assertTrue
import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextClearance
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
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
@Config(sdk = [35], qualifiers = "w392dp-h900dp-xxhdpi")
class EditEntryScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun form(editable: Boolean) = EditEntryForm(
        "t1", "2026-10-23", "Opening balance: State Bank of India", "", if (editable) "22658" else "",
        listOf("Dr State Bank of India", "Cr Equity:Opening"), editable,
        listOf(PostingLine("a", debit = 22_658.rupees), PostingLine("b", credit = 22_658.rupees)), TransactionTags(),
    )

    @Test fun `a plain entry offers its amount and saves`() {
        var saved = false
        compose.setContent {
            var f by remember { mutableStateOf(form(true)) }
            MoneyMattersTheme { EditEntryScreen(f, null, false, { f = it }, { saved = true }, {}, today = LocalDate.of(2026, 10, 23)) }
        }
        compose.onNodeWithText("22658").assertIsDisplayed()
        compose.onNodeWithText("Dr State Bank of India").assertIsDisplayed()
        compose.onNodeWithText("Save changes").performClick()
        assertTrue(saved)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/edit_entry.png")
    }

    @Test fun `a complex entry explains why its amounts are fixed`() {
        compose.setContent { MoneyMattersTheme { EditEntryScreen(form(false), "That date is in a closed month", false, {}, {}, {}) } }
        compose.onNodeWithText("The amounts and accounts of this entry can't be changed here. To change them, reverse it once it is reconciled, then enter it again.").assertIsDisplayed()
        compose.onNodeWithText("That date is in a closed month").assertIsDisplayed()
    }

    private val hdfc = AccountEntity("bank", "HDFC Bank", AccountType.Asset, kind = AccountKind.Bank)
    private val card = AccountEntity("card", "HDFC Regalia", AccountType.Liability, kind = AccountKind.CreditCard)
    private val categories = listOf("Dining", "Groceries", "Transport", "Bills").map { AccountEntity(it, "Expenses:$it", AccountType.Expense) }

    private fun expense(draft: Boolean) = EditEntryForm(
        "t2", "2026-10-22", "Swiggy", "", "486", emptyList(), true,
        listOf(PostingLine("Dining", debit = 486.rupees), PostingLine("bank", credit = 486.rupees)), TransactionTags(),
        to = EditSide(categories[0], categories), from = EditSide(hdfc, listOf(hdfc, card)), isDraft = draft,
    )

    private fun show(start: EditEntryForm, dark: Boolean = false, onSave: (EditEntryForm, Boolean) -> Unit = { _, _ -> }) = compose.setContent {
        var f by remember { mutableStateOf(start) }
        MoneyMattersTheme(darkTheme = dark) {
            Surface(color = MoneyTheme.colors.canvas) { EditEntryScreen(f, null, false, { f = it }, { onSave(f, it) }, {}, today = LocalDate.of(2026, 10, 23)) }
        }
    }

    @Test fun `changing the category, account and day is one tap each`() {
        var result: EditEntryForm? = null
        show(expense(draft = false)) { form, _ -> result = form }
        compose.onNodeWithText("Yesterday").assertIsDisplayed()
        compose.onNodeWithText("Dining").assertIsSelected()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/edit_entry_expense.png")
        compose.onNodeWithText("Groceries").performClick()
        compose.onNodeWithText("HDFC Regalia").performClick()
        compose.onNodeWithText("Today").performClick()
        compose.onNodeWithText("Save changes").performClick()
        assertEquals(listOf("Groceries", "card"), result!!.postings().map { it.accountId })
        assertEquals("2026-10-23", result!!.dateText)
    }

    @Test fun `a draft can be saved as it is, or posted`() {
        val posts = mutableListOf<Boolean>()
        show(expense(draft = true), dark = true) { _, post -> posts += post }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/edit_draft_dark.png")
        compose.onNodeWithText("Save draft").performClick()
        compose.onNodeWithText("Post").performClick()
        assertEquals(listOf(false, true), posts)
    }

    @Test fun `saving without an amount says so, goes there and saves nothing`() {
        var saves = 0
        show(expense(draft = false)) { _, _ -> saves++ }
        compose.onNodeWithContentDescription("Amount").performTextClearance()
        compose.onNodeWithTag("payee").performClick()
        compose.onNodeWithText("Save changes").performClick()
        compose.onNodeWithText("Enter an amount").assertIsDisplayed()
        compose.onNodeWithContentDescription("Amount").assertIsFocused()
        assertEquals(0, saves)
    }
}
