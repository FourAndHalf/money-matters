package com.moneymatters.app.feature.kuri

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moneymatters.app.core.kuri.KuriRepository
import com.moneymatters.app.core.ledger.AccountEntity
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.parseRupees
import com.moneymatters.app.feature.recurring.toPlainRupees
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Kuris: paying the week, and what happens when a number is drawn. */
class KuriViewModel(
    private val repo: KuriRepository,
    ledger: LedgerRepository,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {
    val state: StateFlow<KuriState?> = combine(repo.kuris(), repo.numbers(), repo.payments(), ledger.snapshot()) { k, n, p, s -> buildKuris(k, n, p, s, today()) }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val payFromAccounts: StateFlow<List<AccountEntity>> = ledger.accounts()
        .map { list -> list.filter { it.type == AccountType.Asset && !it.isArchived && (it.kind == AccountKind.Bank || it.kind == AccountKind.Cash) }.sortedBy { it.name.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val currentDate: LocalDate get() = today()
    var form by mutableStateOf<KuriForm?>(null)
    var openAccountId by mutableStateOf<String?>(null)
    /** The number whose actions are showing. */
    var pickedNumberId by mutableStateOf<String?>(null)
        private set
    var date by mutableStateOf(today())
    var feeText by mutableStateOf("")
    /** The number got in return for one passed on. */
    var newNumberText by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
        private set
    private var isWorking = false

    fun startNew() {
        error = null
        form = KuriForm(startDate = today())
    }

    fun startEdit() {
        val k = open() ?: return
        error = null
        form = KuriForm(
            editingAccountId = k.accountId, name = k.name, startDate = LocalDate.parse(k.terms.startDate), payFromId = k.terms.payFromAccountId,
            feeText = k.terms.feePaise.text(), feeDropText = k.terms.feeDropPaise.text(), feeEveryText = k.terms.feeDropEvery.takeIf { it > 0 }?.toString().orEmpty(),
        )
    }

    private fun Long.text() = if (this > 0) Paise(this).toPlainRupees() else ""

    fun open(accountId: String) {
        error = null
        pickedNumberId = null
        date = today()
        openAccountId = accountId
    }

    fun back() {
        error = null
        if (form != null) form = null else openAccountId = null
    }

    /** Shows or hides a number's actions, with the fee its kuri usually pays this week filled in. */
    fun pick(numberId: String) {
        error = null
        pickedNumberId = if (pickedNumberId == numberId) null else numberId
        feeText = open()?.let { it.terms.feeIn(it.week).value.text() }.orEmpty()
        newNumberText = ""
        date = today()
    }

    fun save() {
        val f = form ?: return
        if (!f.canSave(today())) return
        launch {
            if (f.editingAccountId != null) {
                repo.update(f.editingAccountId, f.payFromId!!, f.fee!!, f.feeDrop!!, f.feeEvery)
            } else {
                openAccountId = repo.add(f.name, f.toTerms(today())!!, f.labels, f.paidOut intersect f.labels.toSet(), today())
            }
            form = null
        }
    }

    fun pay(count: Int) = openAccountId?.let { id -> launch { repo.payWeeks(id, count, date) } }

    fun received() = pickedNumberId?.let { id -> launch { repo.receivePayout(id, date); pickedNumberId = null } }

    fun passOn() {
        val id = pickedNumberId ?: return
        val fee = parseRupees(feeText)?.takeIf { it.value > 0 } ?: return
        val label = newNumberText.trim().ifEmpty { return }
        launch { repo.passOn(id, label, fee, date); pickedNumberId = null }
    }

    fun remove() = openAccountId?.let { id ->
        launch {
            repo.remove(id)
            form = null
            openAccountId = null
        }
    }

    private fun open(): KuriRow? = state.value?.rows?.firstOrNull { it.accountId == openAccountId }

    /** One at a time, so a second tap can't pay a second week. */
    private fun launch(block: suspend () -> Unit) {
        if (isWorking) return
        isWorking = true
        viewModelScope.launch {
            try {
                block()
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                error = e.message
            } catch (e: IllegalStateException) {
                error = e.message
            } catch (_: Exception) {
                error = "Something went wrong."
            } finally {
                isWorking = false
            }
        }
    }
}
