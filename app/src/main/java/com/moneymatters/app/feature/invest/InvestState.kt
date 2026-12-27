package com.moneymatters.app.feature.invest

import androidx.compose.runtime.Immutable
import com.moneymatters.app.core.invest.CapitalGainsRules
import com.moneymatters.app.core.invest.CashFlow
import com.moneymatters.app.core.invest.Compounding
import com.moneymatters.app.core.invest.CorporateActionKind
import com.moneymatters.app.core.invest.DepositValuation
import com.moneymatters.app.core.invest.FundClass
import com.moneymatters.app.core.invest.GainTerm
import com.moneymatters.app.core.invest.HoldingValuation
import com.moneymatters.app.core.invest.Instrument
import com.moneymatters.app.core.invest.InvestSnapshot
import com.moneymatters.app.core.invest.LatestMove
import com.moneymatters.app.core.invest.PriceEntity
import com.moneymatters.app.core.invest.PriceStatus
import com.moneymatters.app.core.invest.RealisedSale
import com.moneymatters.app.core.invest.TaxYear
import com.moneymatters.app.core.invest.addedTax
import com.moneymatters.app.core.invest.allocation
import com.moneymatters.app.core.invest.capitalGainsRegister
import com.moneymatters.app.core.invest.concentrations
import com.moneymatters.app.core.invest.depositValuation
import com.moneymatters.app.core.invest.drift
import com.moneymatters.app.core.invest.effectiveStatus
import com.moneymatters.app.core.invest.formatUnits
import com.moneymatters.app.core.invest.holdingFlows
import com.moneymatters.app.core.invest.isEquityOriented
import com.moneymatters.app.core.invest.latestMove
import com.moneymatters.app.core.invest.taxIfSoldToday
import com.moneymatters.app.core.invest.taxYears
import com.moneymatters.app.core.invest.termOf
import com.moneymatters.app.core.invest.valuations
import com.moneymatters.app.core.invest.xirr
import com.moneymatters.app.core.ledger.LedgerSnapshot
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.ui.components.Tone
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy")
private val DayMonth = DateTimeFormatter.ofPattern("d MMM")

/** How trustworthy the price behind a holding's value is (plan.html → "Price status badges"). */
@Immutable
data class PriceTag(val text: String, val tone: Tone)

@Immutable
data class HoldingRow(
    val id: String,
    val name: String,
    val symbol: String,
    val unitsLabel: String,
    val cost: Paise,
    val avgCostLabel: String,
    /** Null until the holding has a price; the portfolio then counts it at [cost]. */
    val marketValue: Paise?,
    val gain: Paise?,
    val gainPercent: Double?,
    val priceLabel: String?,
    val priceTag: PriceTag,
    val hasUnits: Boolean,
    val instrument: Instrument = Instrument.Stock,
    /** For a fund, e.g. "Equity" or "Debt"; null for a stock. */
    val classLabel: String? = null,
    /** What the latest day's price changed this holding by; null when there is nothing to compare it with. */
    val move: Paise? = null,
    val movePercent: Double? = null,
    val accountId: String = "",
) {
    /** The price is missing, old, or needs a look: the only time a list says anything about it. */
    val priceNeedsLook: Boolean get() = priceTag.tone != Tone.Positive && priceTag.tone != Tone.Info
}

/** What the portfolio's latest prices changed it by. [label] is the day: "Today", or a date. */
@Immutable
data class MoveRow(val label: String, val amount: Paise, val percent: Double?)

@Immutable
data class LotRow(
    val dateLabel: String,
    val unitsLabel: String,
    val cost: Paise,
    val termLabel: String,
    val isLongTerm: Boolean,
    /** A lock or exit-load window still running on this lot, if any. */
    val note: String? = null,
)

@Immutable
data class HoldingTxn(
    val id: String,
    val dateLabel: String,
    val isBuy: Boolean,
    val unitsLabel: String,
    val amount: Paise,
    /** A real buy or sell can be deleted; an allotment can't be edited (delete it and allot again). */
    val canDelete: Boolean = false,
    val canEdit: Boolean = false,
)

