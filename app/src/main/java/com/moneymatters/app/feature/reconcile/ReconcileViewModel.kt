package com.moneymatters.app.feature.reconcile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.ledger.ClosedPeriodException
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.reconcile.DepositView
import com.moneymatters.app.core.reconcile.DifferenceReason
import com.moneymatters.app.core.reconcile.ReconcileMismatchException
import com.moneymatters.app.core.reconcile.ReconcileRepository
import com.moneymatters.app.core.reconcile.ReconcileView
import com.moneymatters.app.core.reconcile.StatementView
import com.moneymatters.app.core.reconcile.UnitsView
import com.moneymatters.app.core.reconcile.statementView
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val DayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy")

/** Reconciliation (plan.html → P10) for one account at a time, asking only what that account's statement can answer. */
class ReconcileViewModel(
    private val ledger: LedgerRepository,
    private val invest: InvestRepository,
    private val repo: ReconcileRepository,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val accountId = MutableStateFlow<String?>(null)
    private val statementDate = MutableStateFlow(today())

    /** What the account's statement of [date] can be checked against, live: an entry added while this is open appears here. */
    val view: StateFlow<StatementView?> = combine(ledger.snapshot(), invest.snapshot(), accountId, statementDate) { l, i, id, on -> id?.let { statementView(l, i, it, on) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val isOpen: Boolean get() = accountId.value != null

    var date by mutableStateOf(today())
        private set
    var statementText by mutableStateOf("")
    var figure by mutableStateOf(DepositFigure.Value)

    /** Entries ticked or unticked by hand; the rest follow the app's best match. */
    var choices by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set
    var reason by mutableStateOf<DifferenceReason?>(null)
    var noteText by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
        private set
    private var isSaving = false

    /** [on] is the day of the statement, today unless the page it was opened from knows better. */
    fun open(id: String, on: LocalDate? = null) {
        clear()
        figure = DepositFigure.Value
        setStatementDate(on ?: today())
        accountId.value = id
    }

    fun close() {
        accountId.value = null
        clear()
    }

    private fun clear() {
        statementText = ""
        choices = emptyMap()
        reason = null
        noteText = ""
        error = null
    }

    /** A statement can't be from a day that hasn't come. */
    fun setStatementDate(day: LocalDate) {
        date = minOf(day, today())
        statementDate.value = date
        error = null
    }

    private fun ticked(v: ReconcileView): Set<String> = tickedFor(v, parseSignedRupees(statementText), choices)

    fun toggle(transactionId: String) {
        val v = view.value as? ReconcileView ?: return
        choices = choices + (transactionId to (transactionId !in ticked(v)))
    }

    fun tickAll(all: Boolean) {
        choices = (view.value as? ReconcileView)?.lines.orEmpty().associate { it.transactionId to all }
    }

    /** Books the difference for the picked reason, and ticks the new entry so the books then agree. */
    fun postDifference() {
        val v = view.value as? ReconcileView ?: return
        val statement = parseSignedRupees(statementText) ?: return
        val now = ticked(v)
        val picked = ReconcileScreenState(v, statementText, now, reason).reason ?: return
        save("Couldn't book the difference.") {
            val id = repo.postDifference(v.accountId, v.difference(statement, now), noteText, date, picked)
            // The ticks stay as they were seen; with the new entry the best match could be another set.
            choices = v.lines.associate { it.transactionId to (it.transactionId in now) } + (id to true)
            noteText = ""
            reason = null
        }
    }

    /** Confirms the account against the statement. [onDone] gets a line that says what happened. */
    fun finish(onDone: (String) -> Unit) {
        val upTo = date.format(DayMonthYear)
        when (val v = view.value) {
            is ReconcileView -> {
                val statement = parseSignedRupees(statementText) ?: return
                val now = ticked(v)
                save("Couldn't reconcile.") {
                    repo.finish(v.accountId, statement, now, date)
                    onDone("${v.accountName} agrees up to $upTo")
                }
            }
            is DepositView -> {
                val value = DepositCheckState(v, statementText, figure).takeIf { it.canFinish }?.value ?: return
                save("Couldn't save the deposit's value.") {
                    repo.confirmDeposit(v.accountId, value, date)
                    onDone("${v.accountName} set to its value on $upTo")
                }
            }
            is UnitsView -> {
                val units = UnitsCheckState(v, statementText).takeIf { it.canFinish }?.units ?: return
                save("Couldn't confirm the units.") {
                    repo.confirmUnits(v.accountId, units, date)
                    onDone("${v.accountName} units agree up to $upTo")
                }
            }
            null -> Unit
        }
    }

    private fun save(failure: String, block: suspend () -> Unit) {
        if (isSaving) return
        isSaving = true
        error = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: ReconcileMismatchException) {
                error = "The balance no longer matches. Check the entries again."
            } catch (_: ClosedPeriodException) {
                error = "That day is in a closed month. Use a statement from after it."
            } catch (e: IllegalArgumentException) {
                error = e.message
            } catch (_: Exception) {
                error = failure
            } finally {
                isSaving = false
            }
        }
    }
}
