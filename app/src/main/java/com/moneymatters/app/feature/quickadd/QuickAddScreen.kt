package com.moneymatters.app.feature.quickadd

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.TransactionTags
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.feature.books.displayName
import com.moneymatters.app.feature.books.label
import com.moneymatters.app.ui.components.AmountField
import com.moneymatters.app.ui.components.AnimatedRows
import com.moneymatters.app.ui.components.CollapsibleBody
import com.moneymatters.app.ui.components.CollapsibleModuleHeader
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.FormField
import com.moneymatters.app.ui.components.InnerPanel
import com.moneymatters.app.ui.components.ListRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.MoneyText
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.PostingLineRow
import com.moneymatters.app.ui.components.RowDivider
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.components.UnfoldWith
import com.moneymatters.app.ui.components.amountWhileTyping
import com.moneymatters.app.ui.components.asTyped
import com.moneymatters.app.ui.components.clipHeight
import com.moneymatters.app.ui.components.popIn
import com.moneymatters.app.ui.components.rememberMoneyHaptics
import com.moneymatters.app.ui.components.rememberSettled
import com.moneymatters.app.ui.components.rememberSlideAcross
import com.moneymatters.app.ui.components.shakeOn
import com.moneymatters.app.ui.theme.MoneyTheme
import kotlinx.coroutines.delay

/**
 * Quick Add (P04), read top to bottom the way you would say it: how much, who to, for what, from where, when. Everything
 * likely is one tap; the rest (note, tags, split, journal) stays folded until wanted. Opened full-screen from the + button.
 */
