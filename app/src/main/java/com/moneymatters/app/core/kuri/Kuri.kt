package com.moneymatters.app.core.kuri

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.REVERSAL_MEMO
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.money.Paise
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.flow.Flow

/**
 * A kuri (chit fund) paid every week, where numbers are drawn by lot. What is in it always comes from its account's balance:
 * weekly payments raise it, and each payout takes out that number's full share, which can leave it owing the weeks to come.
 */
@Entity(tableName = "kuris")
data class KuriEntity(
    /** The Kuri-kind asset account this describes. */
    @PrimaryKey val accountId: String,
    /** What one number pays each week. */
    val weeklyPaise: Long,
    val weeks: Int,
    val startDate: String,
    /** Whether the first week's money goes to the people running it, and so never comes back. */
    val firstWeekToOrganisers: Boolean,
    /** What a number gets when it is drawn. */
    val payoutPaise: Long,
    /** Weeks already paid when it was added; they came in as an opening balance. */
    val weeksBefore: Int,
    val payFromAccountId: String,
    /** What someone else pays to take a drawn number's money: this much at first, less [feeDropPaise] every [feeDropEvery] weeks. */
    val feePaise: Long = 0,
    val feeDropPaise: Long = 0,
    val feeDropEvery: Int = 0,
) {
    /** Weeks whose money comes back in the payout. */
    val sharedWeeks: Int get() = weeks - if (firstWeekToOrganisers) 1 else 0

    /** All one number pays in, apart from the organisers' week. */
    val share: Paise get() = Paise(weeklyPaise * sharedWeeks)

    fun dueOn(week: Int): LocalDate = LocalDate.parse(startDate).plusWeeks(week - 1L)

    /** The week running on [date]: 0 before it starts, and never past the last. */
    fun weekOn(date: LocalDate): Int {
        val days = ChronoUnit.DAYS.between(LocalDate.parse(startDate), date)
        return if (days < 0) 0 else minOf(weeks, (days / 7).toInt() + 1)
    }

    /** The usual fee for passing on a payout drawn in [week]. */
    fun feeIn(week: Int): Paise = Paise(if (feeDropEvery <= 0) feePaise else maxOf(0L, feePaise - feeDropPaise * ((maxOf(1, week) - 1) / feeDropEvery)))
}

/**
 * One number in a kuri. Passing its payout on is a swap: whoever takes the number gives theirs in return, which is then held
 * in its place ([inPlaceOf]). It is passed on, or paid out, for as long as the entry that says so is in the books.
 */
@Entity(tableName = "kuri_numbers", indices = [Index("accountId")])
data class KuriNumberEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val label: String,
    /** Its money had already come before the kuri was added. */
    val paidOutBefore: Boolean = false,
    val feeTransactionId: String? = null,
    val payoutTransactionId: String? = null,
    /** The number given away for this one. */
    val inPlaceOf: String? = null,
)

/** A week paid through the app. */
@Entity(tableName = "kuri_payments", indices = [Index("accountId")])
data class KuriPaymentEntity(@PrimaryKey val transactionId: String, val accountId: String, val week: Int)

@Dao
interface KuriDao {
    @Query("SELECT * FROM kuris") fun kuris(): Flow<List<KuriEntity>>
    @Query("SELECT * FROM kuri_numbers") fun numbers(): Flow<List<KuriNumberEntity>>
    @Query("SELECT * FROM kuri_payments") fun payments(): Flow<List<KuriPaymentEntity>>

    @Query("SELECT * FROM kuris WHERE accountId = :accountId") suspend fun kuri(accountId: String): KuriEntity?
    @Query("SELECT * FROM kuri_numbers WHERE accountId = :accountId") suspend fun numbersOf(accountId: String): List<KuriNumberEntity>
    @Query("SELECT * FROM kuri_numbers WHERE id = :id") suspend fun number(id: String): KuriNumberEntity?
    @Query("SELECT * FROM kuri_payments WHERE accountId = :accountId") suspend fun paymentsOf(accountId: String): List<KuriPaymentEntity>

