package com.moneymatters.app.ui.components

import androidx.compose.ui.text.AnnotatedString
import com.moneymatters.app.core.money.Paise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountFieldTest {

    private fun shown(text: String) = IndianGrouping.filter(AnnotatedString(text)).text.text

    @Test fun `commas follow the Indian grouping, in every number of a sum and never in paise`() {
        assertEquals("250", shown("250"))
        assertEquals("1,250", shown("1250"))
        assertEquals("1,25,000", shown("125000"))
        assertEquals("1,00,00,000", shown("10000000"))
        assertEquals("1,250.5012+45,000", shown("1250.5012+45000"))
        assertEquals("", shown(""))
    }

    @Test fun `the cursor lands on the digit it is next to, whichever way it is mapped`() {
        listOf("125000", "1250.50+45000", "7").forEach { raw ->
            val mapping = IndianGrouping.filter(AnnotatedString(raw))
            for (offset in 0..raw.length) assertEquals("$raw at $offset", offset, mapping.offsetMapping.transformedToOriginal(mapping.offsetMapping.originalToTransformed(offset)))
            for (offset in 0..mapping.text.length) assert(mapping.offsetMapping.transformedToOriginal(offset) in 0..raw.length)
        }
    }

    @Test fun `a sum counts up to where it has got, and nonsense counts as nothing`() {
        assertEquals(Paise(12_000), amountWhileTyping("120+"))
        assertEquals(Paise(16_500), amountWhileTyping("120+45"))
        assertEquals(Paise.Zero, amountWhileTyping(""))
        assertEquals(Paise.Zero, amountWhileTyping("5−10")) // never the 4 it passed through at "5−1"
        assertEquals(Paise.Zero, amountWhileTyping("5÷0"))
        assertEquals(Paise.Zero, amountWhileTyping("1.2.3"))
    }

    @Test fun `an amount too large to be real is refused instead of crashing`() {
        assertNull(evaluateAmountExpression("9".repeat(30)))
        assertNull(evaluateAmountExpression("9999999999×9999999999"))
        assertEquals(Paise(10_000_000_000_000), evaluateAmountExpression("100000000000"))
    }

    @Test fun `an operator replaces the one already waiting, and can't come first`() {
        assertEquals("120×", withOperator("120+", "×"))
        assertEquals("120+", withOperator("120", "+"))
        assertEquals("", withOperator("", "+"))
    }

    @Test fun `an amount reads back the way it would be typed`() {
        assertEquals(listOf("", "250", "250.50", "0.05"), listOf(Paise.Zero, Paise(25_000), Paise(25_050), Paise(5)).map { it.asTyped() })
    }
}
