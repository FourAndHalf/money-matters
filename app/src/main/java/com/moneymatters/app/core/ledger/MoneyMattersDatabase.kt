package com.moneymatters.app.core.ledger

import androidx.room.AutoMigration
import com.moneymatters.app.core.market.AlertEventEntity
import com.moneymatters.app.core.market.AlertRuleEntity
import com.moneymatters.app.core.market.MarketBarEntity
import com.moneymatters.app.core.market.MarketDao
import com.moneymatters.app.core.market.SavedScreenEntity
import com.moneymatters.app.core.market.WatchlistEntity
import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.moneymatters.app.core.invest.Compounding
import com.moneymatters.app.core.invest.CorporateActionEntity
import com.moneymatters.app.core.invest.CorporateActionKind
import com.moneymatters.app.core.invest.FixedDepositEntity
import com.moneymatters.app.core.invest.FundClass
import com.moneymatters.app.core.invest.HoldingEntity
import com.moneymatters.app.core.invest.InvestDao
import com.moneymatters.app.core.invest.Instrument
import com.moneymatters.app.core.invest.LotConsumptionEntity
import com.moneymatters.app.core.invest.LotEntity
import com.moneymatters.app.core.invest.PendingAllotmentEntity
import com.moneymatters.app.core.invest.PriceEntity
import com.moneymatters.app.core.invest.PriceFetchLogEntity
import com.moneymatters.app.core.invest.PriceStatus
import com.moneymatters.app.core.invest.SipPlanEntity
import com.moneymatters.app.core.invest.SipSkipEntity
import com.moneymatters.app.core.budget.BudgetDao
import com.moneymatters.app.core.loan.LoanDao
import com.moneymatters.app.core.loan.LoanEntity
import com.moneymatters.app.core.loan.LoanPaymentEntity
import com.moneymatters.app.core.budget.BudgetEntity
import com.moneymatters.app.core.budget.BudgetPeriod
import com.moneymatters.app.core.budget.NumbersPlanEntity
import com.moneymatters.app.core.kuri.KuriDao
import com.moneymatters.app.core.kuri.KuriEntity
import com.moneymatters.app.core.kuri.KuriNumberEntity
import com.moneymatters.app.core.kuri.KuriPaymentEntity
import com.moneymatters.app.core.recurring.Frequency
import com.moneymatters.app.core.recurring.RecurringDao
import com.moneymatters.app.core.recurring.RecurringRuleEntity

class LedgerConverters {
    @TypeConverter fun fromAccountType(value: AccountType) = value.name
    @TypeConverter fun toAccountType(value: String) = AccountType.valueOf(value)

    @TypeConverter fun fromTransactionStatus(value: TransactionStatus) = value.name
    @TypeConverter fun toTransactionStatus(value: String) = TransactionStatus.valueOf(value)

    @TypeConverter fun fromAccountKind(value: AccountKind?) = value?.name
    @TypeConverter fun toAccountKind(value: String?) = value?.let(AccountKind::valueOf)

    @TypeConverter fun fromDecisionKind(value: DecisionKind?) = value?.name
    @TypeConverter fun toDecisionKind(value: String?) = value?.let(DecisionKind::valueOf)

    @TypeConverter fun fromPlanKind(value: PlanKind?) = value?.name
    @TypeConverter fun toPlanKind(value: String?) = value?.let(PlanKind::valueOf)

    @TypeConverter fun fromPaymentMethod(value: PaymentMethod?) = value?.name
    @TypeConverter fun toPaymentMethod(value: String?) = value?.let(PaymentMethod::valueOf)

    @TypeConverter fun fromInstrument(value: Instrument) = value.name
    @TypeConverter fun toInstrument(value: String) = Instrument.valueOf(value)

    @TypeConverter fun fromFundClass(value: FundClass?) = value?.name
    @TypeConverter fun toFundClass(value: String?) = value?.let(FundClass::valueOf)

    @TypeConverter fun fromPriceStatus(value: PriceStatus) = value.name
    @TypeConverter fun toPriceStatus(value: String) = PriceStatus.valueOf(value)

    @TypeConverter fun fromCompounding(value: Compounding) = value.name
    @TypeConverter fun toCompounding(value: String) = Compounding.valueOf(value)

    @TypeConverter fun fromLiquidityTier(value: LiquidityTier?) = value?.name
    @TypeConverter fun toLiquidityTier(value: String?) = value?.let(LiquidityTier::valueOf)

    @TypeConverter fun fromAccountGoal(value: AccountGoal?) = value?.name
    @TypeConverter fun toAccountGoal(value: String?) = value?.let(AccountGoal::valueOf)

    @TypeConverter fun fromCountsAs(value: CountsAs?) = value?.name
    @TypeConverter fun toCountsAs(value: String?) = value?.let(CountsAs::valueOf)

    @TypeConverter fun fromBudgetPeriod(value: BudgetPeriod) = value.name
    @TypeConverter fun toBudgetPeriod(value: String) = BudgetPeriod.valueOf(value)

    @TypeConverter fun fromFrequency(value: Frequency) = value.name
    @TypeConverter fun toFrequency(value: String) = Frequency.valueOf(value)

    @TypeConverter fun fromCorporateActionKind(value: CorporateActionKind) = value.name
    @TypeConverter fun toCorporateActionKind(value: String) = CorporateActionKind.valueOf(value)
}

