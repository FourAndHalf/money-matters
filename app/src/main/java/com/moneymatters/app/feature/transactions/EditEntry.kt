package com.moneymatters.app.feature.transactions

import androidx.compose.runtime.Immutable
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.SUSPENSE_ACCOUNT
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.ledger.TransactionTags
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.UnitPrice
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.feature.books.displayName
import com.moneymatters.app.feature.quickadd.EntryKind
import com.moneymatters.app.feature.quickadd.PAYMENT_KINDS
import com.moneymatters.app.feature.quickadd.automaticPayee
import com.moneymatters.app.feature.quickadd.mostUsedFirst
import com.moneymatters.app.feature.quickadd.namesItself
import com.moneymatters.app.ui.components.amountWhileTyping
import java.time.DateTimeException
import java.time.LocalDate

/** One side of an entry whose account can be swapped: where it is now, and everything it could be instead. */
@Immutable
data class EditSide(val account: AccountEntity, val choices: List<AccountEntity>)

/**
 * An entry being edited in place (Draft or Posted only; the ledger refuses the rest). The date, payee, note and tags can
 * always change. The amount can too when the entry is one amount moving between two accounts, which moves both legs
 * together so it stays balanced; a split or investment entry keeps its postings as they are. The accounts can change
 * ([to] and [from] are set) when both are everyday ones; see [editFormFor].
 */
@Immutable
data class EditEntryForm(
    val transactionId: String,
    val dateText: String,
    val payee: String,
    val note: String,
    val amountText: String,
    /** Each leg as "Dr State Bank of India", for an entry whose accounts are fixed. */
    val legs: List<String>,
    val amountEditable: Boolean,
    internal val original: List<PostingLine>,
    val tags: TransactionTags,
    val to: EditSide? = null,
    val from: EditSide? = null,
    val isDraft: Boolean = false,
) {
    val date: LocalDate? get() = try { LocalDate.parse(dateText.trim()) } catch (_: DateTimeException) { null }
    val amount: Paise? get() = amountWhileTyping(amountText).takeIf { it.value > 0 }

    /** What the entry comes to: the typed amount, or the sum of a split's debits. */
    val total: Paise get() = Paise(original.sumOf { it.debit?.value ?: 0L })

    /** What kind of entry its accounts make it, for asking the questions the way Quick Add does; null when they are fixed. */
    val kind: EntryKind? get() = if (to == null || from == null) null else kindOf(to.account, from.account)

    /** The first thing that has to be put right before saving; null when nothing does. */
    val missing: String? get() = when {
        amountEditable && amount == null -> "Enter an amount"
        payee.isBlank() -> "Add a name"
        date == null -> "Pick a date"
        to != null && to.account.id == from?.account?.id -> "Choose two different accounts"
        else -> null
    }
    val canSave: Boolean get() = missing == null

    fun withTo(id: String): EditEntryForm = to?.choices?.firstOrNull { it.id == id }?.let { renamed(copy(to = to.copy(account = it))) } ?: this

    fun withFrom(id: String): EditEntryForm = from?.choices?.firstOrNull { it.id == id }?.let { renamed(copy(from = from.copy(account = it))) } ?: this

    /** A transfer still called after its accounts ("HDFC Bank to Wallet") follows them when they change; a name someone typed stays. */
    private fun renamed(changed: EditEntryForm): EditEntryForm = if (payee == automaticName()) changed.copy(payee = changed.automaticName() ?: payee) else changed

    private fun automaticName(): String? = kind?.takeIf { it.namesItself }?.let { automaticPayee(it, from = from!!.account.displayName(), to = to!!.account.displayName()) }

    /** The postings to write: the originals, moved to the typed amount and the chosen accounts where those can change. */
    fun postings(): List<PostingLine> {
        val typed = amount?.takeIf { amountEditable } ?: return original
        return original.map {
            if (it.debit != null) it.copy(accountId = to?.account?.id ?: it.accountId, debit = typed)
            else it.copy(accountId = from?.account?.id ?: it.accountId, credit = typed)
        }
    }
}

