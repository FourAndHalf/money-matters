package com.moneymatters.app.core.invest

import com.moneymatters.app.core.money.Paise
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * What one fixed deposit is worth on a day. [postedInterest] is what the ledger already holds (its
 * balance above principal); [accruedInterest] is what has been earned to [asOf]. The difference,
 * [unposted], is real money earned but not yet booked, so net worth adds it.
 */
data class DepositValuation(
    val deposit: FixedDepositEntity,
    val postedInterest: Paise,
    val accruedInterest: Paise,
    val maturityValue: Paise,
    val breakProceeds: Paise,
    val breakPenalty: Paise,
    val daysToMaturity: Long,
    val isClosed: Boolean,
) {
    val principal: Paise get() = Paise(deposit.principalPaise)
    val unposted: Paise get() = if (isClosed) Paise.Zero else accruedInterest - postedInterest

    /** Principal plus everything earned so far; zero once closed. */
    val value: Paise get() = if (isClosed) Paise.Zero else principal + accruedInterest
}

/**
 * Interest earned from the start to [asOf]. From the day a statement confirmed the value, that value is the starting
 * point; before it, or without one, interest is worked out from the principal.
 */
fun FixedDepositEntity.interestTo(asOf: LocalDate): Paise {
    val principal = Paise(principalPaise)
    val maturity = LocalDate.parse(maturityDate)
    val confirmed = confirmedOn?.let(LocalDate::parse)?.takeIf { !asOf.isBefore(it) }
        ?: return accruedInterest(principal, rateBps, compounding, LocalDate.parse(startDate), asOf, maturity)
    val value = Paise(requireNotNull(confirmedValuePaise))
    return value - principal + accruedInterest(value, rateBps, compounding, confirmed, asOf, maturity)
}

/** What breaking the deposit on [date] pays: its value that day less what the lower rate costs over the days held. */
fun FixedDepositEntity.breakOn(date: LocalDate): BreakValue {
    val principal = Paise(principalPaise)
    val penalty = breakValue(principal, rateBps, compounding, LocalDate.parse(startDate), LocalDate.parse(maturityDate), date, penaltyBps).penalty
    return BreakValue(principal + interestTo(date) - penalty, penalty)
}

/** [ledgerBalance] is the deposit account's booked balance: principal plus interest posted so far. */
fun depositValuation(deposit: FixedDepositEntity, ledgerBalance: Paise, asOf: LocalDate): DepositValuation {
    val principal = Paise(deposit.principalPaise)
    val maturity = LocalDate.parse(deposit.maturityDate)
    val broken = deposit.breakOn(asOf)
    return DepositValuation(
        deposit = deposit,
        postedInterest = ledgerBalance - principal,
        accruedInterest = deposit.interestTo(asOf),
        maturityValue = principal + deposit.interestTo(maturity),
        breakProceeds = broken.proceeds,
        breakPenalty = broken.penalty,
        daysToMaturity = ChronoUnit.DAYS.between(asOf, maturity),
        isClosed = deposit.closedOn != null,
    )
}
