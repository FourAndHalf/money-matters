package com.moneymatters.app.feature.quickadd

import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.DecisionKind
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.PaymentMethod
import com.moneymatters.app.core.ledger.PlanKind
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.core.money.parseRupees
import com.moneymatters.app.ui.components.asTyped
import java.time.LocalDate

/**
 * What a Quick Add entry moves money between (plan.html → P04's "Types"). Every kind reduces to
 * the same two-leg rule confirmed in `OnboardingSaver`: debit increases Asset/Expense, credit
 * increases Liability/Income — so "to" is always the debited side, "from" the credited side.
 */
enum class EntryKind(val label: String, val toLabel: String, val fromLabel: String) {
    Expense("Expense", "Category", "Paid from"),
    Income("Income", "Received into", "Source"),
    Transfer("Transfer", "To account", "From account"),
    CardPayment("Card payment", "Card", "Paid from"),
    InvestBuy("Investment buy", "Holding", "Paid from"),
    InvestSell("Investment sell", "Received into", "Sold from"),
    Dividend("Dividend", "Received into", "Dividend source"),
}

/** How the page asks who the entry is with. */
val EntryKind.payeeLabel: String get() = when (this) {
    EntryKind.Expense -> "Paid to"
    EntryKind.Income, EntryKind.Dividend -> "Received from"
    EntryKind.Transfer, EntryKind.CardPayment -> "Name (optional)"
    EntryKind.InvestBuy, EntryKind.InvestSell -> "Name"
}

/** Moving your own money has no payee, so these name themselves from their accounts when nothing is typed. */
val EntryKind.namesItself: Boolean get() = this == EntryKind.Transfer || this == EntryKind.CardPayment

/** [form] with a name filled in where the kind doesn't need one typed: `HDFC Bank to Wallet`, `HDFC Regalia payment`. */
fun withAutomaticPayee(form: QuickAddForm, accountName: (String) -> String): QuickAddForm {
    if (form.payee.isNotBlank() || !form.kind.namesItself || form.splits.isNotEmpty()) return form
    val to = form.toAccountId ?: return form
    val from = form.fromAccountId ?: return form
    return form.copy(payee = automaticPayee(form.kind, from = accountName(from), to = accountName(to)))
}

/** What a [kind] that names itself is called. */
fun automaticPayee(kind: EntryKind, from: String, to: String): String = if (kind == EntryKind.CardPayment) "$to payment" else "$from to $to"

/** Which accounts the "to" (debited) side may pick from, archived accounts always excluded. */
fun EntryKind.matchesTo(account: AccountEntity): Boolean = when (this) {
    EntryKind.Expense -> account.type == AccountType.Expense
    EntryKind.Income, EntryKind.InvestSell, EntryKind.Dividend -> account.type == AccountType.Asset
    // A kuri is paid week by week on its own page, so it always knows which weeks are done.
    EntryKind.Transfer -> (account.type == AccountType.Asset || account.type == AccountType.Liability) && account.kind != AccountKind.Kuri
    EntryKind.CardPayment -> account.type == AccountType.Liability && account.kind == AccountKind.CreditCard
    EntryKind.InvestBuy -> account.type == AccountType.Asset && account.kind == AccountKind.Investment
}

// A broker account pays its own charges, so it can pay for an expense too.
internal val PAYMENT_KINDS = setOf(AccountKind.Bank, AccountKind.Cash, AccountKind.CreditCard, AccountKind.Broker)

/** Which accounts the "from" (credited) side may pick from, archived accounts always excluded. */
fun EntryKind.matchesFrom(account: AccountEntity): Boolean = when (this) {
    // What you pay with: a bank account, cash in hand, or (for an expense) a credit card. Loans, deposits and holdings aren't wallets.
    EntryKind.Expense -> account.kind in PAYMENT_KINDS
    EntryKind.CardPayment -> account.kind == AccountKind.Bank || account.kind == AccountKind.Cash
    EntryKind.InvestBuy -> account.kind == AccountKind.Bank || account.kind == AccountKind.Cash || account.kind == AccountKind.Broker
    EntryKind.Transfer -> account.type == AccountType.Asset || account.type == AccountType.Liability
    EntryKind.Income, EntryKind.Dividend -> account.type == AccountType.Income
    EntryKind.InvestSell -> account.type == AccountType.Asset && account.kind == AccountKind.Investment
}

/**
 * One row of the split/multi-posting editor (plan.html → "Split / multi-posting editor").
 * [debitText]/[creditText] are raw typed rupee text, parsed only when building postings —
 * the same pattern `NewAccountDraft.openingBalance` uses, so a field can show what was typed
 * even mid-edit without round-tripping through [Paise].
 */