private fun kindOf(to: AccountEntity, from: AccountEntity): EntryKind = when {
    to.isCategory && !from.isCategory -> EntryKind.Expense
    from.isCategory -> EntryKind.Income
    to.kind == AccountKind.CreditCard -> EntryKind.CardPayment
    else -> EntryKind.Transfer
}

/** Suspense stands in for a category that hasn't been chosen, whatever type it was made with. */
private val AccountEntity.isCategory get() = type == AccountType.Expense || type == AccountType.Income || name == SUSPENSE_ACCOUNT

/**
 * What [current] can be swapped for: a category for another of its type, a bank, cash or card for another of those. Null when
 * it has to stay, because something else keeps track of it (a loan, a deposit, a holding, an opening balance).
 */
private fun sideFor(current: AccountEntity, receiving: Boolean, snapshot: LedgerSnapshot): EditSide? {
    fun swaps(other: AccountEntity) = when {
        other.name == SUSPENSE_ACCOUNT -> false
        current.name == SUSPENSE_ACCOUNT -> other.type == if (receiving) AccountType.Expense else AccountType.Income
        current.isCategory -> other.type == current.type
        else -> other.kind in PAYMENT_KINDS
    }
    if (!current.isCategory && current.kind !in PAYMENT_KINDS) return null
    val choices = snapshot.accounts.filter { (!it.isArchived || it.id == current.id) && it.id !in snapshot.holdingAccountIds && swaps(it) }
    return EditSide(current, choices.mostUsedFirst(receiving, snapshot))
}

/** Plain rupees for a text field: `22658` or `22658.50`, no grouping, no symbol. */
internal fun Paise.plainRupees(): String {
    val whole = value / 100
    val paise = value % 100
    return if (paise == 0L) whole.toString() else "$whole.${paise.toString().padStart(2, '0')}".trimEnd('0')
}

/**
 * Builds the edit form for [transactionId] from the ledger, or null when it isn't there. Its accounts can change only when
 * it is a plain entry and both sides are categories or accounts you pay with.
 */
fun editFormFor(snapshot: LedgerSnapshot, transactionId: String): EditEntryForm? {
    val txn = snapshot.transactions.firstOrNull { it.id == transactionId } ?: return null
    val accounts = snapshot.accounts.associateBy { it.id }
    val postings = snapshot.postings.filter { it.transactionId == transactionId }.sortedBy { it.id }
    val lines = postings.map {
        PostingLine(
            accountId = it.accountId,
            debit = it.debitPaise?.let(::Paise), credit = it.creditPaise?.let(::Paise),
            units = it.units?.let(::Units), unitPrice = it.unitPrice?.let(::UnitPrice),
        )
    }
    val simple = lines.size == 2 && lines.all { it.units == null } &&
        lines.count { it.debit != null } == 1 && lines.count { it.credit != null } == 1 &&
        lines.first { it.debit != null }.debit == lines.first { it.credit != null }.credit
    fun side(receiving: Boolean) = lines.takeIf { simple }?.first { (it.debit != null) == receiving }
        ?.let { accounts[it.accountId] }?.let { sideFor(it, receiving, snapshot) }
    val to = side(receiving = true)
    val from = side(receiving = false)
    val accountsEditable = to != null && from != null
    return EditEntryForm(
        transactionId = txn.id,
        dateText = txn.date,
        payee = txn.payee,
        note = txn.memo.orEmpty(),
        amountText = if (simple) (lines[0].debit ?: lines[0].credit)!!.plainRupees() else "",
        legs = lines.map { (if (it.debit != null) "Dr " else "Cr ") + accounts[it.accountId]?.displayName().orEmpty() },
        amountEditable = simple,
        original = lines,
        tags = TransactionTags(txn.decision, txn.plan, txn.paymentMethod),
        to = to.takeIf { accountsEditable },
        from = from.takeIf { accountsEditable },
        isDraft = txn.status == TransactionStatus.Draft,
    )
}