@Immutable
data class PricePoint(val dateLabel: String, val priceLabel: String, val source: String, val tag: PriceTag)

/** A dividend, split or bonus on a holding; [amount] is the gross dividend, null for a split or bonus. */
@Immutable
data class ActionRow(val dateLabel: String, val label: String, val amount: Paise?, /** Set for a dividend or coupon, which can be deleted. */ val incomeTransactionId: String? = null)

/** What makes a bond a bond: its coupon and when it is redeemed. */
@Immutable
data class BondFacts(val couponLabel: String?, val maturityLabel: String?)

@Immutable
data class HoldingDetail(
    val row: HoldingRow,
    val lots: List<LotRow>,
    val transactions: List<HoldingTxn>,
    val prices: List<PricePoint>,
    val xirr: Double?,
    val actions: List<ActionRow> = emptyList(),
    val dividendTotal: Paise = Paise.Zero,
    /** What selling everything sellable today would realise; null without a price or units. */
    val taxPreview: TaxPreviewRow? = null,
    /** The recorded prices drawn as a line; null until there are at least two. */
    val chart: PriceChartData? = null,
    val bond: BondFacts? = null,
)

/** The price line (rupees per unit, oldest first, up to the last [CHART_POINTS] prices) with its range and, if units are held, your average cost. */
@Immutable
data class PriceChartData(
    val values: List<Float>,
    val firstLabel: String,
    val lastLabel: String,
    val lowLabel: String,
    val highLabel: String,
    val averageCost: Float? = null,
    val averageCostLabel: String? = null,
)

const val CHART_POINTS = 60

/** A fund purchase paid for but not yet allotted units. */
@Immutable
data class PendingRow(val id: String, val holdingName: String, val dateLabel: String, val amount: Paise)

/** Everything the Invest tab (P13) and holding detail (P14) render, built from the same snapshots as the rest of the app. */
@Immutable
data class InvestState(
    val holdings: List<HoldingRow>,
    val cost: Paise,
    /** Priced holdings at market value, unpriced at cost, so it matches the net worth on Home. */
    val value: Paise,
    val gain: Paise,
    val gainPercent: Double?,
    val xirr: Double?,
    val unpricedCount: Int,
    val details: Map<String, HoldingDetail>,
    val pending: List<PendingRow> = emptyList(),
    val deposits: List<DepositRow> = emptyList(),
    val depositDetails: Map<String, DepositDetail> = emptyMap(),
    val sips: List<SipRow> = emptyList(),
    val sipDetails: Map<String, SipDetail> = emptyMap(),
    val prices: PricesState = PricesState(),
    /** Whether there is a fund to start a SIP in. */
    val hasFunds: Boolean = false,
    val analytics: AnalyticsState = AnalyticsState(),
    /** Realised gains by financial year, newest first (the capital-gains register). */
    val gainsByYear: List<YearGains> = emptyList(),
    val harvest: HarvestRow? = null,
    /** Open deposits grouped by the month they mature, soonest first; empty with fewer than two. */
    val ladder: List<MaturityRung> = emptyList(),
    val move: MoveRow? = null,
    /** The day of the newest price held, e.g. "24 Dec"; null with no prices. */
    val pricesAsOf: String? = null,
    /** Every SIP's instalments on one calendar; null with no SIPs. */
    val sipCalendar: SipCalendar? = null,
)

/** One step of the maturity ladder: what comes due in [label] (a month, or "Matured" for deposits already past their date). [fraction] is relative to the biggest rung. */
@Immutable
data class MaturityRung(val label: String, val count: Int, val amount: Paise, val fraction: Float)

/** A fixed deposit in the portfolio list; [value] is principal plus interest earned so far. */
@Immutable
data class DepositRow(
    val accountId: String,
    val name: String,
    val subtitle: String,
    val principal: Paise,
    val value: Paise,
    val badge: PriceTag,
)