@Composable
fun QuickAddScreen(
    viewModel: QuickAddViewModel,
    prefs: QuickAddPrefs,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onSaved: (message: String) -> Unit = {},
) {
    val snapshot by viewModel.snapshot.collectAsState()
    val form = viewModel.form
    fun update(block: (QuickAddForm) -> QuickAddForm) {
        viewModel.form = block(viewModel.form)
    }

    // Stock holdings are traded from the Invest tab, which records units and lots; Quick Add would leave them out of step.
    val accounts = snapshot?.accounts.orEmpty().filterNot { it.isArchived || it.id in snapshot?.holdingAccountIds.orEmpty() }
    val accountsById = accounts.associateBy(AccountEntity::id)
    fun accountLabel(id: String?) = id?.let { accountsById[it]?.displayName() } ?: "Choose"

    var amountText by rememberSaveable { mutableStateOf(form.amount.asTyped()) }
    val amountFocus = remember { FocusRequester() }
    val payeeFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val splitMode = form.splits.isNotEmpty()
    val lines = remember { SplitLineIds() }
    val slideAcross = rememberSlideAcross()
    var splitPicker by remember { mutableStateOf<Int?>(null) }
    var showJournal by rememberSaveable(form.kind) { mutableStateOf(prefs.shouldAutoShowPreview(form.kind)) }
    // How many times Save was tapped before the form was ready.
    var refusals by remember { mutableIntStateOf(0) }

    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    val haptics = rememberMoneyHaptics()

    // The page opens ready to type, once it has finished growing in. Coming back to it (a rotation) leaves the keyboard alone.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (opened) return@LaunchedEffect
        opened = true
        viewModel.start()
        if (viewModel.form.amount.value == 0L && viewModel.form.splits.isEmpty()) {
            if (!reducedMotion) delay(OPENING_MILLIS)
            amountFocus.requestFocus()
            keyboard?.show()
        }
    }
    LaunchedEffect(snapshot != null, form.kind) {
        snapshot?.let { ledger -> update { withUsualAccount(it, ledger, accounts) } }
    }

    // Only payees this kind of entry could be with: an expense never suggests your employer.
    val memories = remember(snapshot, form.kind, form.payee) {
        snapshot?.let { payeeSuggestions(it, form.payee) }.orEmpty().filter { memory ->
            val to = accountsById[memory.toAccountId]
            val from = accountsById[memory.fromAccountId]
            to != null && from != null && form.kind.matchesTo(to) && form.kind.matchesFrom(from)
        }
    }
    val picked = memories.any { it.payee.equals(form.payee.trim(), ignoreCase = true) && it.toAccountId == form.toAccountId }
    fun use(memory: PayeeMemory) = update {
        it.copy(
            payee = memory.payee,
            toAccountId = memory.toAccountId ?: it.toAccountId,
            fromAccountId = memory.fromAccountId ?: it.fromAccountId,
            paymentMethod = memory.paymentMethod ?: it.paymentMethod,
            decision = memory.decision ?: it.decision,
            plan = memory.plan ?: it.plan,
        )
    }

    val postings = postingsFor(form)
    val balanced = isBalanced(postings)
    val missing = missingFrom(form)
    val canSave = missing == null && !viewModel.isSaving
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()

    fun save(asDraft: Boolean) {
        if (missing != null) {
            haptics.warning()
            refusals++
            // Goes to what is missing, rather than only naming it.
            if (!splitMode) when {
                form.amount.value <= 0 -> amountFocus.requestFocus()
                form.payee.isBlank() && missing.startsWith("Add") -> payeeFocus.requestFocus()
                else -> focusManager.clearFocus()
            }
            return
        }
        update { withAutomaticPayee(it, ::accountLabel) }
        // Read before saving: closing the page clears the form.
        val message = savedMessage(viewModel.form, asDraft)
        viewModel.save(asDraft) { haptics.confirm(); prefs.recordSave(form.kind); onSaved(message); onClose() }
    }

    // imePadding: the app draws edge to edge, so without it the keyboard would cover the buttons.
    Column(modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(top = status.calculateTopPadding())) {
            DetailTopBar(title = "Quick add", onBack = onClose)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = margin, vertical = MoneyTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
        ) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EntryKind.entries.filter { it == form.kind || it.isUsable(accounts) }.forEach { kind ->
                    Pill(
                        kind.label,
                        onClick = { if (kind != form.kind) update { it.copy(kind = kind, toAccountId = null, fromAccountId = null, splits = emptyList()) } },
                        style = if (kind == form.kind) PillStyle.Primary else PillStyle.Secondary,
                        height = 34.dp,
                    )
                }
            }
            Module {
                AnimatedContent(splitMode, Modifier.clipHeight(), transitionSpec = { slideAcross(targetState) }, label = "amountOrTotal") { splitting ->
                    Column(Modifier.fillMaxWidth()) {
                        if (splitting) {
                            // A split's lines are the amount, so here it only adds them up.
                            Text("Total", style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted)
                            val total = postings.fold(Paise.Zero) { sum, p -> sum + (p.debit ?: Paise.Zero) }
                            MoneyText(total, style = MoneyTheme.type.metricHero, showPaise = total.value % 100 != 0L, compact = false, modifier = Modifier.padding(top = 6.dp))
                        } else {
                            fun type(text: String) {
                                amountText = text
                                update { it.copy(amount = amountWhileTyping(text)) }
                            }
                            AmountField(
                                amountText,
                                onTextChange = ::type,
                                focusRequester = amountFocus,
                                onNext = { if (form.kind.namesItself) focusManager.clearFocus() else payeeFocus.requestFocus() },
                            )
                        }
                    }
                }
            }
            // In a column of their own, so what unfolds under a module brings its gap along with it.
            Column {
                Module {
                    val payee: @Composable (EntryKind, Modifier) -> Unit = { kind, modifier ->
                        PayeeChoice(
                            form.copy(kind = kind),
                            memories = if (picked) emptyList() else memories.take(CHOICES_SHOWN),
                            focusRequester = payeeFocus,
                            onChange = { update { f -> f.copy(payee = it) } },
                            onPick = { use(it); focusManager.clearFocus() },
                            onDone = {
                                // A known payee typed out in full fills in the rest, the same as picking it.
                                memories.firstOrNull { it.payee.equals(form.payee.trim(), ignoreCase = true) }?.takeIf { form.toAccountId == null }?.let(::use)
                                focusManager.clearFocus()
                            },
                            modifier = modifier,
                        )
                    }
                    val to: @Composable (EntryKind, Modifier) -> Unit = { kind, modifier ->
                        AnimatedContent(kind, modifier.clipHeight(), transitionSpec = { slideAcross(targetState > initialState) }, label = "to") { shown ->
                            AccountChoice(
                                shown.toLabel,
                                remember(snapshot, shown) { accountChoices(shown, receiving = true, snapshot, accounts) },
                                form.toAccountId,
                            ) { id -> focusManager.clearFocus(); update { it.copy(toAccountId = id) } }
                        }
                    }
                    val from: @Composable (EntryKind, Modifier) -> Unit = { kind, modifier ->
                        AnimatedContent(kind, modifier.clipHeight(), transitionSpec = { slideAcross(targetState > initialState) }, label = "from") { shown ->
                            AccountChoice(
                                shown.fromLabel,
                                remember(snapshot, shown) { accountChoices(shown, receiving = false, snapshot, accounts) },
                                form.fromAccountId,
                            ) { id -> focusManager.clearFocus(); update { it.copy(fromAccountId = id) } }
                        }
                    }
                    // Asked in the order you would say it: "Swiggy, dining, from the card", but "from the bank to the wallet".
                    // Only a new order moves the questions; otherwise the payee stays put, still being typed, and just the pills change.
                    AnimatedContent(
                        form.kind to splitMode,
                        Modifier.clipHeight(),
                        contentKey = { (kind, splitting) -> splitting to kind.namesItself },
                        transitionSpec = { slideAcross(targetState.first >= initialState.first) },
                        label = "questions",
                    ) { (kind, splitting) ->
                        val questions = when {
                            splitting -> listOf(payee)
                            kind.namesItself -> listOf(from, to, payee)
                            else -> listOf(payee, to, from)
                        }
                        Column { questions.forEachIndexed { i, question -> question(kind, Modifier.padding(top = if (i == 0) 0.dp else 18.dp)) } }
                    }
                    WhenChoice(form.date, viewModel.currentDate) { date -> update { it.copy(date = date) } }
                }
                UnfoldWith(form.splits.takeIf { it.isNotEmpty() }) { splits ->
                    Module(Modifier.padding(top = MoneyTheme.spacing.gutter)) {
                        ModuleHeader(
                            "Split",
                            subtitle = "Each line is one side of the entry",
                            action = { StatusBadge(if (balanced) "✓ Balanced" else "Not balanced yet", if (balanced) Tone.Positive else Tone.Negative) },
                        )
                        InnerPanel {
                            lines.matchTo(splits.size)
                            AnimatedRows(splits.zip(lines.ids), key = { it.second }) { (line, id), divider ->
                                // -1 for a line on its way out, which no longer changes anything.
                                val index = lines.ids.indexOf(id)
                                Column {
                                    Column(Modifier.padding(vertical = 6.dp)) {
                                        ListRow(
                                            title = accountLabel(line.accountId),
                                            subtitle = "Account or category",
                                            divider = false,
                                            modifier = Modifier.clickable(role = Role.Button) { splitPicker = if (splitPicker == index) null else index },
                                        )
                                        CollapsibleBody(splitPicker == index) {
                                            AccountPicker(accounts, Modifier.padding(bottom = 10.dp)) { account ->
                                                update { f -> f.copy(splits = f.splits.replaceAt(index) { it.copy(accountId = account.id) }) }
                                                splitPicker = null
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                                            FormField("Dr", line.debitText, onValueChange = { text -> update { f -> f.copy(splits = f.splits.replaceAt(index) { it.copy(debitText = text, creditText = "") }) } }, keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
                                            FormField("Cr", line.creditText, onValueChange = { text -> update { f -> f.copy(splits = f.splits.replaceAt(index) { it.copy(creditText = text, debitText = "") }) } }, keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
                                            if (splits.size > 2) {
                                                Pill("✕", onClick = { if (index >= 0) { splitPicker = null; lines.removeAt(index); update { f -> f.copy(splits = f.splits.filterIndexed { i, _ -> i != index }) } } }, height = 52.dp)
                                            }
                                        }
                                    }
                                    if (divider) RowDivider()
                                }
                            }
                        }
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill("+ Add line", onClick = { update { it.copy(splits = it.splits + SplitLine()) } })
                            Pill("Remove split", onClick = { splitPicker = null; update { it.copy(splits = emptyList()) } })
                        }
                    }
                }
            }
            Column {
                DetailsModule(
                    form.note, { update { f -> f.copy(note = it) } },
                    TransactionTags(form.decision, form.plan, form.paymentMethod),
                    { tags -> update { it.copy(decision = tags.decision, plan = tags.plan, paymentMethod = tags.paymentMethod) } },
                    isExpense = form.kind == EntryKind.Expense,
                    whenEmpty = "Note, tags, split",
                ) {
                    CollapsibleBody(!splitMode) {
                        Pill("Split across accounts", onClick = { focusManager.clearFocus(); update { it.copy(splits = startingSplit(it)) } }, modifier = Modifier.padding(top = 16.dp), height = 34.dp)
                    }
                }
                // Nothing to preview until the entry has both its sides; a split shows its own.
                UnfoldWith(postings.takeIf { balanced && !splitMode }) { postings ->
                    Module(Modifier.padding(top = MoneyTheme.spacing.gutter)) {
                        CollapsibleModuleHeader("Journal", expanded = showJournal, onToggle = { showJournal = !showJournal }, subtitle = "How it goes into your books")
                        CollapsibleBody(showJournal) {
                            InnerPanel {
                                postings.forEachIndexed { i, posting ->
                                    PostingLineRow(accountLabel(posting.accountId), posting.debit, posting.credit, Modifier.padding(vertical = 5.dp))
                                    if (i < postings.lastIndex) RowDivider(Modifier.padding(vertical = 2.dp))
                                }
                            }
                        }
                    }
                }
                CollapsibleBody(viewModel.saveFailed) {
                    Text("Couldn't save. Try again.", color = MoneyTheme.colors.negative, style = MoneyTheme.type.bodySm, modifier = Modifier.padding(top = MoneyTheme.spacing.gutter))
                }
            }
        }
        MissingHint(missing.takeIf { refusals > 0 })
        Row(
            Modifier.fillMaxWidth().padding(horizontal = margin, vertical = 14.dp).shakeOn(refusals),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val readiness by animateFloatAsState(if (canSave) 1f else 0.4f, if (reducedMotion) snap() else motion.fluid, label = "canSave")
            Pill("Save as draft", onClick = { save(asDraft = true) }, modifier = Modifier.weight(1f).alpha(readiness), height = 48.dp)
            Pill("Post", onClick = { save(asDraft = false) }, style = PillStyle.Primary, modifier = Modifier.weight(2f).alpha(readiness), height = 48.dp)
        }
    }
}

