package com.moneymatters.app.feature.quickadd

import com.moneymatters.app.core.money.Paise
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickAddGuidanceTest {

    private val empty = QuickAddForm.empty(LocalDate.of(2026, 10, 20))
    private val ready = empty.copy(amount = Paise(25_000), payee = " Swiggy ", toAccountId = "food", fromAccountId = "bank")

    @Test fun `it asks for one thing at a time, top to bottom`() {
        assertEquals("Enter an amount", missingFrom(empty))
        assertEquals("Add a payee", missingFrom(ready.copy(payee = " ")))
        assertEquals("Choose: category", missingFrom(ready.copy(toAccountId = null)))
        assertEquals("Choose: paid from", missingFrom(ready.copy(fromAccountId = null)))
        assertNull(missingFrom(ready))
    }

    @Test fun `a split asks for balance, not for the two accounts it doesn't use`() {
        val split = empty.copy(payee = "Rent", splits = listOf(SplitLine("a", debitText = "100"), SplitLine("b", creditText = "90")))
        assertEquals("Debits and credits must match", missingFrom(split))
        assertNull(missingFrom(split.copy(splits = listOf(SplitLine("a", debitText = "100"), SplitLine("b", creditText = "100")))))
    }

    @Test fun `ready means the same as what save checks`() {
        listOf(empty, ready, ready.copy(payee = ""), ready.copy(amount = Paise.Zero)).forEach { form ->
            assertEquals(form.payee.isNotBlank() && isBalanced(postingsFor(form)), missingFrom(form) == null)
        }
    }

    @Test fun `the confirmation names the amount and payee`() {
        assertEquals("Posted ₹250 · Swiggy", savedMessage(ready, asDraft = false))
        assertEquals("Draft saved ₹250.50 · Swiggy", savedMessage(ready.copy(amount = Paise(25_050)), asDraft = true))
    }
}
