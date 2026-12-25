package com.moneymatters.app.feature.quickadd

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.DecisionKind
import com.moneymatters.app.core.ledger.PaymentMethod
import com.moneymatters.app.core.ledger.PlanKind
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.feature.books.displayName
import com.moneymatters.app.feature.books.label
import com.moneymatters.app.ui.components.AmountField
import com.moneymatters.app.ui.components.CollapsibleBody
import com.moneymatters.app.ui.components.CollapsibleModuleHeader
import com.moneymatters.app.ui.components.DatePick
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
import com.moneymatters.app.ui.components.SearchField
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.components.amountWhileTyping
import com.moneymatters.app.ui.components.asTyped
import com.moneymatters.app.ui.components.rememberMoneyHaptics
import com.moneymatters.app.ui.components.shakeOn
import com.moneymatters.app.ui.components.withOperator
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/** How many choices show as pills before the rest move behind "More". */
private const val CHOICES_SHOWN = 6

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
    var amountFocused by remember { mutableStateOf(false) }
    val amountFocus = remember { FocusRequester() }
    val payeeFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val splitMode = form.splits.isNotEmpty()
    var splitPicker by remember { mutableStateOf<Int?>(null) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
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
                if (splitMode) {
                    // A split's lines are the amount, so here it only adds them up.
                    Text("Total", style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted)
                    val total = postings.fold(Paise.Zero) { sum, p -> sum + (p.debit ?: Paise.Zero) }
                    MoneyText(total, style = MoneyTheme.type.metricHero, showPaise = total.value % 100 != 0L, modifier = Modifier.padding(top = 6.dp))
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
                        onFocusChange = { focused ->
                            // Leaving a sum turns it into its answer, so the figure on the page is always what will be saved.
                            if (amountFocused && !focused && viewModel.form.amount.value > 0) amountText = viewModel.form.amount.asTyped()
                            amountFocused = focused
                        },
                    )
                    // For keyboards whose number pad has no + − × ÷.
                    AnimatedVisibility(
                        visible = amountFocused && amountText.isNotEmpty(),
                        enter = if (reducedMotion) fadeIn(motion.reducedFade) else expandVertically(motion.fluidIntSize) + fadeIn(motion.mediumFade),
                        exit = if (reducedMotion) fadeOut(motion.reducedFade) else shrinkVertically(motion.fluidIntSize) + fadeOut(motion.fastFade),
                        label = "operators",
                    ) {
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("+", "−", "×", "÷").forEach { op ->
                                Pill(op, { type(withOperator(amountText, op)) }, modifier = Modifier.weight(1f), height = 36.dp)
                            }
                        }
                    }
                }
            }
            Module {
                val payee: @Composable (Modifier) -> Unit = { modifier ->
                    PayeeChoice(
                        form,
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
                val to: @Composable (Modifier) -> Unit = { modifier ->
                    AccountChoice(
                        form.kind.toLabel,
                        remember(snapshot, form.kind) { accountChoices(form.kind, receiving = true, snapshot, accounts) },
                        form.toAccountId, modifier,
                    ) { id -> focusManager.clearFocus(); update { it.copy(toAccountId = id) } }
                }
                val from: @Composable (Modifier) -> Unit = { modifier ->
                    AccountChoice(
                        form.kind.fromLabel,
                        remember(snapshot, form.kind) { accountChoices(form.kind, receiving = false, snapshot, accounts) },
                        form.fromAccountId, modifier,
                    ) { id -> focusManager.clearFocus(); update { it.copy(fromAccountId = id) } }
                }
                // Asked in the order you would say it: "Swiggy, dining, from the card", but "from the bank to the wallet".
                val questions = when {
                    splitMode -> listOf(payee)
                    form.kind.namesItself -> listOf(from, to, payee)
                    else -> listOf(payee, to, from)
                }
                questions.forEachIndexed { i, question -> question(Modifier.padding(top = if (i == 0) 0.dp else 18.dp)) }
                WhenChoice(form.date, viewModel.currentDate) { date -> update { it.copy(date = date) } }
            }
            if (splitMode) {
                Module {
                    ModuleHeader(
                        "Split",
                        subtitle = "Each line is one side of the entry",
                        action = { StatusBadge(if (balanced) "✓ Balanced" else "Not balanced yet", if (balanced) Tone.Positive else Tone.Negative) },
                    )
                    InnerPanel {
                        form.splits.forEachIndexed { index, line ->
                            Column(Modifier.padding(vertical = 6.dp)) {
                                ListRow(
                                    title = accountLabel(line.accountId),
                                    subtitle = "Account or category",
                                    divider = false,
                                    modifier = Modifier.clickable(role = Role.Button) { splitPicker = if (splitPicker == index) null else index },
                                )
                                if (splitPicker == index) {
                                    AccountPicker(accounts, Modifier.padding(bottom = 10.dp)) { account ->
                                        update { f -> f.copy(splits = f.splits.replaceAt(index) { it.copy(accountId = account.id) }) }
                                        splitPicker = null
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                                    FormField("Dr", line.debitText, onValueChange = { text -> update { f -> f.copy(splits = f.splits.replaceAt(index) { it.copy(debitText = text, creditText = "") }) } }, keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
                                    FormField("Cr", line.creditText, onValueChange = { text -> update { f -> f.copy(splits = f.splits.replaceAt(index) { it.copy(creditText = text, debitText = "") }) } }, keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
                                    if (form.splits.size > 2) {
                                        Pill("✕", onClick = { splitPicker = null; update { f -> f.copy(splits = f.splits.filterIndexed { i, _ -> i != index }) } }, height = 52.dp)
                                    }
                                }
                            }
                            if (index < form.splits.lastIndex) RowDivider()
                        }
                    }
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("+ Add line", onClick = { update { it.copy(splits = it.splits + SplitLine()) } })
                        Pill("Remove split", onClick = { splitPicker = null; update { it.copy(splits = emptyList()) } })
                    }
                }
            }
            Module {
                CollapsibleModuleHeader("Details", expanded = showDetails, onToggle = { showDetails = !showDetails }, subtitle = detailsSummary(form))
                CollapsibleBody(showDetails) {
                    Column {
                        FormField("Note", form.note, onValueChange = { update { f -> f.copy(note = it) } }, placeholder = "Optional")
                        TagRow("Payment method", PaymentMethod.entries, form.paymentMethod, PaymentMethod::label, modifier = Modifier.padding(top = 16.dp)) { update { f -> f.copy(paymentMethod = it) } }
                        if (form.kind == EntryKind.Expense) {
                            TagRow("Need / want", DecisionKind.entries, form.decision, { it.name }, modifier = Modifier.padding(top = 14.dp)) { update { f -> f.copy(decision = it) } }
                            TagRow("Planned", PlanKind.entries, form.plan, { it.name }, modifier = Modifier.padding(top = 14.dp)) { update { f -> f.copy(plan = it) } }
                        }
                        if (!splitMode) {
                            Pill("Split across accounts", onClick = { focusManager.clearFocus(); update { it.copy(splits = startingSplit(it)) } }, modifier = Modifier.padding(top = 16.dp), height = 34.dp)
                        }
                    }
                }
            }
            // Nothing to preview until the entry has both its sides; a split shows its own.
            if (balanced && !splitMode) {
                Module {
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
            if (viewModel.saveFailed) Text("Couldn't save. Try again.", color = MoneyTheme.colors.negative, style = MoneyTheme.type.bodySm)
        }
        // Only after a tap that couldn't save, and gone as soon as the form is ready.
        AnimatedVisibility(
            visible = refusals > 0 && missing != null,
            enter = if (reducedMotion) fadeIn(motion.reducedFade) else expandVertically(motion.fluidIntSize) + fadeIn(motion.mediumFade),
            exit = if (reducedMotion) fadeOut(motion.reducedFade) else shrinkVertically(motion.fluidIntSize) + fadeOut(motion.fastFade),
            label = "missingHint",
        ) {
            var lastMissing by remember { mutableStateOf(missing.orEmpty()) }
            if (missing != null) lastMissing = missing
            Text(
                lastMissing,
                style = MoneyTheme.type.labelRegular,
                color = MoneyTheme.colors.negative,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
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

@Composable
private fun ChoiceFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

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
        if (memories.isNotEmpty()) {
            ChoiceFlow(Modifier.padding(top = 10.dp)) { memories.forEach { memory -> Pill(memory.payee, { onPick(memory) }, height = 34.dp) } }
        }
    }
}

/** One side of the entry as pills, likeliest first, so most entries never open a list. "More" searches the rest. */
@Composable
private fun AccountChoice(label: String, choices: List<AccountEntity>, selectedId: String?, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var searching by remember(choices) { mutableStateOf(false) }
    // One picked from the search joins the pills, so what is chosen is always in sight.
    val top = if (choices.size <= CHOICES_SHOWN + 1) choices else choices.take(CHOICES_SHOWN)
    val shown = top + choices.filter { it.id == selectedId && it !in top }
    Column(modifier) {
        Text(label, style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted)
        if (choices.isEmpty()) {
            Text("None yet. Add one from Accounts or Settings.", style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.muted, modifier = Modifier.padding(top = 6.dp))
            return@Column
        }
        ChoiceFlow(Modifier.padding(top = 8.dp)) {
            shown.forEach { account ->
                Pill(
                    account.displayName(),
                    { searching = false; onSelect(account.id) },
                    style = if (account.id == selectedId) PillStyle.Primary else PillStyle.Secondary,
                    height = 34.dp,
                    modifier = Modifier.semantics { selected = account.id == selectedId },
                )
            }
            if (choices.size > top.size) Pill("More", { searching = !searching }, height = 34.dp, trailingIcon = MoneyIcons.ChevronDown)
        }
        if (searching) AccountPicker(choices, Modifier.padding(top = 10.dp)) { searching = false; onSelect(it.id) }
    }
}

/** Nearly every entry is from today or yesterday; anything else opens the calendar. */
@Composable
private fun WhenChoice(date: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit) {
    var calendar by remember { mutableStateOf(false) }
    val other = date != today && date != today.minusDays(1)
    fun style(on: Boolean) = if (on) PillStyle.Primary else PillStyle.Secondary
    Column(Modifier.padding(top = 18.dp)) {
        Text("When", style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted)
        ChoiceFlow(Modifier.padding(top = 8.dp)) {
            Pill("Today", { onPick(today) }, style = style(date == today), height = 34.dp)
            Pill("Yesterday", { onPick(today.minusDays(1)) }, style = style(date == today.minusDays(1)), height = 34.dp)
            Pill(if (other) date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) else "Pick a date", { calendar = true }, style = style(other), height = 34.dp, trailingIcon = MoneyIcons.ChevronDown)
        }
    }
    if (calendar) DatePick(date, onDismiss = { calendar = false }) { onPick(it); calendar = false }
}

/** What is set behind the folded Details header, so tags a payee filled in stay visible; or what can be, while nothing is. */
private fun detailsSummary(form: QuickAddForm): String = listOfNotNull(
    form.note.trim().ifBlank { null },
    form.paymentMethod?.label(),
    form.decision?.name,
    form.plan?.name,
).joinToString(" · ").ifEmpty { "Note, tags, split" }

/** Inline search-and-pick list for an account; the caller decides what a pick means. */
@Composable
private fun AccountPicker(
    accounts: List<AccountEntity>,
    modifier: Modifier = Modifier,
    onPick: (AccountEntity) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = accounts.filter { it.displayName().contains(query, ignoreCase = true) }
    InnerPanel(modifier) {
        SearchField(query, { query = it }, placeholder = "Search")
        Column(Modifier.padding(top = 6.dp)) {
            filtered.forEachIndexed { i, account ->
                ListRow(account.displayName(), divider = i < filtered.lastIndex, modifier = Modifier.clickable { onPick(account) })
            }
        }
    }
}

private fun List<SplitLine>.replaceAt(index: Int, block: (SplitLine) -> SplitLine): List<SplitLine> =
    mapIndexed { i, line -> if (i == index) block(line) else line }

@Composable
private fun <T> TagRow(
    label: String,
    options: List<T>,
    selected: T?,
    optionLabel: (T) -> String,
    modifier: Modifier = Modifier,
    onSelect: (T?) -> Unit,
) {
    Column(modifier) {
        Text(label, style = MoneyTheme.type.labelRegular, color = MoneyTheme.colors.muted)
        ChoiceFlow(Modifier.padding(top = 8.dp)) {
            options.forEach { option ->
                val isSelected = option == selected
                Pill(
                    optionLabel(option),
                    onClick = { onSelect(if (isSelected) null else option) },
                    style = if (isSelected) PillStyle.Primary else PillStyle.Secondary,
                )
            }
        }
    }
}
