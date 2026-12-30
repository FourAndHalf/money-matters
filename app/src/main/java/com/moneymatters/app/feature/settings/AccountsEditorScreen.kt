package com.moneymatters.app.feature.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountGoal
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.budget.effectiveCountsAs
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.CountsAs
import com.moneymatters.app.core.ledger.PLAIN_KINDS
import com.moneymatters.app.core.ledger.LiquidityTier
import com.moneymatters.app.core.ledger.effectiveTier
import com.moneymatters.app.core.ledger.label
import com.moneymatters.app.core.ledger.moneyMap
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.feature.books.displayName
import com.moneymatters.app.ui.components.AnimatedRows
import com.moneymatters.app.ui.components.CollapsibleBody
import com.moneymatters.app.ui.components.CollapsibleModuleHeader
import com.moneymatters.app.ui.components.ConfirmDialog
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.FormField
import com.moneymatters.app.ui.components.KeyValueRow
import com.moneymatters.app.ui.components.ListRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.RowDivider
import com.moneymatters.app.ui.components.SegmentedControl
import com.moneymatters.app.ui.components.Toggle
import com.moneymatters.app.ui.components.UnfoldWith
import com.moneymatters.app.ui.components.rememberSlideAcross
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyTheme

/**
 * Accounts and categories (plan.html → P21), in two views because they answer different questions, each with two sides. A side is grouped by
 * [editorGroups]; a row opens in place to show everything that can be done to it.
 */
@Composable
fun AccountsEditorScreen(viewModel: SettingsViewModel, onBack: () -> Unit, onAddAccount: (AccountKind) -> Unit) {
    val snapshot by viewModel.snapshot.collectAsState()
    val essentials = viewModel.profileForm.essentialCategories
    var view by rememberSaveable { mutableStateOf(EditorView.Accounts) }
    // Each view remembers the side it was left on.
    var accountSide by rememberSaveable { mutableStateOf(EditorSide.Assets) }
    var categorySide by rememberSaveable { mutableStateOf(EditorSide.Expenses) }
    val side = if (view == EditorView.Accounts) accountSide else categorySide
    var adding by rememberSaveable(side) { mutableStateOf(false) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    // Folded sections someone has opened.
    var unfolded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var deleting by remember { mutableStateOf<AccountEntity?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val lists = EditorSide.entries.map { rememberLazyListState() }
    val slideAcross = rememberSlideAcross()

    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    deleting?.let { account ->
        ConfirmDialog(
            title = "Delete ${account.displayName()}?",
            text = "For ${if (account.editorSide.view == EditorView.Accounts) "an account" else "a category"} added by mistake. Its opening balance entry goes with it, and this can't be undone.",
            confirmLabel = "Delete",
            onConfirm = { viewModel.deleteAccount(account.id) { deleteError = it } },
            onDismiss = { deleting = null },
        )
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(top = status.calculateTopPadding())) {
            DetailTopBar(title = "Accounts & categories", onBack = onBack)
            SegmentedControl(
                EditorView.entries, view, { view = it; openId = null; deleteError = null }, { it.name },
                modifier = Modifier.padding(horizontal = margin, vertical = MoneyTheme.spacing.sm),
            )
            AnimatedContent(view, transitionSpec = { slideAcross(targetState > initialState) }, label = "sides") { shownView ->
                SegmentedControl(
                    EditorSide.entries.filter { it.view == shownView }, if (shownView == EditorView.Accounts) accountSide else categorySide,
                    { if (shownView == EditorView.Accounts) accountSide = it else categorySide = it; openId = null; deleteError = null }, { it.name },
                    modifier = Modifier.padding(start = margin, end = margin, bottom = MoneyTheme.spacing.sm),
                )
            }
        }
        // One list per side, so each keeps its place and the toggle can slide from one to the next.
        AnimatedContent(side, Modifier.weight(1f), transitionSpec = { slideAcross(targetState > initialState) }, label = "sideList") { shownSide ->
            val groups = remember(snapshot, essentials, shownSide) { editorGroups(snapshot?.accounts.orEmpty(), essentials, shownSide) }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = lists[shownSide.ordinal],
                contentPadding = PaddingValues(start = margin, top = MoneyTheme.spacing.sm, end = margin, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
            ) {
                item("add") {
                    Column {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (shownSide == EditorSide.Assets) Pill("+ Bank, cash or broker", { onAddAccount(AccountKind.Bank) })
                            if (shownSide == EditorSide.Liabilities) Pill("+ Card or loan", { onAddAccount(AccountKind.CreditCard) })
                            else Pill(if (adding) "Cancel" else if (shownSide == EditorSide.Assets) "+ Other asset" else "+ Add category", { adding = !adding })
                        }
                        CollapsibleBody(adding && shownSide == side) {
                            AddForm(shownSide, viewModel, onAdded = { adding = false }, modifier = Modifier.padding(top = MoneyTheme.spacing.gutter))
                        }
                    }
                }
                // One item, not one each: a group that grows pushes the next ones along with it, with nothing to catch up.
                item("groups") {
                    AnimatedRows(groups, key = { it.title }, tint = false) { group, more ->
                        val open = !group.folded || group.title in unfolded
                        Module(if (more) Modifier.padding(bottom = MoneyTheme.spacing.gutter) else Modifier) {
                            if (group.folded) {
                                CollapsibleModuleHeader(
                                    group.title, expanded = open, subtitle = "${group.accounts.size}",
                                    onToggle = { unfolded = if (open) unfolded - group.title else unfolded + group.title },
                                )
                            } else {
                                ModuleHeader(group.title, subtitle = group.hint)
                            }
                            CollapsibleBody(open) {
                                AnimatedRows(group.accounts, key = { it.id }) { account, divider ->
                                    AccountRow(
                                        account, group.title,
                                        isEssential = account.displayName() in essentials,
                                        viewModel = viewModel,
                                        divider = divider,
                                        isOpen = openId == account.id,
                                        error = deleteError.takeIf { openId == account.id },
                                        onToggle = { deleteError = null; openId = if (openId == account.id) null else account.id },
                                        onDelete = { deleteError = null; deleting = account },
                                    )
                                }
                            }
                        }
                    }
                }
                if (shownSide == EditorSide.Assets) snapshot?.let { snap ->
                    item("sits") { MoneySitsModule(moneyMap(snap)) }
                }
            }
        }
    }
}

