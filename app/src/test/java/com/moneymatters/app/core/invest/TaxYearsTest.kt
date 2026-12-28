package com.moneymatters.app.core.invest

import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.rupees
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TaxYearsTest {

    private val rules = CapitalGainsRules(
        listOf(
            CapitalGainsRules.Entry(LocalDate.of(2018, 4, 1), 12, 24, null, 1500, 1000, 1_00_000.rupees),
            CapitalGainsRules.Entry(LocalDate.of(2024, 7, 23), 12, 24, null, 2000, 1250, 1_25_000.rupees),
        ),
    )

    private fun sale(year: Int, term: GainTerm, gain: Long, equity: Boolean = true, id: String = "t$year$term$gain") = RealisedSale(
        transactionId = id, holdingId = "h", date = LocalDate.of(year, 6, 1), units = Units.whole(1),
        proceeds = (1_000 + gain).rupees, cost = 1_000.rupees, buckets = listOf(GainBucket(term, gain.rupees)), equity = equity,
    )

    private fun years(vararg sales: RealisedSale) = taxYears(sales.toList(), rules).associateBy { it.year }

    @Test fun `long-term gain is taxed above the exemption and short-term at its flat rate`() {
        val y = years(sale(2025, GainTerm.Long, 3_00_000), sale(2025, GainTerm.Short, 1_00_000)).getValue(2025)
        assertEquals(1_25_000.rupees, y.exemptionUsed)
        assertEquals((1_75_000 * 125 / 1000 + 20_000).rupees, y.estimatedTax) // 21,875 + 20,000
    }

    @Test fun `the rates in force on the year's last day apply`() {
        val old = years(sale(2019, GainTerm.Long, 2_00_000), sale(2019, GainTerm.Short, 1_00_000)).getValue(2019)
        assertEquals(1_00_000.rupees, old.exemptionUsed)
        assertEquals((10_000 + 15_000).rupees, old.estimatedTax) // 10% of 1L above 1L, 15% of 1L
    }

    @Test fun `a short-term loss in the same year offsets a long-term gain`() {
        val y = years(sale(2025, GainTerm.Short, -50_000), sale(2025, GainTerm.Long, 2_00_000)).getValue(2025)
        assertEquals(0.rupees, y.equityShort)
        assertEquals(1_50_000.rupees, y.equityLong)
        assertEquals((25_000 * 125 / 1000).rupees, y.estimatedTax)
    }

    @Test fun `a long-term loss brought forward offsets later long-term gain and then is used up`() {
        val all = years(sale(2024, GainTerm.Long, -1_00_000), sale(2025, GainTerm.Long, 3_00_000))
        assertEquals(1_00_000.rupees, all.getValue(2024).longLossForward)
        val y = all.getValue(2025)
        assertEquals(2_00_000.rupees, y.equityLong)
        assertEquals(0.rupees, y.longLossForward)
        assertEquals((75_000 * 125 / 1000).rupees, y.estimatedTax)
    }

    @Test fun `a long-term loss never offsets a short-term gain and stays carried`() {
        val all = years(sale(2024, GainTerm.Long, -1_00_000), sale(2025, GainTerm.Short, 50_000))
        val y = all.getValue(2025)
        assertEquals(50_000.rupees, y.equityShort)
        assertEquals(10_000.rupees, y.estimatedTax)
        assertEquals(1_00_000.rupees, y.longLossForward)
    }

    @Test fun `a short-term loss brought forward can offset either kind of gain`() {
        val y = years(sale(2024, GainTerm.Short, -80_000), sale(2025, GainTerm.Short, 30_000), sale(2025, GainTerm.Long, 2_00_000)).getValue(2025)
        assertEquals(0.rupees, y.equityShort)
        assertEquals(1_50_000.rupees, y.equityLong) // 50,000 of the loss is left for the long-term gain
        assertEquals(0.rupees, y.shortLossForward)
    }

    @Test fun `a loss expires after eight years`() {
        val all = years(sale(2017, GainTerm.Long, -1_00_000), sale(2026, GainTerm.Long, 1_00_000))
        assertEquals(1_00_000.rupees, all.getValue(2026).equityLong)
    }

    @Test fun `other assets are kept apart, and what has no known rate is left out of the estimate`() {
        assertEquals(emptyList<TaxYear>(), taxYears(emptyList(), rules))
        val y = years(sale(2025, GainTerm.Long, 50_000), sale(2025, GainTerm.Long, 9_00_000, equity = false), sale(2025, GainTerm.Slab, 40_000, equity = false), sale(2025, GainTerm.Short, 10_000, equity = false)).getValue(2025)
        assertEquals(50_000.rupees, y.equityLong)
        assertEquals(9_00_000.rupees, y.otherLong)
        assertEquals(50_000.rupees, y.slab) // debt funds and other short-term gains
        assertEquals(9_00_000.rupees, y.unratedLong) // these rules have no rate for it
        assertEquals(0.rupees, y.estimatedTax)
    }

    @Test fun `the data file carries the rates`() {
        val parsed = CapitalGainsRules.parse(java.io.File("src/main/assets/tax/capital_gains.json").readText())
        val now = parsed.equityTax(LocalDate.of(2026, 3, 31))
        assertEquals(2000, now.shortTermBps)
        assertEquals(1250, now.longTermBps)
        assertEquals(Paise(12_500_000), now.longTermExemption)
        assertEquals(1000, parsed.equityTax(LocalDate.of(2024, 3, 31)).longTermBps)
    }

    private val shipped = CapitalGainsRules.parse(java.io.File("src/main/assets/tax/capital_gains.json").readText())
    private fun on(date: LocalDate, term: GainTerm, gain: Long, equity: Boolean = true) =
        sale(date.year, term, gain, equity, id = "$date$term$gain$equity").copy(date = date)
    private fun shippedYears(vararg sales: RealisedSale) = taxYears(sales.toList(), shipped).associateBy { it.year }

    @Test fun `a long-term loss never offsets the same year's short-term gain`() {
        val y = years(sale(2025, GainTerm.Long, -1_00_000), sale(2025, GainTerm.Short, 60_000)).getValue(2025)
        assertEquals(60_000.rupees, y.equityShort)
        assertEquals(12_000.rupees, y.estimatedTax)
        assertEquals(1_00_000.rupees, y.longLossForward)
    }

    @Test fun `each sale is taxed at the rate of its own day when rates change mid-year`() {
        val y = shippedYears(on(LocalDate.of(2024, 6, 1), GainTerm.Short, 1_00_000), on(LocalDate.of(2024, 9, 1), GainTerm.Short, 1_00_000)).getValue(2024)
        assertEquals(Paise(36_400_00), y.estimatedTax) // 15,000 + 20,000, and 4% cess on both
    }

    @Test fun `the raised exemption covers the whole of 2024-25 and goes to the higher-taxed gain first`() {
        val y = shippedYears(on(LocalDate.of(2024, 6, 1), GainTerm.Long, 1_00_000), on(LocalDate.of(2024, 9, 1), GainTerm.Long, 1_00_000)).getValue(2024)
        assertEquals(1_25_000.rupees, y.exemptionUsed)
        assertEquals(Paise(7_800_00), y.estimatedTax) // 75,000 left at 10%, plus cess
    }

    @Test fun `long-term gains on other assets are taxed flat, with no exemption`() {
        val y = shippedYears(on(LocalDate.of(2026, 9, 1), GainTerm.Long, 1_00_000, equity = false)).getValue(2026)
        assertEquals(Paise(13_000_00), y.estimatedTax) // 12.5% and cess
        assertEquals(0.rupees, y.exemptionUsed)
        assertEquals(0.rupees, y.unratedLong)
    }

    @Test fun `a debt fund loss is short-term, so it offsets equity gains`() {
        val y = shippedYears(on(LocalDate.of(2026, 9, 1), GainTerm.Slab, -40_000, equity = false), on(LocalDate.of(2026, 9, 1), GainTerm.Short, 1_00_000)).getValue(2026)
        assertEquals(60_000.rupees, y.equityShort)
        assertEquals(0.rupees, y.slab)
    }

    @Test fun `a long-term equity loss offsets other long-term gains, and is used before a short-term one`() {
        val day = LocalDate.of(2026, 9, 1)
        val y = shippedYears(on(day, GainTerm.Long, -1_00_000), on(day, GainTerm.Short, -50_000), on(day, GainTerm.Long, 1_00_000, equity = false)).getValue(2026)
        assertEquals(0.rupees, y.otherLong)
        assertEquals(50_000.rupees, y.shortLossForward) // the more useful loss is the one kept
        assertEquals(0.rupees, y.longLossForward)
    }

    @Test fun `no gain or loss is lost in the set-off`() {
        val random = java.util.Random(7)
        repeat(200) {
            val sales = List(12) {
                val equity = random.nextBoolean()
                val terms = if (equity) listOf(GainTerm.Short, GainTerm.Long) else GainTerm.entries
                on(LocalDate.of(2023, 5, 1).plusDays(random.nextInt(1200).toLong()), terms[random.nextInt(terms.size)], random.nextInt(4_00_000) - 2_00_000L, equity).copy(transactionId = "t$it")
            }
            val all = taxYears(sales, shipped)
            val gained = sales.sumOf { it.gain.value }
            val taxed = all.sumOf { y -> listOf(y.equityShort, y.equityLong, y.slab, y.otherLong).sumOf { maxOf(it.value, 0) } }
            val last = all.last()
            assertEquals(gained, taxed - last.shortLossForward.value - last.longLossForward.value)
            assertEquals(true, all.all { it.estimatedTax.value >= 0 && it.exemptionUsed <= it.exemptionLimit })
        }
    }

    @Test fun `added tax counts the exemption already used and what a loss would save`() {
        val day = LocalDate.of(2026, 9, 1)
        val done = listOf(on(day, GainTerm.Long, 1_00_000), on(day, GainTerm.Short, 1_00_000))
        assertEquals(Paise(3_250_00), addedTax(on(day, GainTerm.Long, 50_000), done, shipped)) // 25,000 over the exemption
        assertEquals(Paise(-10_400_00), addedTax(on(day, GainTerm.Short, -50_000), done, shipped))
    }
}
