package com.moneymatters.app.feature.transactions

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.feature.quickadd.AccountChoice
import com.moneymatters.app.feature.quickadd.DetailsModule
import com.moneymatters.app.feature.quickadd.EntryKind
import com.moneymatters.app.feature.quickadd.MissingHint
import com.moneymatters.app.feature.quickadd.WhenChoice
import com.moneymatters.app.feature.quickadd.namesItself
import com.moneymatters.app.feature.quickadd.payeeLabel
import com.moneymatters.app.ui.components.AmountField
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.FormField
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.MoneyText
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.UnfoldWith
import com.moneymatters.app.ui.components.rememberMoneyHaptics
import com.moneymatters.app.ui.components.shakeOn
import com.moneymatters.app.ui.theme.MoneyTheme
import java.time.LocalDate

/**
 * Edit a Draft or Posted entry, laid out like Quick Add so there is one form to learn. What can't change (a split's lines, a
 * loan or deposit's accounts) is shown and explained instead of offered. A draft can be posted from here.
 */
@Composable
fun EditEntryScreen(
    form: EditEntryForm,
    error: String?,
    isSaving: Boolean,
    onChange: (EditEntryForm) -> Unit,
    onSave: (post: Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    val margin = MoneyTheme.spacing.margin
    val c = MoneyTheme.colors
    val status = WindowInsets.statusBars.asPaddingValues()
    val haptics = rememberMoneyHaptics()
    val focusManager = LocalFocusManager.current
    val amountFocus = remember { FocusRequester() }
    val payeeFocus = remember { FocusRequester() }
    // How many times Save was tapped before the form was ready.
    var refusals by remember { mutableIntStateOf(0) }

    fun save(post: Boolean) {
        if (isSaving) return
        if (form.missing == null) return onSave(post)
        haptics.warning()
        refusals++
        when {
            form.amountEditable && form.amount == null -> amountFocus.requestFocus()
            form.payee.isBlank() -> payeeFocus.requestFocus()
            else -> focusManager.clearFocus()
        }
    }

    // imePadding: the app draws edge to edge, so without it the keyboard would cover the buttons.
    Column(modifier.fillMaxSize().imePadding()) {
        Column(Modifier.padding(top = status.calculateTopPadding())) {
            DetailTopBar(title = if (form.isDraft) "Edit draft" else "Edit entry", subtitle = if (form.isDraft) "Not counted until you post it" else null, onBack = onClose)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = margin, vertical = MoneyTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
        ) {
            Module {
                if (form.amountEditable) {
                    AmountField(form.amountText, { onChange(form.copy(amountText = it)) }, focusRequester = amountFocus, onNext = { focusManager.clearFocus() })
                } else {
                    Text("Total", style = MoneyTheme.type.labelRegular, color = c.muted)
                    MoneyText(form.total, style = MoneyTheme.type.metricHero, showPaise = form.total.value % 100 != 0L, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Module {
                val kind = form.kind
                val payee: @Composable (Modifier) -> Unit = { m ->
                    FormField(
                        if (kind == null || kind.namesItself) "Name" else kind.payeeLabel, form.payee, { onChange(form.copy(payee = it)) },
                        modifier = m, focusRequester = payeeFocus, onDone = { focusManager.clearFocus() }, testTag = "payee",
                    )
                }
                val to: @Composable (Modifier) -> Unit = { m ->
                    form.to?.let { side -> AccountChoice(kind!!.toLabel, side.choices, side.account.id, m) { focusManager.clearFocus(); onChange(form.withTo(it)) } }
                }
                val from: @Composable (Modifier) -> Unit = { m ->
                    form.from?.let { side ->
                        // Money back from a category (a refund) reads as income, but what it came from is still a category.
                        val label = if (side.account.type == AccountType.Expense) "Category" else kind!!.fromLabel
                        AccountChoice(label, side.choices, side.account.id, m) { focusManager.clearFocus(); onChange(form.withFrom(it)) }
                    }
                }
                // The same order Quick Add asks in.
                val questions = when {
                    kind == null -> listOf(payee)
                    kind.namesItself -> listOf(from, to, payee)
                    else -> listOf(payee, to, from)
                }
                questions.forEachIndexed { i, question -> question(Modifier.padding(top = if (i == 0) 0.dp else 18.dp)) }
                WhenChoice(form.date ?: today, today) { onChange(form.copy(dateText = it.toString())) }
            }
            if (form.kind == null) {
                Module {
                    Text("Accounts", style = MoneyTheme.type.labelRegular, color = c.muted)
                    form.legs.forEach { Text(it, style = MoneyTheme.type.ledgerMono, color = c.ink, modifier = Modifier.padding(top = 8.dp)) }
                    Text(
                        if (form.amountEditable) "These accounts are tracked elsewhere in the app, so they stay as they are. Changing the amount moves both sides together."
                        else "The amounts and accounts of this entry can't be changed here. To change them, " +
                            (if (form.isDraft) "delete this draft and enter it again." else "reverse it once it is reconciled, then enter it again."),
                        style = MoneyTheme.type.bodySm, color = c.muted, modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
            Column {
                DetailsModule(
                    form.note, { onChange(form.copy(note = it)) }, form.tags, { onChange(form.copy(tags = it)) },
                    isExpense = form.kind == EntryKind.Expense || form.tags.decision != null || form.tags.plan != null,
                    whenEmpty = "Note and tags",
                )
                UnfoldWith(error) { Text(it, style = MoneyTheme.type.bodyMd, color = c.negative, modifier = Modifier.padding(top = MoneyTheme.spacing.gutter)) }
            }
        }
        MissingHint(form.missing.takeIf { refusals > 0 })
        Row(
            Modifier.fillMaxWidth().padding(horizontal = margin, vertical = 14.dp).shakeOn(refusals),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val readiness by animateFloatAsState(if (form.canSave && !isSaving) 1f else 0.4f, if (MoneyTheme.reducedMotion) snap() else MoneyTheme.motion.fluid, label = "canSave")
            if (form.isDraft) {
                Pill("Save draft", { save(post = false) }, modifier = Modifier.weight(1f).alpha(readiness), height = 48.dp)
                Pill(if (isSaving) "Saving…" else "Post", { save(post = true) }, style = PillStyle.Primary, modifier = Modifier.weight(2f).alpha(readiness), height = 48.dp)
            } else {
                Pill(if (isSaving) "Saving…" else "Save changes", { save(post = false) }, style = PillStyle.Primary, modifier = Modifier.weight(1f).alpha(readiness), height = 48.dp)
            }
        }
    }
}
