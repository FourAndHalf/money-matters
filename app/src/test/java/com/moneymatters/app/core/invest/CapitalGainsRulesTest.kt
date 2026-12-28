package com.moneymatters.app.core.invest

import com.moneymatters.app.core.money.Paise
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CapitalGainsRulesTest {

    @Test fun `the shipped data file parses and gives the listed equity holding period`() {
        val rules = CapitalGainsRules.parse(File("src/main/assets/tax/capital_gains.json").readText())
        assertEquals(HoldingPeriodRule(12), rules.listedEquity(LocalDate.of(2026, 10, 20)))
        assertEquals(HoldingPeriodRule(24), rules.other(LocalDate.of(2026, 10, 20)))
    }

    @Test fun `the rule in force on the sale date is used`() {
        val rules = CapitalGainsRules.parse(
            """{"capitalGains":[
              {"effectiveFrom":"2018-04-01","listedLongTermMonths":12,"otherLongTermMonths":24},
              {"effectiveFrom":"2030-04-01","listedLongTermMonths":18,"otherLongTermMonths":30}]}""",
        )
        assertEquals(12, rules.listedEquity(LocalDate.of(2030, 3, 31)).longTermAfterMonths)
        assertEquals(18, rules.listedEquity(LocalDate.of(2030, 4, 1)).longTermAfterMonths)
        assertEquals(12, rules.listedEquity(LocalDate.of(2010, 1, 1)).longTermAfterMonths) // before the first entry: the earliest applies
    }

    private val shipped = CapitalGainsRules.parse(File("src/main/assets/tax/capital_gains.json").readText())
    private fun holding(instrument: Instrument, fundClass: FundClass? = null) = HoldingEntity("h", "a", instrument, fundClass = fundClass)
    private val before = LocalDate.of(2024, 7, 22)
    private val after = LocalDate.of(2024, 7, 23)
    private val now = LocalDate.of(2026, 12, 24)
    private fun months(h: HoldingEntity, on: LocalDate) = shipped.treatment(h, on).rule.longTermAfterMonths
    private fun slab(h: HoldingEntity, on: LocalDate) = shipped.treatment(h, on).slabFrom

    @Test fun `shares, equity funds and listed bonds are long-term after twelve months, before and after July 2024`() {
        for (h in listOf(holding(Instrument.Stock), holding(Instrument.Stock, FundClass.Equity), holding(Instrument.MutualFund, FundClass.Elss), holding(Instrument.Bond)))
            for (day in listOf(before, after, now)) assertEquals("$h on $day", 12, months(h, day))
    }

    @Test fun `other funds went from thirty-six to twenty-four months, and to twelve when traded on an exchange`() {
        val fund = holding(Instrument.MutualFund, FundClass.Gold)
        val etf = holding(Instrument.Stock, FundClass.Gold)
        assertEquals(listOf(36, 24, 24), listOf(before, after, now).map { months(fund, it) })
        assertEquals(listOf(36, 12, 12), listOf(before, after, now).map { months(etf, it) })
    }

    @Test fun `debt funds stay at slab rate, gold and overseas funds left it in April 2025`() {
        val cutoff = LocalDate.of(2023, 4, 1)
        assertEquals(cutoff, slab(holding(Instrument.MutualFund, FundClass.Debt), now))
        for (c in listOf(FundClass.Gold, FundClass.Overseas)) {
            assertEquals(cutoff, slab(holding(Instrument.MutualFund, c), LocalDate.of(2025, 3, 31)))
            assertEquals(null, slab(holding(Instrument.MutualFund, c), LocalDate.of(2025, 4, 1)))
        }
        assertEquals(null, slab(holding(Instrument.Stock), now))
    }

    @Test fun `only equity bought before February 2018 can have its cost lifted`() {
        assertEquals(LocalDate.of(2018, 2, 1), shipped.treatment(holding(Instrument.Stock), now).grandfatheredBefore)
        assertEquals(null, shipped.treatment(holding(Instrument.Stock, FundClass.Gold), now).grandfatheredBefore)
        assertEquals(null, shipped.treatment(holding(Instrument.Bond), now).grandfatheredBefore)
    }

    @Test fun `the new Act's sections are named from April 2026`() {
        assertEquals("Income-tax Act 2025, sections 196 to 198", shipped.on(LocalDate.of(2026, 4, 1)).basis)
        assertEquals("Income-tax Act 1961, sections 111A, 112 and 112A", shipped.on(LocalDate.of(2026, 3, 31)).basis)
    }

    @Test fun `stamp duty comes off a fund purchase from July 2020`() {
        assertEquals(Paise(9_999_500), shipped.afterStampDuty(Paise(10_000_000), now)) // 0.005% of one lakh rupees is five rupees
        assertEquals(Paise(10_000_000), shipped.afterStampDuty(Paise(10_000_000), LocalDate.of(2020, 6, 30)))
    }
}