/** Long enough for the page to finish opening before the keyboard starts to rise. */
private const val OPENING_MILLIS = 350L

/** Who the entry is with: typed, or picked from the people and places this kind of entry is usually with. */
@Composable
private fun PayeeChoice(
    form: QuickAddForm,
    memories: List<PayeeMemory>,
    focusRequester: FocusRequester,
    onChange: (String) -> Unit,
    onPick: (PayeeMemory) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        FormField(
            form.kind.payeeLabel,
            form.payee,
            onValueChange = onChange,
            placeholder = if (form.kind == EntryKind.Expense) "e.g. Swiggy" else null,
            focusRequester = focusRequester,
            onDone = onDone,
            testTag = "payee",
        )
        UnfoldWith(memories.takeIf { it.isNotEmpty() }) { shown ->
            val settled = rememberSettled()
            ChoiceFlow(Modifier.padding(top = 10.dp)) {
                shown.forEach { memory -> key(memory.payee) { Pill(memory.payee, { onPick(memory) }, modifier = Modifier.popIn(settled), height = 34.dp) } }
            }
        }
    }
}

/** Tells a split's lines apart while they come and go; the lines themselves are only told by their place. */
private class SplitLineIds {
    private var next = 0
    val ids = mutableListOf<Int>()

    fun matchTo(size: Int) {
        while (ids.size < size) ids += next++
        while (ids.size > size) ids.removeAt(ids.lastIndex)
    }

    fun removeAt(index: Int) { ids.removeAt(index) }
}

private fun List<SplitLine>.replaceAt(index: Int, block: (SplitLine) -> SplitLine): List<SplitLine> =
    mapIndexed { i, line -> if (i == index) block(line) else line }
