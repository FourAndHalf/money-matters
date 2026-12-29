package com.moneymatters.app.core.ledger

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerDao {
    @Insert suspend fun insertAccount(account: AccountEntity)

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun getAccount(id: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE name = :name LIMIT 1")
    suspend fun findAccountByName(name: String): AccountEntity?

    @Query("SELECT * FROM accounts WHERE isArchived = 0 ORDER BY name")
    fun accounts(): Flow<List<AccountEntity>>

    @Update suspend fun updateAccount(account: AccountEntity)

    @Insert suspend fun insertTransaction(transaction: TransactionEntity)

    @Update suspend fun updateTransaction(transaction: TransactionEntity)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getTransaction(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions ORDER BY date DESC")
    fun transactions(): Flow<List<TransactionEntity>>

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteTransaction(id: String)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteAccount(id: String)

    @Query("SELECT DISTINCT transactionId FROM postings WHERE accountId = :accountId")
    suspend fun transactionIdsForAccount(accountId: String): List<String>

    @Insert suspend fun insertPostings(postings: List<PostingEntity>)

    @Query("DELETE FROM postings WHERE transactionId = :transactionId")
    suspend fun deletePostingsForTransaction(transactionId: String)

    @Query("SELECT * FROM postings WHERE transactionId = :transactionId")
    suspend fun getPostingsForTransaction(transactionId: String): List<PostingEntity>

    /** Drafts aren't booked yet, so they never count toward a balance. */
    @Query(
        "SELECT p.* FROM postings p JOIN transactions t ON t.id = p.transactionId " +
            "WHERE p.accountId = :accountId AND t.status != 'Draft'",
    )
    suspend fun getBookedPostingsForAccount(accountId: String): List<PostingEntity>

    @Query(
        "SELECT COALESCE(SUM(COALESCE(p.debitPaise, 0) - COALESCE(p.creditPaise, 0)), 0) FROM postings p JOIN transactions t ON t.id = p.transactionId " +
            "WHERE p.accountId = :accountId AND t.status != 'Draft' AND t.date <= :date",
    )
    suspend fun bookedNetUpTo(accountId: String, date: String): Long

    @Query("SELECT MAX(t.date) FROM postings p JOIN transactions t ON t.id = p.transactionId WHERE p.accountId = :accountId AND t.status != 'Draft' AND t.date > :date")
    suspend fun lastBookedAfter(accountId: String, date: String): String?

    /** The audit lines for [lockUpTo]; run first, while the old statuses are still there to record. */
    @Query(
        "INSERT INTO audit_log (whenMillis, transactionId, action, summary, `before`, `after`) " +
            "SELECT :now, id, 'StatusChanged', status || ' → Locked', status, 'Locked' FROM transactions WHERE date <= :end AND status IN ('Posted', 'Reconciled')",
    )
    suspend fun auditLockUpTo(end: String, now: Long)

    @Query("UPDATE transactions SET status = 'Locked' WHERE date <= :end AND status IN ('Posted', 'Reconciled')")
    suspend fun lockUpTo(end: String): Int

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun upsertCheck(check: StatementCheckEntity)

    @Query("SELECT * FROM statement_checks")
    suspend fun getAllChecks(): List<StatementCheckEntity>

    @Query("DELETE FROM statement_checks WHERE accountId = :accountId")
    suspend fun deleteChecks(accountId: String)

    // Whole-ledger reads for LedgerRepository.snapshot(), which runs them inside one transaction.
    @Query("SELECT * FROM accounts")
    suspend fun getAllAccounts(): List<AccountEntity>

    @Query("SELECT * FROM transactions")
    suspend fun getAllTransactions(): List<TransactionEntity>

    @Query("SELECT * FROM postings")
    suspend fun getAllPostings(): List<PostingEntity>

    @Query("SELECT * FROM audit_log ORDER BY whenMillis, id")
    suspend fun getAllAuditLog(): List<AuditLogEntity>

    @Insert suspend fun insertAuditLog(entry: AuditLogEntity)

    @Query("SELECT COUNT(*) FROM audit_log WHERE transactionId = :transactionId AND action = 'Reversed'")
    suspend fun reversedCount(transactionId: String): Int

    @Query("SELECT * FROM audit_log WHERE transactionId = :transactionId ORDER BY whenMillis")
    fun auditLogForTransaction(transactionId: String): Flow<List<AuditLogEntity>>

    @Insert suspend fun insertClosedPeriod(period: ClosedPeriodEntity)

    @Query("SELECT * FROM closed_periods ORDER BY start")
    suspend fun getAllClosedPeriods(): List<ClosedPeriodEntity>

    @Query("SELECT COUNT(*) FROM closed_periods WHERE start <= :date AND end >= :date")
    suspend fun closedPeriodsCovering(date: String): Int

    @Insert suspend fun insertCreditCard(card: CreditCardEntity)

    @Query("DELETE FROM credit_cards WHERE accountId = :accountId")
    suspend fun deleteCreditCard(accountId: String)

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun upsertCreditCard(card: CreditCardEntity)

    @Query("SELECT * FROM credit_cards")
    suspend fun getAllCreditCards(): List<CreditCardEntity>
}