/** A category, or an asset that isn't a bank, cash, card or loan (those need more than a name: see AddAccountScreen). */
@Composable
private fun AddForm(side: EditorSide, viewModel: SettingsViewModel, onAdded: () -> Unit, modifier: Modifier = Modifier) {
    var name by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val isCategory = side.view == EditorView.Categories
    val isIncome = side == EditorSide.Income
    fun add() {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) { error = "Give it a name"; return }
        val (fullName, type) = when {
            !isCategory -> trimmed to AccountType.Asset
            isIncome -> "Income:$trimmed" to AccountType.Income
            else -> "Expenses:$trimmed" to AccountType.Expense
        }
        viewModel.addAccount(fullName, type) { problem -> if (problem == null) { name = ""; onAdded() } else error = problem }
    }
    Module(modifier) {
        FormField(
            "Name", name, onValueChange = { name = it; error = null }, error = error, onDone = ::add, testTag = "new-name",
            placeholder = if (!isCategory) "e.g. Gold" else if (isIncome) "e.g. Freelance" else "e.g. Groceries",
        )
        if (!isCategory) Text(
            "Something you own that isn't a bank account, like gold or EPF. Add deposits, stocks and funds on the Invest tab.",
            style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 8.dp),
        )
        Pill("Add", ::add, style = PillStyle.Primary, modifier = Modifier.padding(top = 12.dp))
    }
}

/** One account or category. Closed it is just its name; open it shows everything that can be changed. */
@Composable
private fun AccountRow(
    account: AccountEntity,
    group: String,
    isEssential: Boolean,
    viewModel: SettingsViewModel,
    divider: Boolean,
    isOpen: Boolean,
    error: String?,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    val name = account.displayName()
    val rotation by animateFloatAsState(if (isOpen) 180f else 0f, if (MoneyTheme.reducedMotion) snap() else MoneyTheme.motion.snappy, label = "rowChevron")
    Column {
        ListRow(
            title = name,
            subtitle = account.editorNote(group),
            divider = false,
            modifier = Modifier.clickable(role = Role.Button, onClickLabel = if (isOpen) "Close $name" else "Edit $name", onClick = onToggle),
            trailing = { Icon(MoneyIcons.ChevronDown, null, tint = MoneyTheme.colors.muted, modifier = Modifier.size(16.dp).rotate(rotation)) },
        )
        CollapsibleBody(isOpen) {
            Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val isKept = account.keptFor() != null
                if (!account.isArchived) {
                    if (account.type == AccountType.Expense && !isKept) {
                        SwitchRow("Essential", isEssential) { viewModel.toggleEssential(name) }
                        RenameField(account, viewModel)
                    }
                    if (account.type == AccountType.Asset) AssetOptions(account, viewModel, isKept)
                }
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(
                            if (account.isArchived) "Unarchive" else "Archive",
                            onClick = { if (account.isArchived) viewModel.unarchiveAccount(account.id) else viewModel.archiveAccount(account.id) },
                        )
                        if (account.type != AccountType.Equity) Pill("Delete", onClick = onDelete, style = PillStyle.Destructive)
                    }
                    UnfoldWith(error) { Text(it, style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.negative, modifier = Modifier.padding(top = 10.dp)) }
                }
            }
        }
        if (divider) RowDivider()
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MoneyTheme.type.bodyMd, color = MoneyTheme.colors.ink)
        Toggle(checked, onCheckedChange = { onChange() })
    }
}