@Immutable
data class DepositDetail(
    val row: DepositRow,
    val rateLabel: String,
    val compoundingLabel: String,
    val startLabel: String,
    val maturityLabel: String,
    val accruedInterest: Paise,
    val postedInterest: Paise,
    val unpostedInterest: Paise,
    val maturityValue: Paise,
    val breakProceeds: Paise,
    val breakPenalty: Paise,
    val autoRenew: Boolean,
    val isClosed: Boolean,
    val matured: Boolean,
    val closedLabel: String?,
    val payout: Paise?,
    /** "₹1,04,315.00 on 30 Nov 2026": the last value a statement gave. */
    val confirmedLabel: String? = null,
)

fun formatPercent(fraction: Double): String = String.format(Locale.ROOT, "%+.2f%%", fraction * 100)

/** A per-unit price in 1/10,000 rupee as `₹81.23` or, when it carries more precision, `₹81.2345`. */
fun formatUnitPrice(tenThousandths: Long): String {
    val base = Paise(tenThousandths / 100).formatInr(showPaise = true)
    val extra = tenThousandths % 100
    return if (extra == 0L) base else base + extra.toString().padStart(2, '0')
}

internal fun PriceStatus.tag(): PriceTag = when (this) {
    PriceStatus.Verified -> PriceTag("✓ Verified", Tone.Positive)
    PriceStatus.Manual -> PriceTag("✍ Manual", Tone.Info)
    PriceStatus.Stale, PriceStatus.Mismatch -> PriceTag("⚠ ${name}", Tone.Warning)
    PriceStatus.Failed, PriceStatus.Suspicious -> PriceTag("✕ ${name}", Tone.Negative)
}

private val NoPrice = PriceTag("No price", Tone.Neutral)

private fun perUnit(cost: Paise, units: Long): String =
    if (units <= 0) "—" else Paise((cost.value * 1_000_000 + units / 2) / units).formatInr(showPaise = true)

