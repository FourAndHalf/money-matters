package com.moneymatters.app.core.budget

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class BudgetPeriodTest {
    @Test fun `weekly runs Monday to Sunday`() {
        val wed = LocalDate.of(2026, 10, 28)
        assertEquals(DateRange(LocalDate.of(2026, 10, 26), LocalDate.of(2026, 11, 1)), BudgetPeriod.Weekly.rangeContaining(wed, 1))
        val monday = LocalDate.of(2026, 10, 26)
        assertEquals(monday, BudgetPeriod.Weekly.rangeContaining(monday, 1).start)
    }

    @Test fun `monthly follows the month start day`() {
        assertEquals(DateRange(LocalDate.of(2026, 10, 25), LocalDate.of(2026, 11, 24)), BudgetPeriod.Monthly.rangeContaining(LocalDate.of(2026, 11, 3), 25))
        assertEquals(DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)), BudgetPeriod.Monthly.rangeContaining(LocalDate.of(2026, 10, 15), 1))
    }

    @Test fun `annual is the April to March tax year`() {
        assertEquals(DateRange(LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31)), BudgetPeriod.Annual.rangeContaining(LocalDate.of(2026, 4, 1), 1))
        assertEquals(DateRange(LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31)), BudgetPeriod.Annual.rangeContaining(LocalDate.of(2027, 3, 31), 1))
        assertEquals(DateRange(LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31)), BudgetPeriod.Annual.rangeContaining(LocalDate.of(2026, 3, 31), 1))
    }
}
