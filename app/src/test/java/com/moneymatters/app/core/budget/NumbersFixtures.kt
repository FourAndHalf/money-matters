package com.moneymatters.app.core.budget

import com.moneymatters.app.core.close.Period
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.rupees
import com.moneymatters.app.feature.budgets.NumbersState
import com.moneymatters.app.feature.budgets.setAsideProgress
import java.time.LocalDate

/** A month whose pay is all in, in whole rupees. */
fun monthNumbers(takeHome: Int, fixed: Int, savings: Int, investments: Int, guiltFree: Int, month: LocalDate = LocalDate.of(2026, 10, 1), plan: NumbersPlan = NumbersPlan.Start) = MonthNumbers(
    Period(month, month.plusMonths(1).minusDays(1)), plan, takeHome.rupees, takeHome.rupees, fixed.rupees, savings.rupees, investments.rupees, guiltFree.rupees,
    emptyMap(), emptySet(), emptyMap(), Paise.Zero, Paise.Zero, Paise.Zero, Paise.Zero,
)

fun numbersState(vararg months: MonthNumbers): NumbersState {
    val numbers = FourNumbers(months.toList())
    return NumbersState(numbers, setAsideProgress(numbers, FourNumber.Savings), setAsideProgress(numbers, FourNumber.Investments), emptyMap(), emptySet(), emptyList(), null)
}