/** Builds [InvestState]. Pure: same snapshots in, same state out. */
fun buildInvest(
    ledger: LedgerSnapshot,
    invest: InvestSnapshot,
    today: LocalDate,
    rules: CapitalGainsRules,
    goal: SipGoal? = null,
    zone: ZoneId = ZoneId.systemDefault(),
    targetEquityPercent: Int? = null,
): InvestState {
    val accountsById = ledger.accounts.associateBy { it.id }
    val valued = valuations(invest)
    val moves = valued.mapNotNull { v -> latestMove(v, invest, today)?.let { v.holding.id to it } }.toMap()
    val register = capitalGainsRegister(ledger, invest, rules)
    val years = taxYears(register, rules)
    val rowsById = valued.associate { v -> v.holding.id to rowFor(v, accountsById.getValue(v.holding.accountId).name, today, moves[v.holding.id]) }
    // Fully sold holdings stay reachable by id but drop off the list.
    val holdings = valued.filter { it.units.micro > 0 }.map { rowsById.getValue(it.holding.id) }.sortedByDescending { it.marketValue?.value ?: it.cost.value }

    val flows = mutableListOf<CashFlow>()
    val details = valued.associate { v ->
        val own = holdingFlows(ledger, v.holding.accountId)
        val dividends = dividendFlows(invest, v.holding.id)
        flows += own.map { it.second } + dividends
        v.holding.id to detailFor(v, rowsById.getValue(v.holding.id), own, dividends, ledger, invest, today, rules)
            .copy(
                taxPreview = taxIfSoldToday(v, invest, today, rules)?.let { p ->
                    val sale = RealisedSale("", v.holding.id, today, p.sellableUnits, p.proceeds, p.cost, p.buckets, v.holding.isEquityOriented)
                    p.toRow(addedTax(sale, register, rules), hasRate = rules.on(today).equityLongTermBps > 0)
                },
            )
    }

    val held = valued.filter { it.units.micro > 0 }
    val cost = Paise(held.sumOf { it.cost.value })
    val value = Paise(held.sumOf { it.marketValue?.value ?: it.cost.value })
    val pricedCost = held.filter { it.marketValue != null }.sumOf { it.cost.value }
    val gain = Paise(held.sumOf { it.gain?.value ?: 0 })
    val deposits = invest.fixedDeposits.map { fd -> depositValuation(fd, bookedBalance(ledger, fd.accountId), today) }
    val openDeposits = deposits.filter { !it.isClosed }
    for (d in deposits) {
        flows += CashFlow(LocalDate.parse(d.deposit.startDate), -d.principal)
        d.deposit.closedOn?.let { flows += CashFlow(LocalDate.parse(it), Paise(d.deposit.payoutPaise ?: 0)) }
    }
    val totalCost = cost + Paise(openDeposits.sumOf { it.principal.value })
    val totalValue = value + Paise(openDeposits.sumOf { it.value.value })
    val totalGain = gain + Paise(openDeposits.sumOf { it.accruedInterest.value })
    val totalPricedCost = pricedCost + openDeposits.sumOf { it.principal.value }
    val allPriced = (held.isNotEmpty() || deposits.isNotEmpty()) && held.all { it.marketValue != null }
    val (sipRows, sipDetails) = buildSips(ledger, invest, today, goal, rowsById.mapValues { it.value.name })
    val slices = allocation(valued, deposits)
    val depositRows = deposits.associate { v -> v.deposit.accountId to depositRow(v, accountsById.getValue(v.deposit.accountId).name, today) }
    return InvestState(
        holdings = holdings,
        cost = totalCost,
        value = totalValue,
        gain = totalGain,
        gainPercent = if (totalPricedCost > 0) totalGain.value.toDouble() / totalPricedCost else null,
        xirr = if (allPriced) xirr(flows + CashFlow(today, totalValue)) else null,
        deposits = openDeposits.sortedBy { it.deposit.maturityDate }.map { depositRows.getValue(it.deposit.accountId) },
        depositDetails = deposits.associate { v -> v.deposit.accountId to depositDetail(v, depositRows.getValue(v.deposit.accountId), today) },
        sips = sipRows,
        sipDetails = sipDetails,
        sipCalendar = sipCalendar(invest.sipPlans, invest, today),
        ladder = maturityLadder(openDeposits),
        prices = buildPrices(valued, rowsById, invest, today, zone),
        analytics = slices.let { buildAnalytics(it, drift(it, targetEquityPercent), concentrations(valued), rowsById.mapValues { r -> r.value.name }) },
        gainsByYear = buildYears(register, rowsById.mapValues { it.value.name }, years, rules),
        harvest = harvestRoom(valued, invest, today, rules, years),
        move = portfolioMove(moves.values, today),
        pricesAsOf = held.mapNotNull { it.price?.date }.maxOrNull()?.let { LocalDate.parse(it).format(DayMonth) },
        hasFunds = valued.any { it.holding.instrument == Instrument.MutualFund },
        unpricedCount = held.count { it.marketValue == null },
        details = details,
        pending = invest.pending.filter { it.isOpen }.sortedBy { it.orderDate }.map { p ->
            PendingRow(p.id, rowsById[p.holdingId]?.name.orEmpty(), LocalDate.parse(p.orderDate).format(DayMonthYear), Paise(p.amountPaise))
        },
    )
}

/** What is left of this year's tax-free long-term equity gain, against the long-term gain that selling today would realise. Null when there is neither. */
private fun harvestRoom(valued: List<HoldingValuation>, invest: InvestSnapshot, today: LocalDate, rules: CapitalGainsRules, years: List<TaxYear>): HarvestRow? {
    val year = financialYearOf(today)
    val limit = rules.equityTax(LocalDate.of(year + 1, 3, 31)).longTermExemption
    val used = years.firstOrNull { it.year == year }?.exemptionUsed ?: Paise.Zero
    val available = valued.filter { it.units.micro > 0 && it.holding.isEquityOriented }.sumOf { v ->
        taxIfSoldToday(v, invest, today, rules)?.buckets?.filter { it.term == GainTerm.Long && it.gain.value > 0 }?.sumOf { it.gain.value } ?: 0L
    }
    val room = Paise(maxOf(limit.value - used.value, 0))
    return if (room.value > 0 && available > 0) HarvestRow(yearLabel(year), room, Paise(available)) else null
}

