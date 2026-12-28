package com.moneymatters.app.core.close

import com.moneymatters.app.core.invest.IN_TRANSIT
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.invest.InvestSnapshot
import com.moneymatters.app.core.invest.TDS_RECEIVABLE
import com.moneymatters.app.core.invest.interestTo
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.AuditLogEntity
import com.moneymatters.app.core.ledger.ClosedPeriodEntity
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.SUSPENSE_ACCOUNT
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.reconcile.bookedOn
import java.time.LocalDate

/** Where a first clean start begins: before any entry could be, so nothing can be added behind it. */
private val BEFORE_EVERYTHING = LocalDate.of(1900, 1, 1)

private const val OPENING_EQUITY = "Equity:Opening"
private const val OPENING_PAYEE = "Opening balance: "

/** Months offered as the line to start clean from. */
private const val CUTOFFS_OFFERED = 6

private val OPEN = listOf(TransactionStatus.Draft, TransactionStatus.Posted, TransactionStatus.Reconciled)

/** One account whose real figure on the cutoff can be given. */
sealed interface CleanStartLine {
    val accountId: String
    val name: String

    /** [booked] is in the account's own terms (an amount owed is positive). */
    data class Balance(
        override val accountId: String,
        override val name: String,
        val isLiability: Boolean,
        val booked: Paise,
        /** The day its opening balance is dated, when that is after the cutoff: older entries then count on top of it. */
        val openedLater: LocalDate? = null,
    ) : CleanStartLine

    /** [expected] is what the app works the deposit out to be worth, which is what it is set to if no figure is given. */
    data class Deposit(override val accountId: String, override val name: String, val principal: Paise, val expected: Paise) : CleanStartLine

    data class Holding(override val accountId: String, override val name: String, val units: Units) : CleanStartLine
}

/** What a clean start at the end of [cutoff] would do. */
data class CleanStartPreview(
    val cutoff: Period,
    val lines: List<CleanStartLine>,
    /** Entries it would lock. */
    val entries: Int,
    /** Drafts dated by then; they have to be posted or deleted first. */
    val drafts: Int,
    /** Entries without a category, which would stay that way. */
    val uncategorized: Int,
)

/** Every ended month from the oldest one still open to the latest, newest first: how far behind the closes are. */
fun openMonths(ledger: LedgerSnapshot, today: LocalDate, monthStartDay: Int): List<Period> {
    val oldest = ledger.transactions.filter { it.status in OPEN }.minOfOrNull { it.date }?.let(LocalDate::parse) ?: return emptyList()
    return generateSequence(latestEndedPeriod(today, monthStartDay)) { periodContaining(it.start.minusDays(1), monthStartDay) }
        .takeWhile { !it.end.isBefore(oldest) }.toList()
}

/** The month ends a clean start can be made from, newest first. */
fun cleanStartCutoffs(ledger: LedgerSnapshot, today: LocalDate, monthStartDay: Int): List<Period> = openMonths(ledger, today, monthStartDay).take(CUTOFFS_OFFERED)

fun cleanStartPreview(ledger: LedgerSnapshot, invest: InvestSnapshot, cutoff: Period): CleanStartPreview {
    val end = cutoff.end
    val upTo = ledger.transactions.filter { !LocalDate.parse(it.date).isAfter(end) }
    val byId = ledger.transactions.associateBy { it.id }
    val booked = upTo.filter { it.status != TransactionStatus.Draft }.map { it.id }.toSet()
    val touched = ledger.postings.filter { it.transactionId in booked }.map { it.accountId }.toSet()
    val holdings = invest.holdings.associateBy { it.accountId }
    val deposits = invest.fixedDeposits.associateBy { it.accountId }
    val lines = ledger.accounts
        .filter { it.id in touched && (it.type == AccountType.Asset || it.type == AccountType.Liability) && it.name != IN_TRANSIT && it.name != TDS_RECEIVABLE }
        .sortedBy { it.name.lowercase() }
        .mapNotNull { a ->
            val holding = holdings[a.id]
            val deposit = deposits[a.id]
            when {
                holding != null -> unitsHeldOn(ledger, invest, holding, end).takeIf { it.micro > 0 }?.let { CleanStartLine.Holding(a.id, a.name, it) }
                // One paid out since is already settled by its payout.
                deposit != null -> if (deposit.closedOn != null) null else CleanStartLine.Deposit(a.id, a.name, Paise(deposit.principalPaise), Paise(deposit.principalPaise) + deposit.interestTo(end))
                else -> {
                    val net = bookedOn(ledger, a.id, end)
                    if (a.isArchived && net == Paise.Zero) return@mapNotNull null
                    val opened = ledger.postings.filter { it.accountId == a.id }.mapNotNull { byId[it.transactionId] }
                        .firstOrNull { it.payee.startsWith(OPENING_PAYEE) && it.status in OPEN && LocalDate.parse(it.date).isAfter(end) }
                    val liability = a.type == AccountType.Liability
                    CleanStartLine.Balance(a.id, a.name, liability, if (liability) -net else net, opened?.let { LocalDate.parse(it.date) })
                }
            }
        }
    val suspense = ledger.accounts.filter { it.name == SUSPENSE_ACCOUNT }.map { it.id }.toSet()
    val lockable = upTo.filter { it.status == TransactionStatus.Posted || it.status == TransactionStatus.Reconciled }.map { it.id }.toSet()
    return CleanStartPreview(
        cutoff, lines, entries = lockable.size, drafts = upTo.count { it.status == TransactionStatus.Draft },
        uncategorized = ledger.postings.filter { it.accountId in suspense && it.transactionId in lockable }.map { it.transactionId }.distinct().size,
    )
}

