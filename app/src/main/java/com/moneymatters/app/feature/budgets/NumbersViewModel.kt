package com.moneymatters.app.feature.budgets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moneymatters.app.core.budget.FourNumber
import com.moneymatters.app.core.budget.NumbersPlan
import com.moneymatters.app.core.budget.NumbersRepository
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.CountsAs
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.money.Paise
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The parts of the profile the four numbers depend on. */
data class NumbersProfile(val essentials: Set<String>, val monthStartDay: Int, val takeHome: Paise?)

/** The four numbers (docs/plan.html → P12) and the plan for them. */
class NumbersViewModel(
    private val repo: NumbersRepository,
    private val ledger: LedgerRepository,
    private val profile: () -> NumbersProfile,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {
    // The profile lives in preferences, which don't announce a change; see [refresh].
    private val asked = MutableStateFlow(0)

    val state: StateFlow<NumbersState?> = combine(ledger.snapshot(), repo.plans(), asked) { l, plans, _ ->
        profile().let { buildNumbers(l, plans, it.essentials, today(), it.monthStartDay, it.takeHome) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The plan being changed, if its page is open. */
    var editing by mutableStateOf<NumbersPlan?>(null)
        private set

    /** Works the numbers out again after an essential category, the month's first day or the take-home changed. */
    fun refresh() = asked.update { it + 1 }

    fun startPlan() {
        editing = state.value?.plan
    }

    fun change(number: FourNumber, percent: Int) {
        editing = editing?.with(number, percent) ?: editing
    }

    fun cancelPlan() {
        editing = null
    }

    fun savePlan() {
        val plan = editing ?: return
        val from = state.value?.current?.period?.start ?: return
        viewModelScope.launch {
            repo.setPlan(plan, from)
            editing = null
        }
    }

    /** Says an account you called a bank is where money is put away: a broker's, or a savings account you don't spend from. */
    fun countAsSavings(accountId: String, isBroker: Boolean) {
        viewModelScope.launch { if (isBroker) ledger.setKind(accountId, AccountKind.Broker) else ledger.setCountsAs(accountId, CountsAs.Savings) }
    }
}
