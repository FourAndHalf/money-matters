package com.moneymatters.app.core.reconcile

import com.moneymatters.app.core.close.unitsHeldOn
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.invest.InvestSnapshot
import com.moneymatters.app.core.invest.TDS_RECEIVABLE
import com.moneymatters.app.core.invest.interestTo
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.IllegalLifecycleTransitionException
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.loan.INTEREST_ACCOUNT
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import java.time.LocalDate

/**
 * One booked entry waiting to be matched against a statement. [amount] is the entry's effect on what the bank
 * (or card issuer) would show: money in is positive for an asset, and an amount owed is positive for a liability.
 */
data class ReconcileLine(val transactionId: String, val date: LocalDate, val payee: String, val amount: Paise)

/** What an account's statement can answer, so what reconciling it asks for. */
sealed interface StatementView {
    val accountId: String
    val accountName: String
}

/** What reconciling an account starts from: the balance already confirmed, and the entries still to confirm. */
data class ReconcileView(
    override val accountId: String,
    override val accountName: String,
    val isLiability: Boolean,
    /** Everything already Reconciled, Locked or adjusted: the part of the balance a past statement confirmed. */
    val cleared: Paise,
    val lines: List<ReconcileLine>,
    /** Entries dated after the statement, which it can't show. */
    val laterCount: Int = 0,
    val kind: AccountKind? = AccountKind.Bank,
) : StatementView {
    /** How far the statement is from the books once the ticked entries are counted: zero means they agree. */
    fun difference(statement: Paise, ticked: Set<String>): Paise =
        statement - (cleared + Paise(lines.filter { it.transactionId in ticked }.sumOf { it.amount.value }))
}

/** A fixed deposit is checked by its value: whatever the books are short of is interest. */
data class DepositView(
    override val accountId: String,
    override val accountName: String,
    val principal: Paise,
    /** What the books hold on the statement's day: principal and the interest booked so far. */
    val booked: Paise,
    /** What the app works it out to be worth that day. */
    val expected: Paise,
    val startedOn: LocalDate,
    val confirmedOn: LocalDate?,
) : StatementView

/** Stocks, funds and bonds are checked by units: the books hold what was paid, which no broker shows. */
data class UnitsView(
    override val accountId: String,
    override val accountName: String,
    val holdingId: String,
    val units: Units,
    val checkedOn: LocalDate?,
) : StatementView

/** What to ask about [accountId] for a statement of [date], or null if it has none (income, expenses and equity). */
fun statementView(ledger: LedgerSnapshot, invest: InvestSnapshot, accountId: String, date: LocalDate): StatementView? {
    val account = ledger.accounts.firstOrNull { it.id == accountId } ?: return null
    invest.holdings.firstOrNull { it.accountId == accountId }?.let {
        return UnitsView(accountId, account.name, it.id, unitsHeldOn(ledger, invest, it, date), ledger.checkedUpTo(accountId))
    }
    invest.fixedDeposits.firstOrNull { it.accountId == accountId && it.closedOn == null }?.let { fd ->
        val principal = Paise(fd.principalPaise)
        return DepositView(
            accountId, account.name, principal, bookedOn(ledger, accountId, date), principal + fd.interestTo(date),
            LocalDate.parse(fd.startDate), fd.confirmedOn?.let(LocalDate::parse),
        )
    }
    return reconcileView(ledger, accountId, date)
}

/** Debits less credits on [accountId] up to [date], drafts aside. */
internal fun bookedOn(ledger: LedgerSnapshot, accountId: String, date: LocalDate): Paise {
    val counted = ledger.transactions.filter { it.status != TransactionStatus.Draft && !LocalDate.parse(it.date).isAfter(date) }.map { it.id }.toSet()
    return Paise(ledger.postings.filter { it.accountId == accountId && it.transactionId in counted }.sumOf { (it.debitPaise ?: 0) - (it.creditPaise ?: 0) })
}

