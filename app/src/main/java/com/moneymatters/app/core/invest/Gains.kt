package com.moneymatters.app.core.invest

import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import java.time.LocalDate

/** [Slab] is a gain taxed at the investor's slab rate with no long/short distinction (debt funds bought after the cutoff). */
enum class GainTerm { Short, Long, Slab }

/**
 * How long a holding must be kept before a gain counts as long-term. The number of months is tax
 * data (versioned per tax year, and different for listed equity and other assets), so callers pass it in.
 */
data class HoldingPeriodRule(val longTermAfterMonths: Int)

/** Long-term only once held for *more than* the rule's months; exactly on the anniversary is still short-term. */
fun gainTerm(acquiredOn: LocalDate, soldOn: LocalDate, rule: HoldingPeriodRule): GainTerm =
    if (soldOn.isAfter(acquiredOn.plusMonths(rule.longTermAfterMonths.toLong()))) GainTerm.Long else GainTerm.Short

/** The term of a lot bought on [acquiredOn] and sold on [soldOn]. */
fun TaxTreatment.termOf(acquiredOn: LocalDate, soldOn: LocalDate): GainTerm =
    if (slabFrom != null && !acquiredOn.isBefore(slabFrom)) GainTerm.Slab else gainTerm(acquiredOn, soldOn, rule)

data class GainBucket(val term: GainTerm, val gain: Paise)

/** A consumed lot with the date it was bought, which sets the term of its share of the gain. */
data class DatedConsumption(
    val consumption: Consumption,
    val acquiredOn: LocalDate,
    /** What these units were worth on 31 January 2018, if they were held then and the value has been entered. */
    val fmv2018: Paise? = null,
)

/**
 * Splits a sale's gain (proceeds − cost) into short- and long-term buckets. Proceeds are shared
 * across the consumed lots by units, the last lot taking the rounding remainder, so the buckets always
 * add up to exactly proceeds − total cost. Lots bought on or after the treatment's `slabFrom` (debt funds) go to the
 * [GainTerm.Slab] bucket. Buckets with a zero gain are omitted.
 *
 * Shares and equity funds held since before the treatment's `grandfatheredBefore` are taxed on a lifted cost: the higher of
 * what was paid and the lower of the 31 January 2018 value and the sale value. Then the buckets add up to the taxable gain, which is
 * less than the money made.
 */
fun splitGain(
    proceeds: Paise,
    consumed: List<DatedConsumption>,
    soldOn: LocalDate,
    treatment: TaxTreatment,
): List<GainBucket> {
    require(consumed.isNotEmpty()) { "A sale consumes at least one lot" }
    val totalUnits = consumed.fold(Units.Zero) { acc, c -> acc + c.consumption.units }
    var allocated = Paise.Zero
    val gains = HashMap<GainTerm, Long>()
    consumed.forEachIndexed { index, dated ->
        val share = if (index == consumed.lastIndex) proceeds - allocated else proRata(proceeds, dated.consumption.units, totalUnits)
        allocated += share
        val term = treatment.termOf(dated.acquiredOn, soldOn)
        gains[term] = (gains[term] ?: 0) + (share - taxCost(dated, share, treatment)).value
    }
    return GainTerm.entries.mapNotNull { term -> gains[term]?.takeIf { it != 0L }?.let { GainBucket(term, Paise(it)) } }
}

private fun taxCost(dated: DatedConsumption, saleValue: Paise, treatment: TaxTreatment): Paise {
    val paid = dated.consumption.cost
    val fmv = dated.fmv2018 ?: return paid
    if (treatment.grandfatheredBefore == null || !dated.acquiredOn.isBefore(treatment.grandfatheredBefore)) return paid
    return Paise(maxOf(paid.value, minOf(fmv.value, saleValue.value)))
}
