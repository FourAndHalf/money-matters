package com.moneymatters.app.feature.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.components.ConfirmDialog
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.InnerPanel
import com.moneymatters.app.ui.components.PostingLineRow
import com.moneymatters.app.ui.components.AuditRow
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.MoneyText
import com.moneymatters.app.ui.components.Pill
import com.moneymatters.app.ui.components.PillStyle
import com.moneymatters.app.ui.components.RowDivider
import com.moneymatters.app.ui.components.StatusBadge
import com.moneymatters.app.ui.components.Tone
import com.moneymatters.app.ui.components.amountColor
import com.moneymatters.app.ui.theme.MoneyMattersTheme
import com.moneymatters.app.ui.theme.MoneyTheme

/**
 * Transaction detail (P07): every field, the decision tags and reason, the journal view with a
 * Balanced badge, the audit history, and the one action the status allows.
 */
@Composable
fun TransactionDetailScreen(
    detail: TransactionDetail,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit = {},
    onReverse: () -> Unit = {},
    onPriorPeriodAdjustment: () -> Unit = {},
    onMakeRecurring: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    error: String? = null,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val margin = MoneyTheme.spacing.margin
    val status = WindowInsets.statusBars.asPaddingValues()
    var confirmingReverse by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(top = status.calculateTopPadding() + contentPadding.calculateTopPadding())) {
            DetailTopBar(title = detail.payee, subtitle = "${detail.dateLabel} · ${detail.timeLabel}", onBack = onBack)
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
        ) {
            item("hero") { Column(Modifier.padding(horizontal = margin)) { AmountHero(detail) } }
            if (detail.reason != null) {
                item("reason") { Column(Modifier.padding(horizontal = margin)) { ReasonPanel(detail.reason) } }
            }
            item("journal") { Column(Modifier.padding(horizontal = margin)) { JournalModule(detail) } }
            item("audit") { Column(Modifier.padding(horizontal = margin)) { AuditModule(detail.audit) } }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = margin, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (error != null) {
                Text(error, style = MoneyTheme.type.bodySm, color = MoneyTheme.colors.negative)
            }
            if (onMakeRecurring != null && detail.status != TxnStatus.Draft) {
                Pill("Make recurring", onMakeRecurring, style = PillStyle.Secondary, modifier = Modifier.fillMaxWidth(), height = 44.dp)
            }
            when (detail.status.primaryAction()) {
                TxnAction.Edit -> Pill("Edit", onEdit, style = PillStyle.Primary, modifier = Modifier.fillMaxWidth(), height = 48.dp)
                TxnAction.Reverse -> Pill("Reverse", { confirmingReverse = true }, style = PillStyle.Destructive, modifier = Modifier.fillMaxWidth(), height = 48.dp)
                TxnAction.PriorPeriodAdjustment -> Pill("Post prior-period adjustment", onPriorPeriodAdjustment, style = PillStyle.Primary, modifier = Modifier.fillMaxWidth(), height = 48.dp)
            }
            if (detail.status == TxnStatus.Draft && onDelete != null) {
                Pill("Delete draft", { confirmingDelete = true }, style = PillStyle.Destructive, modifier = Modifier.fillMaxWidth(), height = 44.dp)
            }
        }
    }

    if (confirmingDelete && onDelete != null) {
        ConfirmDialog(
            title = "Delete this draft?",
            text = "This permanently removes \"${detail.payee}\" and its postings. It can't be undone.",
            confirmLabel = "Delete",
            onConfirm = onDelete,
            onDismiss = { confirmingDelete = false },
        )
    }

    if (confirmingReverse) {
        AlertDialog(
            onDismissRequest = { confirmingReverse = false },
            title = { Text("Reverse this transaction?") },
            text = { Text("This posts an equal and opposite entry. The original stays in the books, exactly as reconciled.") },
            confirmButton = {
                TextButton(onClick = { confirmingReverse = false; onReverse() }) { Text("Confirm reverse") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingReverse = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun AmountHero(detail: TransactionDetail) {
    val c = MoneyTheme.colors
    Module(shape = MoneyTheme.shapes.xl) {
        Text("${detail.category} · ${detail.accountName}", style = MoneyTheme.type.bodySm, color = c.muted)
        MoneyText(detail.amount, style = MoneyTheme.type.metricHero, showPaise = false, color = amountColor(detail.amount, detail.isTransfer), modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            detail.status.look()?.let { (text, tone, icon) -> StatusBadge(text, tone, icon = icon) }
            detail.decision?.let { StatusBadge(it.name.lowercase().replaceFirstChar(Char::uppercase), Tone.Neutral) }
            detail.plan?.let { StatusBadge(it.name.lowercase().replaceFirstChar(Char::uppercase), Tone.Neutral) }
        }
    }
}

@Composable
private fun ReasonPanel(reason: String) {
    Module {
        Text("Reason", style = MoneyTheme.type.labelUppercase, color = MoneyTheme.colors.muted)
        Text(reason, style = MoneyTheme.type.bodyMd, color = MoneyTheme.colors.ink, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun JournalModule(detail: TransactionDetail) {
    val c = MoneyTheme.colors
    Module {
        ModuleHeader("Journal", subtitle = "Postings")
        InnerPanel {
            detail.postings.forEachIndexed { i, posting ->
                PostingLineRow(posting.account, posting.debit, posting.credit, Modifier.padding(vertical = 5.dp))
                if (i < detail.postings.lastIndex) RowDivider(Modifier.padding(vertical = 2.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
            if (detail.isBalanced) StatusBadge("✓ Balanced", Tone.Positive) else StatusBadge("Unbalanced", Tone.Negative)
        }
    }
}

@Composable
private fun AuditModule(audit: List<AuditEntry>) {
    if (audit.isEmpty()) return
    Module {
        ModuleHeader("Audit history", subtitle = "Every change, before and after")
        audit.forEachIndexed { i, entry ->
            AuditRow(entry.whenLabel, entry.summary, before = entry.before, after = entry.after)
            if (i < audit.lastIndex) RowDivider()
        }
    }
}

@Preview(widthDp = 392, heightDp = 1400, showBackground = true, backgroundColor = 0xFFE8E8EA)
@Composable
private fun TransactionDetailScreenPreview() {
    MoneyMattersTheme { TransactionDetailScreen(SampleTransactions.byId.getValue("t2"), onBack = {}) }
}
