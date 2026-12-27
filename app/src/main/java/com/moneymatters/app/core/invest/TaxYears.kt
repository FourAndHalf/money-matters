package com.moneymatters.app.core.invest

import com.moneymatters.app.core.money.Paise
import java.time.LocalDate

/**
 * One financial year of realised gains after setting losses off, with the equity exemption and an estimate of the tax.
 * The four results are after set-off; a negative one is a loss with nothing left to offset, now carried forward.
 */
data class TaxYear(
    val year: Int,
    val equityShort: Paise,
    val equityLong: Paise,
    /** Short-term gains on everything else and debt-fund gains: taxed at the investor's slab rate, so never estimated. */
    val slab: Paise,
    /** Long-term gains on everything else. */
    val otherLong: Paise,
    /** The part of [otherLong] with no flat rate in the data, left out of [estimatedTax]. */
    val unratedLong: Paise,
    val exemptionUsed: Paise,
    val exemptionLimit: Paise,
    /** Tax at the flat rates with cess, before any surcharge or rebate. Leaves out [slab] and [unratedLong]. */
    val estimatedTax: Paise,
    /** Losses still to carry into later years: a short-term loss can offset any gain, a long-term loss only long-term gains. */
    val shortLossForward: Paise,
    val longLossForward: Paise,
)

private data class Loss(val year: Int, val amount: Long)

/** In the order a short-term loss is used: gains taxed at the highest known rate first, exempt-able equity gains last. */
private enum class Kind(val long: Boolean) { EquityShort(false), Slab(false), OtherLong(true), EquityLong(true) }

/** Gains of one [kind] sold while one rate was in force. A year in which the rate changed has two. */
private class Pool(val kind: Kind, val bps: Int?, var amount: Long)

/**
 * Works through each year in order, as the Act does: losses in the year are set off against the year's own gains, then
 * losses brought forward are used, oldest first, then the exemption is taken off long-term equity gains, and each gain is taxed
 * at the rate in force **on the day it was sold**. A long-term loss only ever offsets long-term gains; a short-term loss
 * offsets any gain. Long-term losses are used first because they can be used in fewer places. The exemption is the one
 * in force at the year's end. A loss not used is carried on until it expires.
 */
fun taxYears(sales: List<RealisedSale>, rules: CapitalGainsRules): List<TaxYear> {
    var shortLosses = listOf<Loss>()
    var longLosses = listOf<Loss>()
    return sales.groupBy { it.financialYear }.toSortedMap().map { (year, inYear) ->
        val end = rules.on(LocalDate.of(year + 1, 3, 31))
        shortLosses = shortLosses.filter { year - it.year <= end.lossCarryForwardYears }
        longLosses = longLosses.filter { year - it.year <= end.lossCarryForwardYears }

        val pools = pools(inYear, rules)
        fun targets(long: Boolean, first: Kind? = null) = pools.filter { it.amount > 0 && (!long || it.kind.long) }
            .sortedWith(compareBy<Pool> { it.kind != first }.thenBy { it.kind.ordinal }.thenByDescending { it.bps ?: Int.MAX_VALUE })

        // The year's own losses, within their own kind first.
        for (loss in pools.filter { it.amount < 0 }.sortedByDescending { it.kind.long }) {
            for (gain in targets(loss.kind.long, first = loss.kind)) {
                val used = minOf(-loss.amount, gain.amount)
                loss.amount += used
                gain.amount -= used
            }
        }

        fun useBroughtForward(losses: List<Loss>, long: Boolean): List<Loss> = losses.sortedBy { it.year }.map { loss ->
            var left = loss.amount
            for (gain in targets(long)) {
                val used = minOf(left, gain.amount)
                left -= used
                gain.amount -= used
            }
            loss.copy(amount = left)
        }.filter { it.amount > 0 }
        longLosses = useBroughtForward(longLosses, long = true)
        shortLosses = useBroughtForward(shortLosses, long = false)
        fun unused(long: Boolean) = -pools.filter { it.kind.long == long && it.amount < 0 }.sumOf { it.amount }
        if (unused(true) > 0) longLosses = longLosses + Loss(year, unused(true))
        if (unused(false) > 0) shortLosses = shortLosses + Loss(year, unused(false))

        // The exemption goes to the highest-taxed long-term equity gain first.
        var exemption = end.equityLongTermExemption.value
        var tax = 0L // in 1/10,000 paise
        for (pool in pools.filter { it.amount > 0 }.sortedByDescending { it.bps ?: 0 }) {
            val exempt = if (pool.kind == Kind.EquityLong) minOf(exemption, pool.amount).also { exemption -= it } else 0L
            tax += (pool.amount - exempt) * (pool.bps ?: 0)
        }
        fun net(kind: Kind) = pools.filter { it.kind == kind }.sumOf { it.amount }
        TaxYear(
            year = year,
            equityShort = Paise(net(Kind.EquityShort)), equityLong = Paise(net(Kind.EquityLong)),
            slab = Paise(net(Kind.Slab)), otherLong = Paise(net(Kind.OtherLong)),
            unratedLong = Paise(pools.filter { it.kind == Kind.OtherLong && it.bps == null && it.amount > 0 }.sumOf { it.amount }),
            exemptionUsed = Paise(end.equityLongTermExemption.value - exemption), exemptionLimit = end.equityLongTermExemption,
            estimatedTax = Paise((tax / 10_000 * (10_000 + end.cessBps) + 5_000) / 10_000),
            shortLossForward = Paise(shortLosses.sumOf { it.amount }), longLossForward = Paise(longLosses.sumOf { it.amount }),
        )
    }
}

private fun pools(sales: List<RealisedSale>, rules: CapitalGainsRules): List<Pool> {
    val pools = LinkedHashMap<Pair<Kind, Int?>, Pool>()
    for (sale in sales) {
        val rate = rules.on(sale.date)
        for (bucket in sale.buckets) {
            val (kind, bps) = when {
                bucket.term == GainTerm.Slab || (!sale.equity && bucket.term == GainTerm.Short) -> Kind.Slab to null
                !sale.equity -> Kind.OtherLong to rate.otherLongTermBps
                bucket.term == GainTerm.Short -> Kind.EquityShort to rate.equityShortTermBps
                else -> Kind.EquityLong to rate.equityLongTermBps
            }
            pools.getOrPut(kind to bps) { Pool(kind, bps, 0) }.amount += bucket.gain.value
        }
    }
    return pools.values.toList()
}

/** The extra tax this year if [sale] were made on top of what has already been sold. Below zero when a loss would bring it down; what has no known rate adds nothing. */
fun addedTax(sale: RealisedSale, sales: List<RealisedSale>, rules: CapitalGainsRules): Paise {
    fun taxOf(list: List<RealisedSale>) = taxYears(list, rules).firstOrNull { it.year == sale.financialYear }?.estimatedTax ?: Paise.Zero
    return taxOf(sales + sale) - taxOf(sales)
}