data class SplitLine(val accountId: String? = null, val debitText: String = "", val creditText: String = "")

/**
 * The Quick Add form. A non-empty [splits] list replaces the simple two-leg [toAccountId]/
 * [fromAccountId] pair, for salary splits, EMIs and split bills.
 */
data class QuickAddForm(
    val kind: EntryKind = EntryKind.Expense,
    val date: LocalDate,
    val payee: String = "",
    val amount: Paise = Paise.Zero,
    val toAccountId: String? = null,
    val fromAccountId: String? = null,
    val paymentMethod: PaymentMethod? = null,
    val decision: DecisionKind? = null,
    val plan: PlanKind? = null,
    val note: String = "",
    val splits: List<SplitLine> = emptyList(),
) {
    companion object {
        fun empty(today: LocalDate) = QuickAddForm(date = today)
    }
}

/** The two-leg postings for [form], or the split editor's rows when it has any. Never validates balance. */
fun postingsFor(form: QuickAddForm): List<PostingLine> {
    if (form.splits.isNotEmpty()) {
        return form.splits.mapNotNull { line ->
            val accountId = line.accountId ?: return@mapNotNull null
            val debit = parseRupees(line.debitText)?.takeIf { it.value > 0 }
            val credit = parseRupees(line.creditText)?.takeIf { it.value > 0 }
            if (debit != null && credit == null) PostingLine(accountId, debit = debit)
            else if (credit != null && debit == null) PostingLine(accountId, credit = credit)
            else null
        }
    }
    val to = form.toAccountId ?: return emptyList()
    val from = form.fromAccountId ?: return emptyList()
    if (form.amount.value <= 0) return emptyList()
    return listOf(PostingLine(to, debit = form.amount), PostingLine(from, credit = form.amount))
}

/**
 * Whether there is anything to pick for this kind. Spending, income and transfers always show; the rest wait until an
 * account they need exists (a card to pay off, a holding kept by hand), so the row offers nothing that can't be finished.
 */
fun EntryKind.isUsable(accounts: List<AccountEntity>): Boolean = when (this) {
    EntryKind.Expense, EntryKind.Income, EntryKind.Transfer -> true
    else -> accounts.any { matchesTo(it) } && accounts.any { matchesFrom(it) }
}

/**
 * Fills the side of [form] that rarely changes with the account last used for the same kind of entry: what you pay with,
 * or where income lands. The other side is the point of the entry, so it is always asked. Never replaces a choice.
 */
fun withUsualAccount(form: QuickAddForm, snapshot: LedgerSnapshot, accounts: List<AccountEntity>): QuickAddForm {
    val receives = form.kind == EntryKind.Income
    if (form.kind != EntryKind.Expense && form.kind != EntryKind.CardPayment && !receives) return form
    if (form.splits.isNotEmpty() || (if (receives) form.toAccountId else form.fromAccountId) != null) return form
    val byId = accounts.associateBy { it.id }
    val postings = snapshot.postings.groupBy { it.transactionId }
    val last = snapshot.transactions.sortedByDescending { it.date }.firstNotNullOfOrNull { t ->
        val lines = postings[t.id].orEmpty()
        val to = lines.singleOrNull { it.debitPaise != null }?.let { byId[it.accountId] } ?: return@firstNotNullOfOrNull null
        val from = lines.singleOrNull { it.creditPaise != null }?.let { byId[it.accountId] } ?: return@firstNotNullOfOrNull null
        if (!form.kind.matchesTo(to) || !form.kind.matchesFrom(from)) null else if (receives) to else from
    } ?: return form
    return if (receives) form.copy(toAccountId = last.id) else form.copy(fromAccountId = last.id)
}

/**
 * The accounts one side of a [kind] entry can use, most used first, so the likely answer is one tap away. Accounts used
 * equally keep the order they came in.
 */
fun accountChoices(kind: EntryKind, receiving: Boolean, snapshot: LedgerSnapshot?, accounts: List<AccountEntity>): List<AccountEntity> =
    accounts.filter { if (receiving) kind.matchesTo(it) else kind.matchesFrom(it) }.mostUsedFirst(receiving, snapshot)

internal fun List<AccountEntity>.mostUsedFirst(receiving: Boolean, snapshot: LedgerSnapshot?): List<AccountEntity> {
    val uses = snapshot?.postings.orEmpty().filter { (it.debitPaise != null) == receiving }.groupingBy { it.accountId }.eachCount()
    return sortedByDescending { uses[it.id] ?: 0 }
}