private fun portfolioMove(moves: Collection<LatestMove>, today: LocalDate): MoveRow? {
    if (moves.isEmpty()) return null
    val date = moves.maxOf { it.date }
    val amount = moves.sumOf { it.amount.value }
    val before = moves.sumOf { it.before.value }
    return MoveRow(if (date == today) "Today" else date.format(DayMonth), Paise(amount), if (before > 0) amount.toDouble() / before else null)
}

private fun rowFor(v: HoldingValuation, accountName: String, today: LocalDate, move: LatestMove?): HoldingRow {
    val symbol = v.holding.symbol ?: accountName
    val gain = v.gain
    return HoldingRow(
        id = v.holding.id,
        accountId = v.holding.accountId,
        name = accountName,
        symbol = symbol,
        unitsLabel = formatUnits(v.units),
        cost = v.cost,
        avgCostLabel = perUnit(v.cost, v.units.micro),
        marketValue = v.marketValue,
        gain = gain,
        gainPercent = if (gain != null && v.cost.value > 0) gain.value.toDouble() / v.cost.value else null,
        priceLabel = v.price?.let { formatUnitPrice(it.price) },
        priceTag = v.price?.effectiveStatus(today)?.tag() ?: NoPrice,
        hasUnits = v.units.micro > 0,
        instrument = v.holding.instrument,
        move = move?.amount,
        movePercent = move?.takeIf { it.before.value > 0 }?.let { it.amount.value.toDouble() / it.before.value },
        classLabel = v.holding.fundClass?.let { if (v.holding.instrument == Instrument.Stock) "${it.label()} ETF" else it.label() } ?: v.holding.couponBps?.let { "${formatBps(it)} coupon" }.takeIf { v.holding.instrument == Instrument.Bond },
    )
}

