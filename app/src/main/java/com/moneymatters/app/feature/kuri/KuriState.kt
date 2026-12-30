package com.moneymatters.app.feature.kuri

import androidx.compose.runtime.Immutable
import com.moneymatters.app.core.kuri.KuriEntity
import com.moneymatters.app.core.kuri.KuriNumberEntity
import com.moneymatters.app.core.kuri.KuriPaymentEntity
import com.moneymatters.app.core.kuri.splitHeld
import com.moneymatters.app.core.kuri.standingIds
import com.moneymatters.app.core.kuri.unpaidWeeks
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.parseRupees
import java.time.LocalDate

/** In the order they are shown. A number passed on isn't held any more. */
enum class NumberStatus { Waiting, PaidOut, PassedOn }

@Immutable
data class KuriNumber(val id: String, val label: String, val status: NumberStatus, val fee: Paise, val on: LocalDate?, /** The number given or taken in the swap. */ val swappedWith: String? = null)

@Immutable
data class KuriRow(
    val terms: KuriEntity,
    val name: String,
    val payFromName: String,
    val numbers: List<KuriNumber>,
    /** Weeks not paid, earliest first. */
    val unpaid: List<Int>,
    val balance: Paise,
    val today: LocalDate,
) {
    val accountId: String get() = terms.accountId
    val weekly: Paise get() = Paise(terms.weeklyPaise * held)
    val week: Int get() = terms.weekOn(today)

    /** Unpaid weeks whose day has come. */
    val due: List<Int> get() = unpaid.filter { !terms.dueOn(it).isAfter(today) }
    val next: Int? get() = unpaid.firstOrNull()
    val waiting: Int get() = numbers.count { it.status == NumberStatus.Waiting }
    val held: Int get() = numbers.count { it.status != NumberStatus.PassedOn }
    val fees: Paise get() = Paise(numbers.sumOf { it.fee.value })
    val isFinished: Boolean get() = unpaid.isEmpty() && waiting == 0
}

@Immutable
data class KuriState(val rows: List<KuriRow>) {
    val fees: Paise get() = Paise(rows.sumOf { it.fees.value })
    val waiting: Int get() = rows.sumOf { it.waiting }
}

fun buildKuris(kuris: List<KuriEntity>, numbers: List<KuriNumberEntity>, payments: List<KuriPaymentEntity>, ledger: LedgerSnapshot, today: LocalDate): KuriState {
    val names = ledger.accounts.associate { it.id to it.name }
    val standing = standingIds(ledger)
    val dates = ledger.transactions.associate { it.id to LocalDate.parse(it.date) }
    val booked = ledger.transactions.filter { it.status != com.moneymatters.app.core.ledger.TransactionStatus.Draft }.map { it.id }.toSet()
    // The fee as its entry has it now, in case it was corrected.
    val credited = ledger.postings.filter { it.transactionId in standing }.groupBy { it.transactionId }.mapValues { (_, legs) -> legs.sumOf { it.creditPaise ?: 0L } }
    return KuriState(
        kuris.mapNotNull { k ->
            val name = names[k.accountId] ?: return@mapNotNull null
            KuriRow(
                k, name, names[k.payFromAccountId] ?: "Missing account",
                splitHeld(numbers.filter { it.accountId == k.accountId }, standing).let { (held, gone) ->
                    val labels = (held + gone).associate { it.id to it.label }
                    val replacedBy = (held + gone).filter { it.inPlaceOf != null }.associate { it.inPlaceOf to it.label }
                    (held + gone).map { n ->
                    val fee = n.feeTransactionId?.takeIf { it in standing }
                    val payout = n.payoutTransactionId?.takeIf { it in standing }
                    val status = if (n in gone) NumberStatus.PassedOn else if (n.paidOutBefore || payout != null) NumberStatus.PaidOut else NumberStatus.Waiting
                    KuriNumber(n.id, n.label, status, Paise(credited[fee] ?: 0L), dates[payout ?: fee], if (n in gone) replacedBy[n.id] else labels[n.inPlaceOf])
                    }
                }.sortedWith(compareBy({ it.status }, { it.label.toLongOrNull() ?: Long.MAX_VALUE }, { it.label })),
                unpaidWeeks(k, payments, standing),
                Paise(ledger.postings.filter { it.accountId == k.accountId && it.transactionId in booked }.sumOf { (it.debitPaise ?: 0L) - (it.creditPaise ?: 0L) }),
                today,
            )
        }.sortedWith(compareBy({ it.isFinished }, { it.name.lowercase() })),
    )
}

/** What is typed on the "Add a kuri" page. */
data class KuriForm(
    val editingAccountId: String? = null,
    val name: String = "",
    val weeklyText: String = "",
    val weeksText: String = "",
    val numbersText: String = "",
    val firstWeekToOrganisers: Boolean = true,
    /** Blank uses [suggestedPayout]. */
    val payoutText: String = "",
    val startDate: LocalDate,
    /** Null means every week that has come so far. */
    val weeksPaidText: String? = null,
    val paidOut: Set<String> = emptySet(),
    val payFromId: String? = null,
    val feeText: String = "",
    val feeDropText: String = "",
    val feeEveryText: String = "",
) {
    val weekly: Paise? get() = parseRupees(weeklyText)?.takeIf { it.value > 0 }
    val weeks: Int? get() = weeksText.trim().toIntOrNull()?.takeIf { it in 2..520 }
    val labels: List<String> get() = numbersText.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** What a number pays in and gets back, when nothing else is kept. */
    val suggestedPayout: Paise? get() = weekly?.let { w -> weeks?.let { Paise(w.value * (it - if (firstWeekToOrganisers) 1 else 0)) } }
    val payout: Paise? get() = if (payoutText.isBlank()) suggestedPayout else parseRupees(payoutText)?.takeIf { it.value > 0 }

    fun weeksPaid(today: LocalDate): Int? {
        val total = weeks ?: return null
        val text = weeksPaidText ?: return usualWeeksPaid(today)
        return if (text.isBlank()) 0 else text.trim().toIntOrNull()?.takeIf { it in 0..total }
    }

    /** Weeks whose day is past; today's may still be waiting to be paid. */
    private fun usualWeeksPaid(today: LocalDate): Int = terms("", 0)?.let { k -> (1..k.weeks).count { k.dueOn(it).isBefore(today) } } ?: 0

    private fun terms(payFrom: String, before: Int): KuriEntity? = KuriEntity(
        "", weekly?.value ?: return null, weeks ?: return null, startDate.toString(), firstWeekToOrganisers, payout?.value ?: return null, before, payFrom,
        feePaise = fee?.value ?: 0L, feeDropPaise = feeDrop?.value ?: 0L, feeDropEvery = feeEvery,
    )

    val fee: Paise? get() = if (feeText.isBlank()) Paise.Zero else parseRupees(feeText)
    val feeDrop: Paise? get() = if (feeDropText.isBlank()) Paise.Zero else parseRupees(feeDropText)
    val feeEvery: Int get() = feeEveryText.trim().toIntOrNull()?.takeIf { it > 0 } ?: 0

    fun toTerms(today: LocalDate): KuriEntity? = payFromId?.let { terms(it, weeksPaid(today) ?: return null) }

    fun canSave(today: LocalDate): Boolean = payFromId != null && fee != null && feeDrop != null &&
        (editingAccountId != null || name.isNotBlank() && labels.isNotEmpty() && toTerms(today) != null)
}
