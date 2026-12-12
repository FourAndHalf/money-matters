package com.moneymatters.app.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.moneymatters.app.feature.budgets.BudgetsScreen
import com.moneymatters.app.feature.budgets.BudgetsViewModel
import com.moneymatters.app.feature.loans.LoansScreen
import com.moneymatters.app.feature.loans.LoansViewModel
import com.moneymatters.app.feature.recurring.RecurringScreen
import com.moneymatters.app.feature.reports.ReportsScreen
import com.moneymatters.app.feature.reports.ReportsViewModel
import com.moneymatters.app.feature.recurring.RecurringViewModel
import com.moneymatters.app.ui.components.DetailTopBar
import com.moneymatters.app.ui.components.Module
import com.moneymatters.app.ui.theme.MoneyTheme

private enum class MoreSection { Backup, AuditLog, Recurring, Budgets, Reports, Loans }

/** The More tab: things you do with your books (close a month, back up, inspect the log), as opposed to Settings' preferences. */
@Composable
fun MoreScreen(
    viewModel: SettingsViewModel,
    onClose: () -> Unit,
    onOpenClose: () -> Unit,
    modifier: Modifier = Modifier,
    recurring: RecurringViewModel? = null,
    budgets: BudgetsViewModel? = null,
    reports: ReportsViewModel? = null,
    loans: LoansViewModel? = null,
    startOnRecurring: Boolean = false,
) {
    var section by rememberSaveable { mutableStateOf<MoreSection?>(if (startOnRecurring && recurring != null) MoreSection.Recurring else null) }
    val c = MoneyTheme.colors
    val motion = MoneyTheme.motion
    val reducedMotion = MoneyTheme.reducedMotion

    AnimatedContent(
        targetState = section,
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            val pushing = targetState != null && initialState == null
            val popping = targetState == null && initialState != null
            val z = if (targetState != null) 1f else 0f
            if (reducedMotion) {
                ContentTransform(
                    targetContentEnter = fadeIn(motion.reducedFade),
                    initialContentExit = fadeOut(motion.reducedFade),
                    targetContentZIndex = z,
                )
            } else {
                when {
                    pushing -> ContentTransform(
                        targetContentEnter = slideInHorizontally(motion.navigationIntOffset) { it } + fadeIn(motion.mediumFade),
                        initialContentExit = slideOutHorizontally(motion.navigationIntOffset) { -(it * 0.15f).toInt() } + fadeOut(motion.fastFade),
                        targetContentZIndex = z,
                    )
                    popping -> ContentTransform(
                        targetContentEnter = slideInHorizontally(motion.navigationIntOffset) { -(it * 0.15f).toInt() } + fadeIn(motion.mediumFade),
                        initialContentExit = slideOutHorizontally(motion.navigationIntOffset) { it } + fadeOut(motion.fastFade),
                        targetContentZIndex = z,
                    )
                    else -> ContentTransform(
                        targetContentEnter = fadeIn(motion.mediumFade),
                        initialContentExit = fadeOut(motion.fastFade),
                        targetContentZIndex = z,
                    )
                }
            }
        },
        label = "moreSectionTransition",
    ) { currentSection ->
        Box(Modifier.fillMaxSize().background(c.canvas)) {
            if (currentSection != null) {
                BackHandler(enabled = section == currentSection) { section = null }
                when (currentSection) {
                    MoreSection.Backup -> BackupRestoreScreen(viewModel, onBack = { section = null })
                    MoreSection.AuditLog -> AuditLogScreen(viewModel, onBack = { section = null })
                    MoreSection.Loans -> if (loans != null) LoansScreen(loans, onBack = { section = null }) else LaunchedEffect(Unit) { section = null }
                    MoreSection.Reports -> if (reports != null) ReportsScreen(reports, onBack = { section = null }) else LaunchedEffect(Unit) { section = null }
                    MoreSection.Budgets -> if (budgets != null) BudgetsScreen(budgets, onBack = { section = null }) else LaunchedEffect(Unit) { section = null }
                    MoreSection.Recurring -> if (recurring != null) RecurringScreen(recurring, onBack = { section = null }) else LaunchedEffect(Unit) { section = null }
                }
            } else {
                val margin = MoneyTheme.spacing.margin
                val status = WindowInsets.statusBars.asPaddingValues()
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(top = status.calculateTopPadding())) {
                        DetailTopBar(title = "More", onBack = onClose)
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = margin, top = MoneyTheme.spacing.sm, end = margin, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(MoneyTheme.spacing.gutter),
                    ) {
                        item("close") {
                            Module {
                                SettingsRow("Month-end close", "Reconcile, confirm balances and lock a finished month", divider = false, onClick = onOpenClose)
                            }
                        }
                        if (loans != null) item("loans") {
                            Module {
                                SettingsRow("Loans", "EMI schedules, interest paid, paying an EMI or prepaying", divider = false) { section = MoreSection.Loans }
                            }
                        }
                        if (reports != null) item("reports") {
                            Module {
                                SettingsRow("Reports", "Income statement, balance sheet and trial balance", divider = false) { section = MoreSection.Reports }
                            }
                        }
                        if (budgets != null) item("budgets") {
                            Module {
                                SettingsRow("Budgets", "Spending against each category's budget, with pace", divider = false) { section = MoreSection.Budgets }
                            }
                        }
                        if (recurring != null) item("recurring") {
                            Module {
                                SettingsRow("Recurring entries", "Salary, rent, EMIs and subscriptions, booked on their dates", divider = false) { section = MoreSection.Recurring }
                            }
                        }
                        item("backup") {
                            Module {
                                SettingsRow("Backup & restore, export", "Encrypted database file, or a CSV of every posting", divider = false) {
                                    section = MoreSection.Backup
                                }
                            }
                        }
                        item("audit") {
                            Module {
                                SettingsRow("Audit log", "Every ledger change, before and after", divider = false) { section = MoreSection.AuditLog }
                            }
                        }
                    }
                }
            }
        }
    }
}