private fun detailFor(
    v: HoldingValuation,
    row: HoldingRow,
    flows: List<Pair<String, CashFlow>>,
    dividends: List<CashFlow>,
    ledger: LedgerSnapshot,
    invest: InvestSnapshot,
    today: LocalDate,
    rules: CapitalGainsRules,
): HoldingDetail {
    val used = invest.consumptions.groupBy { it.lotId }
    val treatment = rules.treatment(v.holding, today)
    val lots = invest.lots.filter { it.holdingId == v.holding.id }.sortedBy { it.acquiredOn }.mapNotNull { lot ->
        val consumed = used[lot.id].orEmpty()
        val units = lot.units - consumed.sumOf { it.units }
        if (units <= 0) return@mapNotNull null
        val acquired = LocalDate.parse(lot.acquiredOn)
        val term = treatment.termOf(acquired, today)
        val lock = lot.lockUntil?.let(LocalDate::parse)?.takeIf { it.isAfter(today) }
        val exitLoad = v.holding.exitLoadDays?.let { acquired.plusDays(it.toLong()) }?.takeIf { it.isAfter(today) }
        LotRow(
            dateLabel = acquired.format(DayMonthYear),
            unitsLabel = formatUnits(Units(units)),
            cost = Paise(lot.costPaise - consumed.sumOf { it.costPaise }),
            termLabel = term.label(),
            isLongTerm = term == GainTerm.Long,
            note = when {
                lock != null -> "Locked until ${lock.format(DayMonthYear)}"
                exitLoad != null -> "Exit load until ${exitLoad.format(DayMonthYear)}"
                else -> null
            },
        )
    }
    val postingsByTxn = ledger.postings.groupBy { it.transactionId }
    // A split or bonus moves units through the same tables a trade does; only real buys and sells can be edited or deleted.
    val restatements = invest.corporateActions.mapNotNull { it.transactionId }.toSet()
    val ownLots = invest.lots.filter { it.holdingId == v.holding.id }
    val tradeIds = (ownLots.map { it.sourceTransactionId } + invest.consumptions.filter { c -> ownLots.any { it.id == c.lotId } }.map { it.saleTransactionId }).filter { it !in restatements }.toSet()
    val allotmentIds = invest.pending.mapNotNull { it.allotmentTransactionId }.toSet()
    val txns = flows.sortedWith(compareByDescending<Pair<String, CashFlow>> { it.second.date }.thenByDescending { it.first }).map { (id, flow) ->
        val own = postingsByTxn[id].orEmpty().filter { it.accountId == v.holding.accountId }
        HoldingTxn(
            id = id,
            dateLabel = flow.date.format(DayMonthYear),
            isBuy = flow.amount.value < 0,
            unitsLabel = formatUnits(Units(own.sumOf { it.units ?: 0 })),
            amount = Paise(kotlin.math.abs(flow.amount.value)),
            canDelete = id in tradeIds,
            canEdit = id in tradeIds && id !in allotmentIds,
        )
    }
    val prices = invest.prices.filter { it.holdingId == v.holding.id }.sortedWith(compareByDescending<PriceEntity> { it.date }.thenByDescending { it.id }).map {
        PricePoint(LocalDate.parse(it.date).format(DayMonthYear), formatUnitPrice(it.price), it.source, it.effectiveStatus(today).tag())
    }
    // A holding still held needs a price for today's value; one fully sold is measured on its flows alone.
    val allFlows = flows.map { it.second } + dividends
    val xirr = when {
        v.units.micro == 0L -> xirr(allFlows)
        v.marketValue != null -> xirr(allFlows + CashFlow(today, v.marketValue))
        else -> null
    }
    val actions = invest.corporateActions.filter { it.holdingId == v.holding.id }.sortedByDescending { it.date }.map {
        val date = LocalDate.parse(it.date).format(DayMonthYear)
        when (it.kind) {
            CorporateActionKind.Dividend -> ActionRow(date, "Dividend", Paise(it.amountPaise ?: 0), it.transactionId)
            CorporateActionKind.Coupon -> ActionRow(date, "Coupon", Paise(it.amountPaise ?: 0), it.transactionId)
            CorporateActionKind.Split -> ActionRow(date, "Split ×${formatUnits(Units(it.ratioMicro ?: 0))}", null)
            CorporateActionKind.Bonus -> ActionRow(date, "Bonus ${formatUnits(Units(it.ratioMicro ?: 0))} per unit", null)
        }
    }
    val series = invest.prices.filter { it.holdingId == v.holding.id }.sortedWith(compareBy({ it.date }, { it.id })).takeLast(CHART_POINTS)
    val chart = series.takeIf { it.size >= 2 }?.let { pts ->
        val avg = if (v.units.micro > 0) v.cost.value * 10_000 / v.units.micro else null
        PriceChartData(
            values = pts.map { it.price / 10_000f },
            firstLabel = LocalDate.parse(pts.first().date).format(DayMonthYear),
            lastLabel = LocalDate.parse(pts.last().date).format(DayMonthYear),
            lowLabel = formatUnitPrice(pts.minOf { it.price }),
            highLabel = formatUnitPrice(pts.maxOf { it.price }),
            averageCost = avg?.let { v.cost.value * 10_000f / v.units.micro },
            averageCostLabel = avg?.let { perUnit(v.cost, v.units.micro) },
        )
    }
    val bond = v.holding.takeIf { it.instrument == Instrument.Bond }?.let { BondFacts(it.couponBps?.let(::formatBps), it.maturityDate?.let { d -> LocalDate.parse(d).format(DayMonthYear) }) }
    return HoldingDetail(row, lots, txns, prices, xirr, actions, Paise(dividends.sumOf { it.amount.value }), chart = chart, bond = bond)
}

/** A dividend is money the holding paid out, so it counts as an inflow on its date (gross: net received plus TDS to be claimed). */
private fun dividendFlows(invest: InvestSnapshot, holdingId: String): List<CashFlow> =
    invest.corporateActions
        .filter { it.holdingId == holdingId && (it.kind == CorporateActionKind.Dividend || it.kind == CorporateActionKind.Coupon) }
        .map { CashFlow(LocalDate.parse(it.date), Paise(it.amountPaise ?: 0)) }

internal fun FundClass.label(): String = when (this) {
    FundClass.Equity -> "Equity"
    FundClass.EquityHybrid -> "Equity hybrid"
    FundClass.Hybrid -> "Hybrid"
    FundClass.Debt -> "Debt"
    FundClass.Elss -> "ELSS"
    FundClass.Gold -> "Gold & silver"
    FundClass.Overseas -> "Overseas"
}