@DeleteColumn(tableName = "corporate_actions", columnName = "ratioNum")
@DeleteColumn(tableName = "corporate_actions", columnName = "ratioDen")
class CorporateActionsV4 : AutoMigrationSpec

/** The separate capital gains categories (STCG/LTCG, Equity/Other, Slab) become the one [CAPITAL_GAINS_ACCOUNT], and their entries move to it. */
class MergeCapitalGainsV18 : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        val old = "SELECT id FROM accounts WHERE name LIKE '$CAPITAL_GAINS_ACCOUNT:%'"
        val merged = "(SELECT id FROM accounts WHERE name = '$CAPITAL_GAINS_ACCOUNT' LIMIT 1)"
        db.execSQL(
            "INSERT INTO accounts (id, name, type, isArchived, inNetWorth, isPinned) SELECT ?, '$CAPITAL_GAINS_ACCOUNT', 'Income', 0, 1, 0 " +
                "WHERE EXISTS ($old) AND $merged IS NULL",
            arrayOf(UUID.randomUUID().toString()),
        )
        db.execSQL(
            "INSERT INTO audit_log (whenMillis, transactionId, action, summary, `before`, `after`) " +
                "SELECT ?, p.transactionId, 'Edited', 'Category merged', group_concat(DISTINCT a.name), '$CAPITAL_GAINS_ACCOUNT' " +
                "FROM postings p JOIN accounts a ON a.id = p.accountId WHERE a.id IN ($old) GROUP BY p.transactionId",
            arrayOf(System.currentTimeMillis()),
        )
        db.execSQL("UPDATE postings SET bookedAccountId = accountId, accountId = $merged WHERE accountId IN ($old)")
        db.execSQL("UPDATE recurring_rules SET fromAccountId = $merged WHERE fromAccountId IN ($old)")
        db.execSQL("UPDATE recurring_rules SET toAccountId = $merged WHERE toAccountId IN ($old)")
        db.execSQL("DELETE FROM accounts WHERE id IN ($old)")
    }
}

@Database(
    entities = [
        AccountEntity::class, TransactionEntity::class, PostingEntity::class, AuditLogEntity::class,
        HoldingEntity::class, LotEntity::class, LotConsumptionEntity::class, PriceEntity::class,
        FixedDepositEntity::class, SipPlanEntity::class, CorporateActionEntity::class, PendingAllotmentEntity::class, SipSkipEntity::class, PriceFetchLogEntity::class,
        ClosedPeriodEntity::class, StatementCheckEntity::class, CreditCardEntity::class, RecurringRuleEntity::class, BudgetEntity::class, LoanEntity::class, LoanPaymentEntity::class,
        MarketBarEntity::class, WatchlistEntity::class, AlertRuleEntity::class, AlertEventEntity::class, SavedScreenEntity::class, NumbersPlanEntity::class,
        KuriEntity::class, KuriNumberEntity::class, KuriPaymentEntity::class,
    ],
    version = 20,
    autoMigrations = [
        // v2: account kind; decision, plan and payment-method tags on transactions. All nullable.
        AutoMigration(from = 1, to = 2),
        // v3: investments (holdings, lots, prices, FDs, SIP plans, corporate actions), units on postings, accounts' inNetWorth.
        AutoMigration(from = 2, to = 3),
        // v4: corporate actions carry a ratio and their ledger entry instead of a num/den pair.
        AutoMigration(from = 3, to = 4, spec = CorporateActionsV4::class),
        // v5: fund purchases waiting In Transit for their units.
        AutoMigration(from = 4, to = 5),
        // v6: fixed deposits remember the entries that opened and closed them.
        AutoMigration(from = 5, to = 6),
        // v7: SIP instalments the investor skipped.
        AutoMigration(from = 6, to = 7),
        // v8: the price download log.
        AutoMigration(from = 7, to = 8),
        // v9: month-end closes and their hash chain.
        AutoMigration(from = 8, to = 9),
        // v10: credit card limit and statement day.
        AutoMigration(from = 9, to = 10),
        // v11: bonds carry a coupon and a maturity date.
        AutoMigration(from = 10, to = 11),
        // v12: accounts can be pinned to Home.
        AutoMigration(from = 11, to = 12),
        // v13: recurring rules.
        AutoMigration(from = 12, to = 13),
        // v14: category budgets.
        AutoMigration(from = 13, to = 14),
        // v15: loan terms and the EMIs paid through the app.
        AutoMigration(from = 14, to = 15),
        // v16: accounts carry a liquidity tier and a goal, both optional.
        AutoMigration(from = 15, to = 16),
        // v17: daily market prices, watchlist, alert rules and events, saved screens. New tables only.
        AutoMigration(from = 16, to = 17),
        // v18: one capital gains category; a moved leg remembers the one it was booked under.
        AutoMigration(from = 17, to = 18, spec = MergeCapitalGainsV18::class),
        // v19: deposits carry on from the value a statement confirmed; statement checks are kept; a close can be a clean start.
        AutoMigration(from = 18, to = 19),
        // v20: the plan for the four numbers, kuris, and what money moved into an account counts as.
        AutoMigration(from = 19, to = 20),
    ],
)
@TypeConverters(LedgerConverters::class)
abstract class MoneyMattersDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao
    abstract fun investDao(): InvestDao
    abstract fun recurringDao(): RecurringDao
    abstract fun budgetDao(): BudgetDao
    abstract fun kuriDao(): KuriDao
    abstract fun loanDao(): LoanDao
    abstract fun marketDao(): MarketDao
}
