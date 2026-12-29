package com.moneymatters.app.core.budget

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.moneymatters.app.core.close.periodContaining
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** How often a budget resets (plan.html → P12). Annual follows the April–March tax year. */
enum class BudgetPeriod { Weekly, Monthly, Annual }

/**
 * A category budget, as set before the four numbers replaced them. Kept so nothing entered is lost; no page reads it. It applied to every period of its kind, so there is
 * nothing to copy forward at the start of a new one. Spending in the category's sub-categories counts.
 */
@Entity(tableName = "budgets", indices = [Index("accountId", unique = true)])
data class BudgetEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val amountPaise: Long,
    val period: BudgetPeriod,
)

/** An inclusive run of days. */
data class DateRange(val start: LocalDate, val end: LocalDate) {
    val days: Int get() = (ChronoUnit.DAYS.between(start, end) + 1).toInt()
    operator fun contains(date: LocalDate) = !date.isBefore(start) && !date.isAfter(end)
}

/** The budget period that holds [date]. Monthly follows the investor's month start day (payday); weekly runs Monday to Sunday. */
fun BudgetPeriod.rangeContaining(date: LocalDate, monthStartDay: Int): DateRange = when (this) {
    BudgetPeriod.Weekly -> {
        val start = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        DateRange(start, start.plusDays(6))
    }
    BudgetPeriod.Monthly -> periodContaining(date, monthStartDay).let { DateRange(it.start, it.end) }
    BudgetPeriod.Annual -> {
        val start = LocalDate.of(if (date.monthValue >= 4) date.year else date.year - 1, 4, 1)
        DateRange(start, start.plusYears(1).minusDays(1))
    }
}