/** An account's booked balance (drafts excluded), debit minus credit: what an asset holds. */
private fun bookedBalance(ledger: LedgerSnapshot, accountId: String): Paise {
    val booked = ledger.transactions.filter { it.status != TransactionStatus.Draft }.map { it.id }.toSet()
    return Paise(ledger.postings.filter { it.accountId == accountId && it.transactionId in booked }.sumOf { (it.debitPaise ?: 0) - (it.creditPaise ?: 0) })
}

private fun Compounding.label() = when (this) {
    Compounding.Monthly -> "Monthly"
    Compounding.Quarterly -> "Quarterly"
    Compounding.Simple -> "Simple, paid at maturity"
}

private fun depositRow(v: DepositValuation, name: String, today: LocalDate): DepositRow {
    val d = v.deposit
    val maturity = LocalDate.parse(d.maturityDate)
    val badge = when {
        v.isClosed -> PriceTag("Closed", Tone.Neutral)
        v.daysToMaturity < 0 -> PriceTag("Matured", Tone.Warning)
        v.daysToMaturity <= 30 -> PriceTag("Matures in ${v.daysToMaturity} ${if (v.daysToMaturity == 1L) "day" else "days"}", Tone.Warning)
        else -> PriceTag("Matures ${maturity.format(DayMonthYear)}", Tone.Neutral)
    }
    return DepositRow(
        accountId = d.accountId,
        name = name,
        subtitle = "${formatBps(d.rateBps)} · ${d.compounding.label().substringBefore(",").lowercase()}",
        principal = v.principal,
        value = if (v.isClosed) Paise(d.payoutPaise ?: 0) else v.value,
        badge = badge,
    )
}

private fun depositDetail(v: DepositValuation, row: DepositRow, today: LocalDate): DepositDetail {
    val d = v.deposit
    return DepositDetail(
        row = row,
        rateLabel = formatBps(d.rateBps),
        compoundingLabel = d.compounding.label(),
        startLabel = LocalDate.parse(d.startDate).format(DayMonthYear),
        maturityLabel = LocalDate.parse(d.maturityDate).format(DayMonthYear),
        accruedInterest = v.accruedInterest,
        postedInterest = v.postedInterest,
        unpostedInterest = v.unposted,
        maturityValue = v.maturityValue,
        breakProceeds = v.breakProceeds,
        breakPenalty = v.breakPenalty,
        autoRenew = d.autoRenew,
        isClosed = v.isClosed,
        matured = v.daysToMaturity <= 0,
        closedLabel = d.closedOn?.let { LocalDate.parse(it).format(DayMonthYear) },
        payout = d.payoutPaise?.let(::Paise),
        confirmedLabel = d.confirmedOn?.let { "${Paise(d.confirmedValuePaise ?: 0).formatInr(showPaise = true)} on ${LocalDate.parse(it).format(DayMonthYear)}" },
    )
}

private val RungMonth = java.time.format.DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)

/** Open deposits by maturity month at what each will pay out then. One deposit makes no ladder, so fewer than two gives none. */
internal fun maturityLadder(open: List<DepositValuation>): List<MaturityRung> {
    if (open.size < 2) return emptyList()
    val groups = open.groupBy { v -> if (v.daysToMaturity <= 0) null else java.time.YearMonth.from(LocalDate.parse(v.deposit.maturityDate)) }
    val biggest = groups.values.maxOf { g -> g.sumOf { it.maturityValue.value } }.toFloat()
    return groups.entries.sortedWith(compareBy(nullsFirst()) { it.key }).map { (month, g) ->
        val amount = Paise(g.sumOf { it.maturityValue.value })
        MaturityRung(month?.format(RungMonth) ?: "Matured", g.size, amount, amount.value / biggest)
    }
}

/** 725 basis points as `7.25%`. */
internal fun formatBps(bps: Int): String = String.format(Locale.ROOT, "%d.%02d%%", bps / 100, bps % 100)
