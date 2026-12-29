package com.moneymatters.app.core.budget

import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** Keeps the plan for the four numbers. */
class NumbersRepository(private val database: MoneyMattersDatabase) {
    fun plans(): Flow<List<NumbersPlanEntity>> = database.budgetDao().plans()

    /** Uses [plan] from the month starting on [monthStart]. Earlier months keep the plan they had. */
    suspend fun setPlan(plan: NumbersPlan, monthStart: LocalDate) =
        database.budgetDao().upsertPlan(NumbersPlanEntity(monthStart.toString(), plan.fixed, plan.savings, plan.investments))
}
