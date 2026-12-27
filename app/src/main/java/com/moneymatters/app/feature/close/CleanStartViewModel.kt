package com.moneymatters.app.feature.close

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moneymatters.app.core.close.CleanStartFigures
import com.moneymatters.app.core.close.CleanStartLine
import com.moneymatters.app.core.close.CleanStartPreview
import com.moneymatters.app.core.close.CleanStartRepository
import com.moneymatters.app.core.close.Period
import com.moneymatters.app.core.close.cleanStartCutoffs
import com.moneymatters.app.core.close.cleanStartPreview
import com.moneymatters.app.core.invest.InvestRepository
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.parseRupees
import com.moneymatters.app.core.money.parseUnits
import com.moneymatters.app.feature.reconcile.parseSignedRupees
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

/** Month ends to choose from, newest first, and what starting clean from the chosen one would do. */
@Immutable
data class CleanStartState(val cutoffs: List<Period>, val preview: CleanStartPreview?)

/** A typed figure read for its account. */
sealed interface CleanStartEntry {
    /** Left blank: the books' own figure stands. */
    data object Kept : CleanStartEntry
    data object Same : CleanStartEntry
    /** The real figure is [by] above (or below) the books, and will be booked. */
    data class Differs(val by: Paise) : CleanStartEntry
    data class Wrong(val why: String) : CleanStartEntry
}

fun readEntry(line: CleanStartLine, text: String): CleanStartEntry {
    if (text.isBlank()) return CleanStartEntry.Kept
    fun differs(by: Paise) = if (by == Paise.Zero) CleanStartEntry.Same else CleanStartEntry.Differs(by)
    return when (line) {
        is CleanStartLine.Balance -> parseSignedRupees(text)?.let { differs(it - line.booked) } ?: CleanStartEntry.Wrong("Enter an amount")
        is CleanStartLine.Deposit -> parseRupees(text)?.let {
            if (it < line.principal) CleanStartEntry.Wrong("That is less than you deposited. Enter the whole value, not only the interest.") else differs(it - line.expected)
        } ?: CleanStartEntry.Wrong("Enter an amount")
        is CleanStartLine.Holding -> parseUnits(text)?.let {
            if (it == line.units) CleanStartEntry.Same else CleanStartEntry.Wrong("Your books hold a different number. Add the missing buy or sale on the Invest page first.")
        } ?: CleanStartEntry.Wrong("Enter a number of units")
    }
}

class CleanStartViewModel(
    ledger: LedgerRepository,
    invest: InvestRepository,
    private val repo: CleanStartRepository,
    private val monthStartDay: () -> Int,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    private val chosen = MutableStateFlow<Period?>(null)

    val state: StateFlow<CleanStartState?> = combine(ledger.snapshot(), invest.snapshot(), chosen) { l, i, picked ->
        val cutoffs = cleanStartCutoffs(l, today(), monthStartDay())
        val cutoff = picked?.takeIf { it in cutoffs } ?: cutoffs.firstOrNull()
        CleanStartState(cutoffs, cutoff?.let { cleanStartPreview(l, i, it) })
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What was typed, by account. */
    var figures by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var typedName by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
        private set
    var isSaving by mutableStateOf(false)
        private set

    fun type(accountId: String, text: String) { figures = figures + (accountId to text) }

    /** Figures belong to one day, so another day starts from none. */
    fun choose(cutoff: Period) {
        if (cutoff == state.value?.preview?.cutoff) return
        chosen.value = cutoff
        figures = emptyMap()
        typedName = ""
        error = null
    }

    fun start(onDone: (String) -> Unit) {
        val preview = state.value?.preview ?: return
        if (isSaving || preview.lines.any { readEntry(it, figures[it.accountId].orEmpty()) is CleanStartEntry.Wrong }) return
        val amounts = mutableMapOf<String, Paise>()
        val units = mutableMapOf<String, Units>()
        for (line in preview.lines) {
            val text = figures[line.accountId].orEmpty().ifBlank { null } ?: continue
            if (line is CleanStartLine.Holding) units[line.accountId] = parseUnits(text) ?: continue else amounts[line.accountId] = parseSignedRupees(text) ?: continue
        }
        isSaving = true
        error = null
        viewModelScope.launch {
            try {
                repo.start(preview.cutoff, CleanStartFigures(amounts, units), typedName, today())
                figures = emptyMap()
                typedName = ""
                onDone("Clean start from ${preview.cutoff.end.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                error = e.message
            } catch (e: IllegalArgumentException) {
                error = e.message
            } catch (_: Exception) {
                error = "Couldn't start clean. Nothing was changed."
            } finally {
                isSaving = false
            }
        }
    }
}
