package com.moneymatters.app.feature.quickadd

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.ledger.TransactionTags
import com.moneymatters.app.feature.transactions.EditEntryForm
import com.moneymatters.app.feature.transactions.editFormFor
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Holds one Quick Add entry in progress and posts it to the real ledger, following the onboarding wizard's shape. */
class QuickAddViewModel(
    private val repo: LedgerRepository,
    private val today: () -> LocalDate = LocalDate::now,
) : ViewModel() {

    var form by mutableStateOf(QuickAddForm.empty(today()))
    /** The day "Today" means in the form. */
    val currentDate: LocalDate get() = today()

    var isSaving by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set

    val snapshot: StateFlow<LedgerSnapshot?> =
        repo.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True once [form] has everything [save] needs: a payee, and a balanced set of postings. */
    fun canSave(): Boolean = form.payee.isNotBlank() && isBalanced(postingsFor(form))

    /** The entry being edited from its detail page, if any. */
    var editForm by mutableStateOf<EditEntryForm?>(null)
    var editError by mutableStateOf<String?>(null)
        private set
    var deleteError by mutableStateOf<String?>(null)
        private set

    fun clearDeleteError() {
        deleteError = null
    }

    /** Permanently removes a Draft transaction through [LedgerRepository.deleteDraft]. */
    fun deleteDraft(transactionId: String, onDeleted: () -> Unit) {
        if (isSaving) return
        viewModelScope.launch {
            isSaving = true
            deleteError = null
            try {
                repo.deleteDraft(transactionId)
                onDeleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                deleteError = e.message ?: "Couldn't delete the draft."
            } finally {
                isSaving = false
            }
        }
    }

    /** Why the last reversal was refused, shown on the entry's detail page. */
    var reverseError by mutableStateOf<String?>(null)
        private set

    /** Posts the equal and opposite entry for a Reconciled transaction through [LedgerRepository.reverse]. */
    fun reverse(transactionId: String, onReversed: () -> Unit) {
        if (isSaving) return
        viewModelScope.launch {
            isSaving = true
            reverseError = null
            try {
                repo.reverse(transactionId, "Reversed from its detail page")
                onReversed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reverseError = e.message ?: "Couldn't reverse this entry."
            } finally {
                isSaving = false
            }
        }
    }

    fun clearReverseError() {
        reverseError = null
    }

    fun startEdit(transactionId: String) {
        editError = null
        viewModelScope.launch { editForm = editFormFor(repo.snapshot().first(), transactionId) }
    }

    fun cancelEdit() {
        editForm = null
        editError = null
    }

    /** Writes the edit through [LedgerRepository.edit]; its refusals (closed month, investment entry) show as [editError]. [post] also posts a draft. */
    fun saveEdit(post: Boolean = false, onSaved: () -> Unit) {
        val form = editForm ?: return
        if (!form.canSave || isSaving) return
        viewModelScope.launch {
            isSaving = true
            editError = null
            try {
                repo.edit(
                    transactionId = form.transactionId,
                    date = requireNotNull(form.date),
                    payee = form.payee.trim(),
                    postings = form.postings(),
                    memo = form.note.trim().ifBlank { null },
                    tags = form.tags,
                    post = post,
                )
                editForm = null
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                editError = e.message ?: "Couldn't save the change."
            } finally {
                isSaving = false
            }
        }
    }

    /** Called as the page opens. An entry nobody has started is dated today, even if the app has been open since yesterday. */
    fun start() {
        val untouched = form.amount.value == 0L && form.payee.isBlank() && form.note.isBlank() && form.splits.isEmpty()
        if (untouched) form = form.copy(date = today())
    }

    /** Opens the form on moving [amount] to [toAccountId], from wherever the last transfer came from. */
    fun startTransfer(amount: Paise, toAccountId: String?) {
        form = QuickAddForm.empty(today()).copy(kind = EntryKind.Transfer, amount = amount, toAccountId = toAccountId)
    }

    fun reset() {
        form = QuickAddForm.empty(today())
        saveFailed = false
    }

    fun save(asDraft: Boolean, onSaved: () -> Unit) {
        if (!canSave() || isSaving) return
        val postings = postingsFor(form)
        viewModelScope.launch {
            isSaving = true
            saveFailed = false
            try {
                repo.postTransaction(
                    date = form.date,
                    payee = form.payee.trim(),
                    postings = postings,
                    memo = form.note.trim().ifBlank { null },
                    status = if (asDraft) TransactionStatus.Draft else TransactionStatus.Posted,
                    tags = TransactionTags(form.decision, form.plan, form.paymentMethod),
                )
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                saveFailed = true
            } finally {
                isSaving = false
            }
        }
    }
}