/** Renames a category in place; the essential flag and past entries stay with it. Save shows once there is something to save. */
@Composable
private fun RenameField(account: AccountEntity, viewModel: SettingsViewModel) {
    var name by rememberSaveable(account.id, account.name) { mutableStateOf(account.displayName()) }
    var error by remember { mutableStateOf<String?>(null) }
    fun save() = viewModel.renameCategory(account, name) { error = it }
    Column {
        FormField("Name", name, onValueChange = { name = it; error = null }, error = error, onDone = ::save, testTag = "rename-field")
        CollapsibleBody(name.trim() != account.displayName()) {
            Pill("Save name", ::save, style = PillStyle.Primary, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/** What kind of asset it is (when nobody said), whether it counts, how liquid it is and which goal it counts towards. */
@Composable
private fun AssetOptions(account: AccountEntity, viewModel: SettingsViewModel, isKept: Boolean) {
    if (!isKept && (account.kind == null || account.kind in PLAIN_KINDS)) {
        Options(
            if (account.kind == null) "Do you pay from it?" else "What it is",
            if (account.kind == null) "Then say what it is, and Quick Add offers it." else "A broker account holds money waiting to be invested. It has no card, and what you move there counts as savings, past transfers too.",
        ) {
            Choice("Bank account", account.kind == AccountKind.Bank) { viewModel.setKind(account.id, AccountKind.Bank) }
            Choice("Cash", account.kind == AccountKind.Cash) { viewModel.setKind(account.id, AccountKind.Cash) }
            Choice("Broker account", account.kind == AccountKind.Broker) { viewModel.setKind(account.id, AccountKind.Broker) }
        }
    }
    if (!isKept) Options("Money moved here counts as", "Automatic is ${effectiveCountsAs(account.copy(countsAs = null)).label().lowercase()} for this account. This is for your four numbers only.") {
        Choice("Automatic", account.countsAs == null) { viewModel.setCountsAs(account.id, null) }
        CountsAs.entries.forEach { r -> Choice(r.label(), account.countsAs == r) { viewModel.setCountsAs(account.id, r) } }
    }
    SwitchRow("Count in net worth", account.inNetWorth) { viewModel.setInNetWorth(account.id, !account.inNetWorth) }
    Options(
        "Liquidity",
        "Automatic is ${effectiveTier(account.copy(liquidityTier = null))?.label()} for this kind of account. Cash is spendable now, Deposits can be broken, Markets can be sold, Locked can't be reached soon (like EPF).",
    ) {
        Choice("Automatic", account.liquidityTier == null) { viewModel.setLiquidityTier(account.id, null) }
        LiquidityTier.entries.forEach { t -> Choice(t.label(), account.liquidityTier == t) { viewModel.setLiquidityTier(account.id, t) } }
    }
    Options("Counts towards") {
        Choice("No goal", account.goal == null) { viewModel.setGoal(account.id, null) }
        AccountGoal.entries.forEach { g -> Choice(g.label(), account.goal == g) { viewModel.setGoal(account.id, g) } }
    }
}

private fun CountsAs.label() = when (this) {
    CountsAs.Everyday -> "Everyday money"
    CountsAs.Savings -> "Savings"
    CountsAs.Investments -> "Investments"
}

@Composable
private fun Options(label: String, help: String? = null, choices: @Composable () -> Unit) {
    Column {
        Text(label, style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { choices() }
        if (help != null) Text(help, style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onSelect: () -> Unit) =
    Pill(label, onSelect, modifier = Modifier.semantics { this.selected = selected }, style = if (selected) PillStyle.Primary else PillStyle.Secondary)

/** Your assets by how liquid they are and by goal, at book value. */
@Composable
internal fun MoneySitsModule(map: com.moneymatters.app.core.ledger.MoneyMap) {
    Module {
        ModuleHeader("Where your money sits", subtitle = "At book value")
        LiquidityTier.entries.forEachIndexed { i, t -> KeyValueRow(t.label(), (map.byTier[t] ?: com.moneymatters.app.core.money.Paise.Zero).formatInr(), divider = i < LiquidityTier.entries.lastIndex) }
        Text("Towards goals", style = MoneyTheme.type.labelUppercase, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 14.dp))
        AccountGoal.entries.forEach { g -> KeyValueRow(g.label(), (map.byGoal[g] ?: com.moneymatters.app.core.money.Paise.Zero).formatInr()) }
        KeyValueRow("Not counted towards a goal", map.unassigned.formatInr(), divider = false)
    }
}