/** The split editor's first lines: the entry as it stands, so only what differs needs typing. */
fun startingSplit(form: QuickAddForm): List<SplitLine> = listOf(
    SplitLine(form.toAccountId, debitText = form.amount.asTyped()),
    SplitLine(form.fromAccountId, creditText = form.amount.asTyped()),
)

/** The first thing [form] still needs before it can be saved, in the order the page asks for it; null when it is ready. */
fun missingFrom(form: QuickAddForm): String? = when {
    form.splits.isEmpty() && form.amount.value <= 0 -> "Enter an amount"
    form.payee.isBlank() && !(form.kind.namesItself && form.splits.isEmpty()) -> when (form.kind) {
        EntryKind.Expense -> "Add who you paid"
        EntryKind.Income, EntryKind.Dividend -> "Add who paid you"
        else -> "Add a name"
    }
    form.splits.isEmpty() && form.toAccountId == null -> "Choose: ${form.kind.toLabel.lowercase()}"
    form.splits.isEmpty() && form.fromAccountId == null -> "Choose: ${form.kind.fromLabel.lowercase()}"
    form.splits.isEmpty() && form.toAccountId == form.fromAccountId -> "Choose two different accounts"
    !isBalanced(postingsFor(form)) -> "Debits and credits must match"
    else -> null
}

/** What was just saved, for the confirmation: `Posted ₹250 · Swiggy`. */
fun savedMessage(form: QuickAddForm, asDraft: Boolean): String {
    val total = postingsFor(form).fold(Paise.Zero) { sum, p -> sum + (p.debit ?: Paise.Zero) }
    return "${if (asDraft) "Draft saved" else "Posted"} ${total.formatInr(showPaise = total.value % 100 != 0L)} · ${form.payee.trim()}"
}

/** The same for a draft posted from its edit form. */
fun postedMessage(amount: Paise, payee: String): String = "Posted ${amount.formatInr(showPaise = amount.value % 100 != 0L)} · ${payee.trim()}"

/** Live "✓ Balanced" check: at least two legs, every debit-paise equal to every credit-paise, and non-zero. */
fun isBalanced(postings: List<PostingLine>): Boolean {
    if (postings.size < 2) return false
    val debits = postings.fold(Paise.Zero) { acc, p -> acc + (p.debit ?: Paise.Zero) }
    val credits = postings.fold(Paise.Zero) { acc, p -> acc + (p.credit ?: Paise.Zero) }
    return debits == credits && debits.value > 0
}

/**
 * One payee's most recent entry, used both as "payee memory" (typing a known payee prefills the
 * rest of the form) and as a template (the same list, ranked by [useCount], shown before typing).
 */
data class PayeeMemory(
    val payee: String,
    val toAccountId: String?,
    val fromAccountId: String?,
    val paymentMethod: PaymentMethod?,
    val decision: DecisionKind?,
    val plan: PlanKind?,
    val useCount: Int,
)

/**
 * One [PayeeMemory] per distinct payee (case-insensitive), from that payee's most recent simple
 * (two-leg) transaction, ranked most-frequent first and filtered by [query] when it isn't blank.
 */
fun payeeSuggestions(snapshot: LedgerSnapshot, query: String = ""): List<PayeeMemory> {
    val postingsByTxn = snapshot.postings.groupBy { it.transactionId }
    val byPayee = snapshot.transactions.groupBy { it.payee.trim().lowercase() }
    val memories = byPayee.values.mapNotNull { transactions ->
        val latest = transactions.maxByOrNull { it.date } ?: return@mapNotNull null
        val postings = postingsByTxn[latest.id].orEmpty()
        if (postings.size != 2) return@mapNotNull null
        val debitLeg = postings.firstOrNull { it.debitPaise != null } ?: return@mapNotNull null
        val creditLeg = postings.firstOrNull { it.creditPaise != null } ?: return@mapNotNull null
        PayeeMemory(
            payee = latest.payee,
            toAccountId = debitLeg.accountId,
            fromAccountId = creditLeg.accountId,
            paymentMethod = latest.paymentMethod,
            decision = latest.decision,
            plan = latest.plan,
            useCount = transactions.size,
        )
    }
    val filtered = if (query.isBlank()) memories else memories.filter { it.payee.contains(query, ignoreCase = true) }
    return filtered.sortedWith(compareByDescending<PayeeMemory> { it.useCount }.thenBy { it.payee.lowercase() })
}
