package com.moneymatters.app.core.budget

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** The plan for the four numbers. The category budgets they replaced stay in the database, unread, so nobody's figures are lost. */
@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets WHERE accountId = :accountId") suspend fun forAccount(accountId: String): BudgetEntity?

    @Query("SELECT * FROM number_plans ORDER BY effectiveFrom") fun plans(): Flow<List<NumbersPlanEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertPlan(plan: NumbersPlanEntity)
}