    @Insert suspend fun insert(kuri: KuriEntity)
    @Insert suspend fun insertNumbers(numbers: List<KuriNumberEntity>)
    @Query("DELETE FROM kuri_numbers WHERE inPlaceOf = :numberId") suspend fun deleteSwappedFor(numberId: String)
    @Insert suspend fun insertPayment(payment: KuriPaymentEntity)
    @Update suspend fun update(kuri: KuriEntity)
    @Update suspend fun updateNumber(number: KuriNumberEntity)

    @Query("DELETE FROM kuris WHERE accountId = :accountId") suspend fun delete(accountId: String)
    @Query("DELETE FROM kuri_numbers WHERE accountId = :accountId") suspend fun deleteNumbers(accountId: String)
    @Query("DELETE FROM kuri_payments WHERE accountId = :accountId") suspend fun deletePayments(accountId: String)
}

const val KURI_CHARGES_ACCOUNT = "Expenses:Kuri Charges"
const val KURI_FEES_ACCOUNT = "Income:Kuri Fees"

/** Entries that still stand: one deleted or reversed no longer counts as paid or received. */
fun standingIds(ledger: LedgerSnapshot): Set<String> {
    val booked = ledger.transactions.filter { it.status != TransactionStatus.Draft }
    val reversed = booked.mapNotNull { it.memo?.takeIf { m -> m.startsWith(REVERSAL_MEMO) }?.removePrefix(REVERSAL_MEMO)?.substringBefore(':') }.toSet()
    return booked.map { it.id }.toSet() - reversed
}

/**
 * Splits [numbers] into the ones held now and the ones given away. A swap whose fee entry was deleted is undone, unless the
 * number that came from it has since been drawn: then it clearly happened, and only the fee is gone.
 */
fun splitHeld(numbers: List<KuriNumberEntity>, standing: Set<String>): Pair<List<KuriNumberEntity>, List<KuriNumberEntity>> {
    val replacement = numbers.filter { it.inPlaceOf != null }.associateBy { it.inPlaceOf }
    fun isGone(n: KuriNumberEntity): Boolean = n.feeTransactionId in standing || replacement[n.id]?.let { it.payoutTransactionId in standing || isGone(it) } == true
    val gone = numbers.filter(::isGone)
    val goneIds = gone.map { it.id }.toSet()
    return numbers.filter { it.id !in goneIds && (it.inPlaceOf == null || it.inPlaceOf in goneIds) } to gone
}

/** The weeks not paid yet, earliest first. */
fun unpaidWeeks(kuri: KuriEntity, payments: List<KuriPaymentEntity>, standing: Set<String>): List<Int> {
    val paid = payments.filter { it.accountId == kuri.accountId && it.transactionId in standing }.map { it.week }.toSet()
    return (kuri.weeksBefore + 1..kuri.weeks).filter { it !in paid }
}

