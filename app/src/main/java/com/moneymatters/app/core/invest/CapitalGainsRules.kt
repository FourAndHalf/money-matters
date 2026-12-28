package com.moneymatters.app.core.invest

import android.content.Context
import com.moneymatters.app.core.money.Paise
import java.time.LocalDate
import org.json.JSONObject

private const val RULES_ASSET = "tax/capital_gains.json"

/** Flat rates (basis points) and the yearly long-term exemption for listed-equity gains. */
data class EquityTax(val shortTermBps: Int, val longTermBps: Int, val longTermExemption: Paise)

/**
 * How one holding's lots are taxed when sold on a given date: how long a lot must be held to be long-term, the purchase
 * date from which its lots are always taxed at slab rate, and the date before which a lot's cost may be lifted to its
 * 31 January 2018 value ([DatedConsumption.fmv2018]).
 */
data class TaxTreatment(val rule: HoldingPeriodRule, val slabFrom: LocalDate? = null, val grandfatheredBefore: LocalDate? = null)

/**
 * Capital gains rules, read from versioned data (`assets/tax/capital_gains.json`) rather than
 * written into code: each entry applies to sales on or after its `effectiveFrom` date.
 */
class CapitalGainsRules(private val entries: List<Entry>, private val stampDuty: List<StampDuty> = emptyList()) {
    data class Entry(
        val effectiveFrom: LocalDate,
        /** Shares, equity-oriented funds and listed bonds. */
        val listedMonths: Int,
        /** Everything else. */
        val otherMonths: Int,
        /** Debt fund units bought on or after this date are taxed at slab rate, with no long-term treatment. */
        val debtSlabFrom: LocalDate? = null,
        val equityShortTermBps: Int = 0,
        val equityLongTermBps: Int = 0,
        val equityLongTermExemption: Paise = Paise.Zero,
        /** The same cutoff for gold, silver and overseas funds, while the wider definition of a debt fund was in force. */
        val otherFundSlabFrom: LocalDate? = null,
        /** Exchange-traded funds that aren't equity-oriented. */
        val listedFundUnitMonths: Int = otherMonths,
        /** Null when long-term gains on other assets can't be estimated (their tax depended on indexed cost). */
        val otherLongTermBps: Int? = null,
        val grandfatheredBefore: LocalDate? = null,
        val cessBps: Int = 0,
        val lossCarryForwardYears: Int = 8,
        /** The law these figures come from, in words fit to show. */
        val basis: String? = null,
    )

    /** Stamp duty on fund purchases from [effectiveFrom], in rupees per million. */
    data class StampDuty(val effectiveFrom: LocalDate, val perMillion: Int)

    init {
        require(entries.isNotEmpty()) { "At least one capital gains rule is required" }
    }

    /** The entry in force for a sale on [date]; a date before the first entry uses the first. */
    fun on(date: LocalDate): Entry =
        entries.filter { !it.effectiveFrom.isAfter(date) }.maxByOrNull { it.effectiveFrom }
            ?: entries.minBy { it.effectiveFrom }

    /** The rule for shares, equity-oriented funds and listed bonds sold on [saleDate]. */
    fun listedEquity(saleDate: LocalDate) = HoldingPeriodRule(on(saleDate).listedMonths)

    /** The rule for every other asset sold on [saleDate]. */
    fun other(saleDate: LocalDate) = HoldingPeriodRule(on(saleDate).otherMonths)

    /** Flat tax on listed-equity gains as in force on [date]; zero rates mean the data file has none for it. */
    fun equityTax(date: LocalDate): EquityTax = on(date).let { EquityTax(it.equityShortTermBps, it.equityLongTermBps, it.equityLongTermExemption) }

    /** How [holding]'s lots are taxed if sold on [saleDate]. The one place a holding's kind is turned into tax rules. */
    fun treatment(holding: HoldingEntity, saleDate: LocalDate): TaxTreatment {
        val e = on(saleDate)
        val slabFrom = when (holding.fundClass) {
            FundClass.Debt -> e.debtSlabFrom
            FundClass.Gold, FundClass.Overseas -> e.otherFundSlabFrom
            else -> null
        }
        return when {
            holding.isEquityOriented -> TaxTreatment(HoldingPeriodRule(e.listedMonths), grandfatheredBefore = e.grandfatheredBefore)
            holding.instrument == Instrument.Bond -> TaxTreatment(HoldingPeriodRule(e.listedMonths))
            holding.instrument == Instrument.Stock -> TaxTreatment(HoldingPeriodRule(e.listedFundUnitMonths), slabFrom)
            else -> TaxTreatment(HoldingPeriodRule(e.otherMonths), slabFrom)
        }
    }

    /** What is left of [amount] to buy fund units with on [date], after stamp duty (rounded to the nearest paisa). */
    fun afterStampDuty(amount: Paise, date: LocalDate): Paise {
        val perMillion = stampDuty.filter { !it.effectiveFrom.isAfter(date) }.maxByOrNull { it.effectiveFrom }?.perMillion ?: return amount
        return amount - Paise((amount.value * perMillion + 500_000) / 1_000_000)
    }

    companion object {
        fun parse(json: String): CapitalGainsRules {
            val root = JSONObject(json)
            val array = root.getJSONArray("capitalGains")
            fun JSONObject.date(key: String) = optString(key).takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
            val entries = (0 until array.length()).map {
                val e = array.getJSONObject(it)
                val other = e.getInt("otherLongTermMonths")
                Entry(
                    effectiveFrom = LocalDate.parse(e.getString("effectiveFrom")),
                    listedMonths = e.getInt("listedLongTermMonths"),
                    otherMonths = other,
                    debtSlabFrom = e.date("debtFundSlabTaxedFrom"),
                    equityShortTermBps = e.optInt("equityShortTermBps", 0),
                    equityLongTermBps = e.optInt("equityLongTermBps", 0),
                    equityLongTermExemption = Paise(e.optLong("equityLongTermExemptionPaise", 0)),
                    otherFundSlabFrom = e.date("otherFundSlabTaxedFrom"),
                    listedFundUnitMonths = e.optInt("listedFundUnitLongTermMonths", other),
                    otherLongTermBps = if (e.has("otherLongTermBps")) e.getInt("otherLongTermBps") else null,
                    grandfatheredBefore = e.date("grandfatheredBefore"),
                    cessBps = e.optInt("cessBps", 0),
                    lossCarryForwardYears = e.optInt("lossCarryForwardYears", 8),
                    basis = e.optString("basis").takeIf { s -> s.isNotEmpty() },
                )
            }
            val duty = root.optJSONArray("fundPurchaseStampDuty")
            return CapitalGainsRules(
                entries,
                (0 until (duty?.length() ?: 0)).map { i -> duty!!.getJSONObject(i).let { StampDuty(LocalDate.parse(it.getString("effectiveFrom")), it.getInt("perMillion")) } },
            )
        }

        fun load(context: Context): CapitalGainsRules =
            parse(context.assets.open(RULES_ASSET).bufferedReader().use { it.readText() })
    }
}
