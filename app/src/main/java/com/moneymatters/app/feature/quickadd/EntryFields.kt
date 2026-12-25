package com.moneymatters.app.feature.quickadd

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.DecisionKind
import com.moneymatters.app.core.ledger.PaymentMethod
import com.moneymatters.app.core.ledger.PlanKind
import com.moneymatters.app.core.ledger.TransactionTags
import com.moneymatters.app.feature.books.displayName
import com.moneymatters.app.feature.books.label
import com.moneymatters.app.ui.components.CollapsibleBody
import com.moneymatters.app.ui.components.CollapsibleModuleHeader
import com.moneymatters.app.ui.components.DatePick
import com.moneymatters.app.ui.components.FormField
import com.moneymatters.app.ui.components.InnerPanel
import com.moneymatters.app.ui.components.ListRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.SearchField
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * The questions an entry is made of, asked the same way when it is added (QuickAddScreen) and when it is changed (EditEntryScreen).
 */

/** How many choices show as pills before the rest move behind "More". */
internal const val CHOICES_SHOWN = 6

@Composable
internal fun ChoiceFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** One side of the entry as pills, likeliest first, so most entries never open a list. "More" searches the rest. */
@Composable
internal fun AccountChoice(label: String, choices: List<AccountEntity>, selectedId: String?, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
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
internal fun WhenChoice(date: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit) {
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

/** Inline search-and-pick list for an account; the caller decides what a pick means. */
@Composable
internal fun AccountPicker(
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

/** What still stands between the form and saving it; shown after a tap that couldn't save, gone once [missing] is null. */
@Composable
internal fun MissingHint(missing: String?) {
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion
    // Kept while the hint folds away, so it closes with its words still in it.
    var last by remember { mutableStateOf(missing.orEmpty()) }
    if (missing != null) last = missing
    AnimatedVisibility(
        visible = missing != null,
        enter = if (reducedMotion) fadeIn(motion.reducedFade) else expandVertically(motion.fluidIntSize) + fadeIn(motion.mediumFade),
        exit = if (reducedMotion) fadeOut(motion.reducedFade) else shrinkVertically(motion.fluidIntSize) + fadeOut(motion.fastFade),
        label = "missingHint",
    ) {
        Text(
            last,
            style = MoneyTheme.type.labelRegular,
            color = MoneyTheme.colors.negative,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** The folded extras every entry has: a note, and the tags ([isExpense] has two more). [extra] sits below them. */
@Composable
internal fun DetailsModule(
    note: String,
    onNote: (String) -> Unit,
    tags: TransactionTags,
    onTags: (TransactionTags) -> Unit,
    isExpense: Boolean,
    whenEmpty: String,
    extra: @Composable () -> Unit = {},
) {
    var open by rememberSaveable { mutableStateOf(false) }
    // What is set stays visible while folded; or what can be, while nothing is.
    val summary = listOfNotNull(note.trim().ifBlank { null }, tags.paymentMethod?.label(), tags.decision?.name, tags.plan?.name).joinToString(" · ").ifEmpty { whenEmpty }
    Module {
        CollapsibleModuleHeader("Details", expanded = open, onToggle = { open = !open }, subtitle = summary)
        CollapsibleBody(open) {
            Column {
                FormField("Note", note, onValueChange = onNote, placeholder = "Optional")
                TagRow("Payment method", PaymentMethod.entries, tags.paymentMethod, PaymentMethod::label, modifier = Modifier.padding(top = 16.dp)) { onTags(tags.copy(paymentMethod = it)) }
                if (isExpense) {
                    TagRow("Need / want", DecisionKind.entries, tags.decision, { it.name }, modifier = Modifier.padding(top = 14.dp)) { onTags(tags.copy(decision = it)) }
                    TagRow("Planned", PlanKind.entries, tags.plan, { it.name }, modifier = Modifier.padding(top = 14.dp)) { onTags(tags.copy(plan = it)) }
                }
                extra()
            }
        }
    }
}
