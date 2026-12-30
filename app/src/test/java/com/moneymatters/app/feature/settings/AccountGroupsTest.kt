package com.moneymatters.app.feature.settings

import com.moneymatters.app.core.invest.IN_TRANSIT
import com.moneymatters.app.core.invest.TDS_RECEIVABLE
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountGoal
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.CAPITAL_GAINS_ACCOUNT
import com.moneymatters.app.core.ledger.LiquidityTier
import com.moneymatters.app.core.reconcile.UNACCOUNTED
import com.moneymatters.app.feature.books.ACCOUNT_GROUP_ORDER
import com.moneymatters.app.feature.books.NOT_IN_NET_WORTH
import com.moneymatters.app.feature.books.displayName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountGroupsTest {
    private fun account(name: String, type: AccountType, kind: AccountKind? = null) = AccountEntity(name, name, type, kind = kind)

    private val everything = listOf(
        account("Wallet", AccountType.Asset, AccountKind.Cash), account("HDFC Bank", AccountType.Asset, AccountKind.Bank),
        account("Groww", AccountType.Asset, AccountKind.Broker), account("Town kuri", AccountType.Asset, AccountKind.Kuri),
        account("Regalia", AccountType.Liability, AccountKind.CreditCard), account("SBI FD", AccountType.Asset, AccountKind.FixedDeposit),
        account("Index fund", AccountType.Asset, AccountKind.Investment), account("Gold", AccountType.Asset),
        account("Car loan", AccountType.Liability, AccountKind.Loan), account("EPF", AccountType.Asset).copy(inNetWorth = false),
        account("Equity:Opening", AccountType.Equity), account(TDS_RECEIVABLE, AccountType.Asset), account(IN_TRANSIT, AccountType.Asset, AccountKind.Investment),
        account("Old bank", AccountType.Asset, AccountKind.Bank).copy(isArchived = true),
        account("Expenses:Groceries", AccountType.Expense), account("Expenses:Dining", AccountType.Expense), account(UNACCOUNTED, AccountType.Expense),
        account("Income:Salary", AccountType.Income), account(CAPITAL_GAINS_ACCOUNT, AccountType.Income),
        account("Expenses:Gym", AccountType.Expense).copy(isArchived = true),
    )

    private fun groups(side: EditorSide) = editorGroups(everything, setOf("Groceries", "Gym"), side)

    private fun titles(side: EditorSide) = groups(side).associate { g -> g.title to g.accounts.map { it.displayName() } }

    @Test fun `accounts follow the Accounts tab's groups and order`() {
        val groups = groups(EditorSide.Assets)
        assertEquals(ACCOUNT_GROUP_ORDER - setOf("Credit cards", "Loans") + KEPT_BY_APP + ARCHIVED, groups.map { it.title })
        assertEquals(listOf("HDFC Bank", "Wallet"), groups.first().accounts.map { it.name })
        assertEquals(setOf("Equity:Opening", TDS_RECEIVABLE, IN_TRANSIT), groups.single { it.title == KEPT_BY_APP }.accounts.map { it.name }.toSet())
        assertEquals(mapOf("Credit cards" to listOf("Regalia"), "Loans" to listOf("Car loan")), titles(EditorSide.Liabilities))
    }

    @Test fun `expenses split by what is essential, and income stands alone`() {
        assertEquals(
            mapOf(
                ESSENTIALS to listOf("Groceries"), EVERYTHING_ELSE to listOf("Dining"),
                KEPT_BY_APP to listOf("Unaccounted"), ARCHIVED to listOf("Gym"),
            ),
            titles(EditorSide.Expenses),
        )
        assertEquals(mapOf(INCOME to listOf("Capital Gains", "Salary")), titles(EditorSide.Income))
    }

    @Test fun `everything is in exactly one group, and only the look-up ones start folded`() {
        val all = EditorSide.entries.flatMap(::groups)
        assertEquals(everything.map { it.id }.sorted(), all.flatMap { it.accounts }.map { it.id }.sorted())
        assertEquals(setOf(KEPT_BY_APP, ARCHIVED), all.filter { it.folded }.map { it.title }.toSet())
    }

    @Test fun `empty groups aren't shown`() {
        assertEquals(listOf(INCOME), editorGroups(listOf(account("Income:Salary", AccountType.Income)), emptySet(), EditorSide.Income).map { it.title })
    }

    @Test fun `a note says only what the group doesn't`() {
        val bank = account("HDFC", AccountType.Asset, AccountKind.Bank)
        assertNull(bank.editorNote("Bank & cash"))
        assertEquals("Cash", account("Wallet", AccountType.Asset, AccountKind.Cash).editorNote("Bank & cash"))
        assertEquals("Bank account", bank.editorNote(NOT_IN_NET_WORTH))
        assertEquals("Liquidity: Locked · Emergency fund", bank.copy(liquidityTier = LiquidityTier.Locked, goal = AccountGoal.EmergencyFund).editorNote("Bank & cash"))
    }
}