/** The account's reconcile view for a statement of [upTo], or null if it isn't an asset or liability (income, expense and equity have no statement). */
fun reconcileView(ledger: LedgerSnapshot, accountId: String, upTo: LocalDate = LocalDate.MAX): ReconcileView? {
    val account = ledger.accounts.firstOrNull { it.id == accountId } ?: return null
    val liability = when (account.type) {
        AccountType.Asset -> false
        AccountType.Liability -> true
        else -> return null
    }
    fun natural(debit: Long, credit: Long) = Paise(if (liability) credit - debit else debit - credit)
    val byTransaction = ledger.postings.filter { it.accountId == accountId }.groupBy { it.transactionId }
    val net = byTransaction.mapValues { (_, legs) -> natural(legs.sumOf { it.debitPaise ?: 0L }, legs.sumOf { it.creditPaise ?: 0L }) }
    var cleared = Paise.Zero
    var later = 0
    val lines = mutableListOf<ReconcileLine>()
    for (t in ledger.transactions) {
        val amount = net[t.id] ?: continue
        if (LocalDate.parse(t.date).isAfter(upTo)) {
            if (t.status == TransactionStatus.Posted) later++
            continue
        }
        when (t.status) {
            TransactionStatus.Draft -> Unit // never counted
            TransactionStatus.Posted -> lines += ReconcileLine(t.id, LocalDate.parse(t.date), t.payee, amount)
            TransactionStatus.Reconciled, TransactionStatus.Locked, TransactionStatus.PriorPeriodAdjustment -> cleared += amount
        }
    }
    return ReconcileView(account.id, account.name, liability, cleared, lines.sortedWith(compareBy({ it.date }, { it.payee })), later, account.kind)
}

/** How many of the latest entries [likelyTicks] tries leaving out in pairs. */
private const val PAIRS_TRIED = 40

/**
 * The entries a statement of [statement] most likely shows: all of them, unless leaving out one, or two, is exactly
 * what makes the balance agree. Those are usually payments that hadn't reached the bank yet, so the latest are tried first.
 */
fun likelyTicks(view: ReconcileView, statement: Paise): Set<String> {
    val all = view.lines.map { it.transactionId }.toSet()
    val extra = -view.difference(statement, all).value
    if (extra == 0L) return all
    val latest = view.lines.asReversed()
    latest.firstOrNull { it.amount.value == extra }?.let { return all - it.transactionId }
    val recent = latest.take(PAIRS_TRIED)
    for (i in recent.indices) for (j in i + 1 until recent.size) {
        if (recent[i].amount.value + recent[j].amount.value == extra) return all - recent[i].transactionId - recent[j].transactionId
    }
    return all
}

/** The statement doesn't agree with the books and the ticked entries, so nothing was reconciled. */
class ReconcileMismatchException(val difference: Paise) : IllegalStateException("The balance is still ${difference.value} paise out")

const val UNACCOUNTED = "Expenses:Unaccounted"
const val BANK_CHARGES = "Expenses:Bank Charges"
const val INTEREST_INCOME = "Income:Interest"
const val CONTRIBUTIONS = "Income:Contributions"

/** Why a statement and the books differ. Each one but [Missing] can be booked on the spot, against [account]. */
enum class DifferenceReason(val account: String?, val accountType: AccountType, val payee: String) {
    InterestEarned(INTEREST_INCOME, AccountType.Income, "Interest"),
    /** Money that reached the account without passing through a bank, such as an employer's share of EPF. */
    Contribution(CONTRIBUTIONS, AccountType.Income, "Contribution"),
    InterestCharged(INTEREST_ACCOUNT, AccountType.Expense, "Interest charged"),
    Charge(BANK_CHARGES, AccountType.Expense, "Bank charge"),
    TaxDeducted(TDS_RECEIVABLE, AccountType.Asset, "Tax deducted at source"),
    /** Something is missing from the books: only the investor can enter it. */
    Missing(null, AccountType.Expense, ""),
    Unknown(UNACCOUNTED, AccountType.Expense, "Unaccounted difference"),
}

/** The reasons that could explain [difference] on this account, likeliest first. */
fun reasonsFor(view: ReconcileView, difference: Paise): List<DifferenceReason> = buildList {
    val more = difference.value > 0
    when {
        view.isLiability && more -> { add(DifferenceReason.InterestCharged); add(DifferenceReason.Charge) }
        view.isLiability -> Unit
        view.kind == AccountKind.Cash -> Unit
        more -> { add(DifferenceReason.InterestEarned); if (view.kind == null) add(DifferenceReason.Contribution) }
        else -> { add(DifferenceReason.Charge); add(DifferenceReason.TaxDeducted) }
    }
    add(DifferenceReason.Missing)
    add(DifferenceReason.Unknown)
}

