package com.moneymatters.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.moneymatters.app.feature.budgets.BudgetsScreen
import com.moneymatters.app.feature.budgets.BudgetsViewModel
import com.moneymatters.app.feature.loans.LoansScreen
import com.moneymatters.app.feature.loans.LoansViewModel
import com.moneymatters.app.feature.recurring.RecurringScreen
import com.moneymatters.app.feature.recurring.RecurringViewModel
import com.moneymatters.app.feature.reports.ReportsScreen
import com.moneymatters.app.feature.reports.ReportsViewModel
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.components.ModuleHeader
import com.moneymatters.app.ui.components.NavRow
import com.moneymatters.app.ui.components.TabHeader
import com.moneymatters.app.ui.icons.MoneyIcons
import com.moneymatters.app.ui.theme.MoneyTheme

/** A page reached from the More tab. */
enum class MoreSection { Budgets, Recurring, Loans, Reports, Backup, AuditLog }

/**
 * The More tab: what you do now and then rather than every day, grouped by why you would come: to plan ahead, to look
 * back, or to look after the app and its data. [available] hides the pages this build has nothing behind.
 */
@Composable
fun MoreScreen(
    onOpen: (MoreSection) -> Unit,
    onOpenClose: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    available: Set<MoreSection> = MoreSection.entries.toSet(),
) {
    val status = WindowInsets.statusBars.asPaddingValues()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = MoneyTheme.spacing.margin, end = MoneyTheme.spacing.margin,
            top = status.calculateTopPadding() + contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
    ) {
        item("header") { TabHeader("More") }
        group(
            "Plan ahead",
            listOfNotNull(
                MoreRow("Budgets", "What you mean to spend, and how it is going", MoneyIcons.Checklist) { onOpen(MoreSection.Budgets) }.takeIf { MoreSection.Budgets in available },
                MoreRow("Recurring entries", "Salary, rent and subscriptions, booked on their dates", MoneyIcons.Refresh) { onOpen(MoreSection.Recurring) }.takeIf { MoreSection.Recurring in available },
                MoreRow("Loans", "EMIs, interest paid and prepaying", MoneyIcons.Percent) { onOpen(MoreSection.Loans) }.takeIf { MoreSection.Loans in available },
            ),
        )
        group(
            "Look back",
            listOfNotNull(
                MoreRow("Reports", "Income, balance sheet, cash flow and trends", MoneyIcons.Invest) { onOpen(MoreSection.Reports) }.takeIf { MoreSection.Reports in available },
                MoreRow("Month-end close", "Check a finished month, then lock it", MoneyIcons.Lock, onOpenClose),
                MoreRow("Audit log", "Every change to your books, before and after", MoneyIcons.Transactions) { onOpen(MoreSection.AuditLog) },
            ),
        )
        group(
            "App and data",
            listOf(
                MoreRow("Settings", "Profile, security, categories, display", MoneyIcons.Settings, onOpenSettings),
                MoreRow("Backup and export", "An encrypted copy, or a CSV of every posting", MoneyIcons.Bank) { onOpen(MoreSection.Backup) },
            ),
        )
    }
}

private class MoreRow(val title: String, val detail: String, val icon: ImageVector, val onClick: () -> Unit)

private fun LazyListScope.group(title: String, rows: List<MoreRow>) {
    if (rows.isEmpty()) return
    item(title) {
        Module {
            ModuleHeader(title)
            rows.forEachIndexed { i, row -> NavRow(row.title, row.onClick, subtitle = row.detail, icon = row.icon, divider = i < rows.lastIndex) }
        }
    }
}

/** The page behind one of the More tab's rows. A page whose model is missing closes itself. */
@Composable
fun MoreSectionScreen(
    section: MoreSection,
    settings: SettingsViewModel,
    onBack: () -> Unit,
    recurring: RecurringViewModel? = null,
    budgets: BudgetsViewModel? = null,
    reports: ReportsViewModel? = null,
    loans: LoansViewModel? = null,
) {
    when {
        section == MoreSection.Backup -> BackupRestoreScreen(settings, onBack)
        section == MoreSection.AuditLog -> AuditLogScreen(settings, onBack)
        section == MoreSection.Loans && loans != null -> LoansScreen(loans, onBack)
        section == MoreSection.Reports && reports != null -> ReportsScreen(reports, onBack)
        section == MoreSection.Budgets && budgets != null -> BudgetsScreen(budgets, onBack)
        section == MoreSection.Recurring && recurring != null -> RecurringScreen(recurring, onBack)
        else -> LaunchedEffect(Unit) { onBack() }
    }
}
