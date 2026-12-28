package com.moneymatters.app.feature.settings

import androidx.compose.runtime.Immutable
import com.moneymatters.app.core.invest.IN_TRANSIT
import com.moneymatters.app.core.invest.TDS_RECEIVABLE
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.SUSPENSE_ACCOUNT
import com.moneymatters.app.core.ledger.label
import com.moneymatters.app.core.reconcile.UNACCOUNTED
import com.moneymatters.app.feature.books.ACCOUNT_GROUP_ORDER
import com.moneymatters.app.feature.books.NOT_IN_NET_WORTH
import com.moneymatters.app.feature.books.displayName
import com.moneymatters.app.feature.books.groupTitle
import com.moneymatters.app.feature.books.label

/** The two questions the editor answers: where money sits, and what it is spent on or earned from. */
enum class EditorView { Accounts, Categories }

/** The two halves of each [view], shown one at a time. */
enum class EditorSide(val view: EditorView) {
    Assets(EditorView.Accounts), Liabilities(EditorView.Accounts), Expenses(EditorView.Categories), Income(EditorView.Categories)
}

/** One section of the editor. A [folded] one starts closed: it is there to look up, not to work through. */
@Immutable
data class EditorGroup(val title: String, val accounts: List<AccountEntity>, val hint: String? = null, val folded: Boolean = false)

internal const val ESSENTIALS = "Essentials"
internal const val EVERYTHING_ELSE = "Everything else"
internal const val INCOME = "Income"
internal const val KEPT_BY_APP = "Kept by the app"
internal const val ARCHIVED = "Archived"

/** Why the app made this account and what it holds there, or null for one of your own. */
internal fun AccountEntity.keptFor(): String? = when {
    type == AccountType.Equity -> "What you had when you started"
    name == TDS_RECEIVABLE -> "Tax already deducted, to claim back"
    name == IN_TRANSIT -> "Paid for a fund, units not allotted yet"
    name == UNACCOUNTED -> "Gaps found while reconciling"
    name == SUSPENSE_ACCOUNT -> "Entries waiting for a category"
    else -> null
}

/** Opening balances are neither owned nor owed; they sit with the assets they explain. */
internal val AccountEntity.editorSide: EditorSide
    get() = when (type) {
        AccountType.Asset, AccountType.Equity -> EditorSide.Assets
        AccountType.Liability -> EditorSide.Liabilities
        AccountType.Expense -> EditorSide.Expenses
        AccountType.Income -> EditorSide.Income
    }

/**
 * The editor's sections for one [side], each account in exactly one of them. Accounts use the Accounts tab's groups, in its
 * order; expenses split by what the essential mark means. What the app keeps, then what is archived, come last.
 */
internal fun editorGroups(accounts: List<AccountEntity>, essentials: Set<String>, side: EditorSide): List<EditorGroup> {
    val sorted = accounts.filter { it.editorSide == side }.sortedBy { it.displayName().lowercase() }
    val (archived, active) = sorted.partition { it.isArchived }
    val (kept, own) = active.partition { it.keptFor() != null }
    val main = when (side) {
        EditorSide.Assets, EditorSide.Liabilities -> own.groupBy { it.groupTitle() }.let { byTitle ->
            ACCOUNT_GROUP_ORDER.mapNotNull { title ->
                byTitle[title]?.let { EditorGroup(title, it, hint = if (title == NOT_IN_NET_WORTH) "Tracked, but never added to your totals" else null) }
            }
        }
        EditorSide.Expenses -> {
            val (essential, other) = own.partition { it.displayName() in essentials }
            listOf(EditorGroup(ESSENTIALS, essential, "Spending you couldn't skip"), EditorGroup(EVERYTHING_ELSE, other, "Spending you could cut back"))
        }
        EditorSide.Income -> listOf(EditorGroup(INCOME, own))
    }
    return (main + EditorGroup(KEPT_BY_APP, kept, folded = true) + EditorGroup(ARCHIVED, archived, folded = true)).filter { it.accounts.isNotEmpty() }
}

/** What the row's section doesn't already say about it, or null when that is nothing. */
internal fun AccountEntity.editorNote(group: String): String? = keptFor()?.takeIf { group == KEPT_BY_APP } ?: listOfNotNull(
    when (group) {
        "Bank & cash" -> "Cash".takeIf { kind == AccountKind.Cash }
        NOT_IN_NET_WORTH -> kind?.label()
        ARCHIVED -> kind?.label()
        else -> null
    },
    liquidityTier?.let { "Liquidity: ${it.label()}" },
    goal?.label(),
).joinToString(" · ").ifEmpty { null }