/** Reconciliation (plan.html → P10): confirm an account against its statement, and resolve what doesn't match. */
class ReconcileRepository(private val ledger: LedgerRepository, private val invest: InvestRepository) {

    /**
     * Reconciles the ticked entries, but only if the books on [date] then agree with [statement] to the paisa. The check is
     * redone here against the live ledger, so a stale screen can't lock entries that no longer add up. Returns how many.
     */
    suspend fun finish(accountId: String, statement: Paise, ticked: Set<String>, date: LocalDate): Int = ledger.inTransaction {
        val view = requireNotNull(reconcileView(ledger.read(), accountId, date)) { "This account has no statement to reconcile" }
        val known = view.lines.map { it.transactionId }.toSet()
        if (!known.containsAll(ticked)) throw IllegalLifecycleTransitionException("An entry you ticked is no longer waiting to be reconciled")
        val difference = view.difference(statement, ticked)
        if (difference != Paise.Zero) throw ReconcileMismatchException(difference)
        ticked.forEach { ledger.reconcile(it) }
        ledger.recordCheck(accountId, date, amount = statement)
        ticked.size
    }

    /** Sets a deposit to its statement's [value] on [date], booking the gap as interest. Returns the interest booked. */
    suspend fun confirmDeposit(accountId: String, value: Paise, date: LocalDate): Paise = ledger.inTransaction {
        val booked = invest.confirmDeposit(accountId, date, value)
        reconcileOwnEntries(accountId, date)
        ledger.recordCheck(accountId, date, amount = value)
        booked
    }

    /** Confirms that a holding's statement shows [units] on [date]; refused if the books hold anything else. */
    suspend fun confirmUnits(accountId: String, units: Units, date: LocalDate) = ledger.inTransaction {
        val view = statementView(ledger.read(), invest.read(), accountId, date)
        require(view is UnitsView) { "This account isn't a holding" }
        require(view.units == units) { "The books hold a different number of units" }
        reconcileOwnEntries(accountId, date)
        ledger.recordCheck(accountId, date, units = units)
    }

    /** What an investment's statement vouches for by itself. An entry that moved money through a bank, card or cash waits for that account's own statement. */
    private suspend fun reconcileOwnEntries(accountId: String, date: LocalDate) {
        val snapshot = ledger.read()
        val paying = snapshot.accounts.filter { it.kind in listOf(AccountKind.Bank, AccountKind.Cash, AccountKind.CreditCard, AccountKind.Broker) }.map { it.id }.toSet()
        val accounts = snapshot.postings.groupBy({ it.transactionId }, { it.accountId })
        snapshot.transactions
            .filter { it.status == TransactionStatus.Posted && !LocalDate.parse(it.date).isAfter(date) }
            .filter { t -> accounts[t.id].orEmpty().let { accountId in it && it.none(paying::contains) } }
            .forEach { ledger.reconcile(it.id) }
    }

    /**
     * Books [difference] (what the statement shows beyond the books, in the account's own terms) for [reason], dated the
     * day of the statement. The entry is Posted and shows up ready to tick. A difference nobody can explain needs a [note].
     */
    suspend fun postDifference(accountId: String, difference: Paise, note: String, date: LocalDate, reason: DifferenceReason = DifferenceReason.Unknown): String {
        require(difference != Paise.Zero) { "There is no difference to post" }
        require(reason != DifferenceReason.Unknown || note.isNotBlank()) { "Say what the difference is" }
        val name = requireNotNull(reason.account) { "Enter the missing entry instead" }
        val view = requireNotNull(reconcileView(ledger.read(), accountId)) { "This account has no statement to reconcile" }
        val other = ledger.createAccountIfAbsent(name, reason.accountType)
        require(other != accountId) { "Choose another reason for this account" }
        val amount = Paise(kotlin.math.abs(difference.value))
        // More on the statement than in the books raises the account's own balance: an asset gains (debit), a liability owes more (credit).
        val raisesBalance = difference.value > 0
        val accountDebited = if (view.isLiability) !raisesBalance else raisesBalance
        val legs = if (accountDebited) {
            listOf(PostingLine(accountId, debit = amount), PostingLine(other, credit = amount))
        } else {
            listOf(PostingLine(other, debit = amount), PostingLine(accountId, credit = amount))
        }
        return ledger.postTransaction(date, reason.payee, legs, memo = note.trim().ifEmpty { null })
    }
}