/** The real figures given for a clean start, by account. An account left out keeps what the books say. */
data class CleanStartFigures(val amounts: Map<String, Paise> = emptyMap(), val units: Map<String, Units> = emptyMap())

/**
 * Starts the books clean from a date: sets each account to its real figure that day and locks everything up to it in one
 * step, kept as a single close marked unchecked. The next month then closes like any other.
 */
class CleanStartRepository(
    private val database: MoneyMattersDatabase,
    private val ledger: LedgerRepository,
    private val invest: InvestRepository,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /** All of it lands, or none does. [typedLabel] must be the cutoff month's name. Returns how many entries were locked. */
    suspend fun start(cutoff: Period, figures: CleanStartFigures, typedLabel: String, today: LocalDate): Int {
        if (!typedLabel.trim().equals(cutoff.label, ignoreCase = true)) throw CloseNotAllowedException("Type ${cutoff.label} to confirm")
        if (!today.isAfter(cutoff.end)) throw CloseNotAllowedException("${cutoff.label} hasn't ended yet")
        return ledger.inTransaction {
            val dao = database.ledgerDao()
            val previous = dao.getAllClosedPeriods().lastOrNull()
            val start = previous?.let { LocalDate.parse(it.end).plusDays(1) } ?: BEFORE_EVERYTHING
            if (!start.isBefore(cutoff.end)) throw CloseNotAllowedException("${cutoff.label} is already closed")
            val before = ledger.read()
            val preview = cleanStartPreview(before, invest.read(), cutoff)
            if (preview.drafts > 0) throw CloseNotAllowedException("Post or delete the drafts from before this date first")
            preview.lines.forEach { set(it, figures, cutoff.end, before) }

            dao.auditLockUpTo(cutoff.end.toString(), nowMillis())
            val locked = dao.lockUpTo(cutoff.end.toString())
            val after = ledger.read()
            val whole = Period(start, cutoff.end)
            // What was given and what was only kept is part of what the hash covers.
            val given = preview.lines.joinToString("\n") { line ->
                "${line.accountId}|${figures.amounts[line.accountId]?.value ?: figures.units[line.accountId]?.micro ?: "kept"}"
            }
            val snapshot = "clean start\n$given\n${priceSnapshot(after, invest.read(), whole)}"
            val prev = previous?.hash ?: GENESIS_HASH
            val hash = chainHash(prev, whole, canonicalText(after, whole), snapshot)
            dao.insertClosedPeriod(ClosedPeriodEntity(whole.start.toString(), whole.end.toString(), nowMillis(), prev, hash, snapshot, unchecked = true))
            dao.insertAuditLog(AuditLogEntity(whenMillis = nowMillis(), transactionId = null, action = "CleanStart", summary = "Clean start from ${cutoff.end}: $locked entries locked, not checked against statements", after = hash))
            locked
        }
    }

    private suspend fun set(line: CleanStartLine, figures: CleanStartFigures, date: LocalDate, before: LedgerSnapshot) {
        when (line) {
            is CleanStartLine.Holding -> figures.units[line.accountId]?.let {
                if (it != line.units) throw CloseNotAllowedException("${line.name}: enter the missing buy or sale first, then start clean")
                ledger.recordCheck(line.accountId, date, units = it)
            }
            is CleanStartLine.Deposit -> {
                val real = figures.amounts[line.accountId]
                if (real == null) invest.accrueInterest(line.accountId, date) else {
                    invest.confirmDeposit(line.accountId, date, real)
                    ledger.recordCheck(line.accountId, date, amount = real)
                }
            }
            is CleanStartLine.Balance -> figures.amounts[line.accountId]?.let { real ->
                if (line.openedLater != null) dropLaterOpening(line, date, before)
                val gap = real - line.booked
                if (gap != Paise.Zero) {
                    // Old gaps go against opening balances: they are not this month's spending or income.
                    val equity = ledger.createAccountIfAbsent(OPENING_EQUITY, AccountType.Equity)
                    val debit = (gap.value > 0) != line.isLiability
                    val size = Paise(kotlin.math.abs(gap.value))
                    ledger.postTransaction(
                        date, "Clean start: ${line.name}",
                        if (debit) listOf(PostingLine(line.accountId, debit = size), PostingLine(equity, credit = size)) else listOf(PostingLine(equity, debit = size), PostingLine(line.accountId, credit = size)),
                        memo = "Set to its real balance",
                    )
                }
                ledger.recordCheck(line.accountId, date, amount = real)
            }
        }
    }

    /** The real balance on the cutoff replaces an opening balance dated after it; keeping both would count the money twice. */
    private suspend fun dropLaterOpening(line: CleanStartLine.Balance, date: LocalDate, before: LedgerSnapshot) {
        val ids = before.postings.filter { it.accountId == line.accountId }.map { it.transactionId }.toSet()
        val openings = before.transactions.filter { it.id in ids && it.payee.startsWith(OPENING_PAYEE) && it.status in OPEN && LocalDate.parse(it.date).isAfter(date) }
        for (t in openings) {
            if (t.status == TransactionStatus.Reconciled) ledger.reverse(t.id, "Replaced by a clean start") else ledger.deleteEntries(listOf(t.id), "Replaced by a clean start")
        }
    }
}