/** Kuris and what happens in them. Every payment, payout and fee is a balanced entry made through [LedgerRepository]. */
class KuriRepository(
    private val database: MoneyMattersDatabase,
    private val ledger: LedgerRepository,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val dao get() = database.kuriDao()

    fun kuris(): Flow<List<KuriEntity>> = dao.kuris()
    fun numbers(): Flow<List<KuriNumberEntity>> = dao.numbers()
    fun payments(): Flow<List<KuriPaymentEntity>> = dao.payments()

    /**
     * Adds a kuri and its account. [terms]' accountId is ignored. Weeks already paid, less what drawn numbers already got,
     * come in as an opening balance on [today], so no bank balance moves. Returns the account's id.
     */
    suspend fun add(name: String, terms: KuriEntity, labels: List<String>, paidOut: Set<String>, today: LocalDate): String = ledger.inTransaction {
        require(name.isNotBlank()) { "Give the kuri a name" }
        require(ledger.accountIdByName(name.trim()) == null) { "There is already an account called ${name.trim()}" }
        require(labels.isNotEmpty() && labels.none { it.isBlank() }) { "Enter the numbers you hold" }
        require(labels.distinct().size == labels.size) { "The same number is there twice" }
        require(labels.containsAll(paidOut)) { "Only your own numbers can have been paid" }
        val id = ledger.createAccount(name.trim(), AccountType.Asset, kind = AccountKind.Kuri)
        val kuri = terms.copy(accountId = id)
        validate(kuri)
        val shared = maxOf(0, kuri.weeksBefore - if (kuri.firstWeekToOrganisers) 1 else 0)
        val opening = kuri.weeklyPaise * shared * labels.size - kuri.share.value * paidOut.size
        if (opening != 0L) {
            val equity = ledger.createAccountIfAbsent("Equity:Opening", AccountType.Equity)
            val amount = Paise(opening).abs()
            val legs = if (opening > 0) listOf(PostingLine(id, debit = amount), PostingLine(equity, credit = amount)) else listOf(PostingLine(equity, debit = amount), PostingLine(id, credit = amount))
            ledger.postTransaction(today, "Opening balance: ${name.trim()}", legs)
        }
        dao.insert(kuri)
        dao.insertNumbers(labels.map { KuriNumberEntity(newId(), id, it, paidOutBefore = it in paidOut) })
        id
    }

    /** Changes the paying account and the fees. The rest is settled once it is running, because entries were made from it. */
    suspend fun update(accountId: String, payFromAccountId: String, fee: Paise, feeDrop: Paise, feeDropEvery: Int) {
        val changed = requireKuri(accountId).copy(payFromAccountId = payFromAccountId, feePaise = fee.value, feeDropPaise = feeDrop.value, feeDropEvery = feeDropEvery)
        validate(changed)
        dao.update(changed)
    }

    /** Takes the kuri off its page. An account with only its opening balance goes too; any other keeps every entry it made. */
    suspend fun remove(accountId: String) = ledger.inTransaction {
        dao.deletePayments(accountId)
        dao.deleteNumbers(accountId)
        dao.delete(accountId)
        val name = ledger.accountName(accountId)
        val hasHistory = ledger.transactionIdsFor(accountId).any { ledger.transaction(it)?.payee != "Opening balance: $name" }
        if (hasHistory) ledger.archiveAccount(accountId) else ledger.deleteAccount(accountId)
    }

    /** Pays the next [count] unpaid weeks for every number held, as one entry a week dated [date]. */
    suspend fun payWeeks(accountId: String, count: Int, date: LocalDate) = ledger.inTransaction {
        val kuri = requireKuri(accountId)
        val standing = standingIds(ledger.read())
        val held = splitHeld(dao.numbersOf(accountId), standing).first.size
        val weeks = unpaidWeeks(kuri, dao.paymentsOf(accountId), standing).take(count)
        require(count > 0 && weeks.size == count) { "Every week is already paid" }
        val name = ledger.accountName(accountId)
        val amount = Paise(kuri.weeklyPaise * held)
        for (week in weeks) {
            val into = if (week == 1 && kuri.firstWeekToOrganisers) ledger.createAccountIfAbsent(KURI_CHARGES_ACCOUNT, AccountType.Expense) else accountId
            val txn = ledger.postTransaction(
                date, "$name week $week", listOf(PostingLine(into, debit = amount), PostingLine(kuri.payFromAccountId, credit = amount)),
                memo = "Week $week of ${kuri.weeks}, $held ${if (held == 1) "number" else "numbers"}",
            )
            dao.insertPayment(KuriPaymentEntity(txn, accountId, week))
        }
    }

    /**
     * Records the money for a drawn number. The number's whole share leaves the kuri, so it ends at nothing once every week
     * is paid; what the payout falls short of that share is a charge, and anything above it is income.
     */
    suspend fun receivePayout(numberId: String, date: LocalDate) = ledger.inTransaction {
        val number = requireNumber(numberId)
        val kuri = requireKuri(number.accountId)
        requireWaiting(number)
        val short = kuri.share.value - kuri.payoutPaise
        val legs = buildList {
            add(PostingLine(kuri.payFromAccountId, debit = Paise(kuri.payoutPaise)))
            if (short > 0) add(PostingLine(ledger.createAccountIfAbsent(KURI_CHARGES_ACCOUNT, AccountType.Expense), debit = Paise(short)))
            add(PostingLine(kuri.accountId, credit = kuri.share))
            if (short < 0) add(PostingLine(ledger.createAccountIfAbsent(KURI_FEES_ACCOUNT, AccountType.Income), credit = Paise(-short)))
        }
        val txn = ledger.postTransaction(date, "${ledger.accountName(kuri.accountId)} payout, number ${number.label}", legs)
        dao.updateNumber(number.copy(payoutTransactionId = txn))
    }

    /** Gives a drawn number to someone else for [fee], and holds the number they gave in return, [newLabel], in its place. */
    suspend fun passOn(numberId: String, newLabel: String, fee: Paise, date: LocalDate) = ledger.inTransaction {
        val number = requireNumber(numberId)
        val kuri = requireKuri(number.accountId)
        val label = newLabel.trim()
        require(fee.value > 0) { "Enter the fee you got" }
        require(label.isNotEmpty()) { "Enter the number they gave you" }
        require(requireWaiting(number).none { it.label == label }) { "You already hold number $label" }
        val fees = ledger.createAccountIfAbsent(KURI_FEES_ACCOUNT, AccountType.Income)
        val txn = ledger.postTransaction(
            date, "${ledger.accountName(kuri.accountId)} fee, number ${number.label}",
            listOf(PostingLine(kuri.payFromAccountId, debit = fee), PostingLine(fees, credit = fee)), memo = "Number ${number.label} passed on for number $label",
        )
        dao.updateNumber(number.copy(feeTransactionId = txn))
        // Left over if this number was swapped before and that entry was deleted.
        dao.deleteSwappedFor(number.id)
        dao.insertNumbers(listOf(KuriNumberEntity(newId(), kuri.accountId, label, inPlaceOf = number.id)))
    }

    /** Refuses a number that can't be drawn any more. Returns the numbers held with it. */
    private suspend fun requireWaiting(number: KuriNumberEntity): List<KuriNumberEntity> {
        val standing = standingIds(ledger.read())
        val held = splitHeld(dao.numbersOf(number.accountId), standing).first
        require(held.any { it.id == number.id }) { "You no longer hold number ${number.label}" }
        require(!number.paidOutBefore && number.payoutTransactionId !in standing) { "Number ${number.label} already has its money" }
        return held
    }

    private suspend fun requireKuri(accountId: String) = requireNotNull(dao.kuri(accountId)) { "No such kuri" }
    private suspend fun requireNumber(id: String) = requireNotNull(dao.number(id)) { "No such number" }

    private suspend fun validate(kuri: KuriEntity) {
        require(kuri.weeklyPaise > 0) { "Enter what one number pays a week" }
        require(kuri.weeks in 2..520) { "Enter how many weeks it runs" }
        require(kuri.payoutPaise > 0) { "Enter what a number gets" }
        require(kuri.weeksBefore in 0..kuri.weeks) { "It only runs for ${kuri.weeks} weeks" }
        require(kuri.feePaise >= 0 && kuri.feeDropPaise >= 0 && kuri.feeDropEvery >= 0) { "A fee can't be less than nothing" }
        LocalDate.parse(kuri.startDate)
        val from = requireNotNull(database.ledgerDao().getAccount(kuri.payFromAccountId)) { "Choose the account you pay from" }
        require(from.type == AccountType.Asset && (from.kind == AccountKind.Bank || from.kind == AccountKind.Cash)) { "Pay from a bank account or cash" }
    }
}
