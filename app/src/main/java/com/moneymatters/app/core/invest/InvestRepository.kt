package com.moneymatters.app.core.invest

import androidx.room.withTransaction
import com.moneymatters.app.core.ledger.AccountKind
import com.moneymatters.app.core.ledger.AccountType
import com.moneymatters.app.core.ledger.CAPITAL_GAINS_ACCOUNT
import com.moneymatters.app.core.ledger.IllegalLifecycleTransitionException
import com.moneymatters.app.core.ledger.LedgerRepository
import com.moneymatters.app.core.ledger.MoneyMattersDatabase
import com.moneymatters.app.core.ledger.PostingLine
import com.moneymatters.app.core.ledger.TransactionStatus
import com.moneymatters.app.core.ledger.TransactionTags
import com.moneymatters.app.core.money.Paise
import com.moneymatters.app.core.money.UnitPrice
import com.moneymatters.app.core.money.Units
import com.moneymatters.app.core.money.formatInr
import com.moneymatters.app.core.money.impliedPrice
import com.moneymatters.app.core.money.marketValue
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Buys and sells for stocks and mutual funds. Each writes one balanced ledger entry through
 * [LedgerRepository] and the lot bookkeeping in the same database transaction, so the books and the
 * lots cannot drift apart. A trade's amount is the broker's net rupee figure; units and price are detail.
 */
class InvestRepository(
    private val database: MoneyMattersDatabase,
    private val ledger: LedgerRepository,
    private val rules: CapitalGainsRules,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val dao get() = database.investDao()

    /** Every holding, lot, sale and price at one moment, re-read after any investment write. */
    fun snapshot(): Flow<InvestSnapshot> =
        database.invalidationTracker.createFlow("holdings", "lots", "lot_consumptions", "prices", "corporate_actions", "pending_allotments", "fixed_deposits", "sip_plans", "sip_skips", "price_fetch_log").map { read() }

    /** The same, as it is now (see [LedgerRepository.read]). */
    suspend fun read(): InvestSnapshot = database.withTransaction {
        InvestSnapshot(dao.getAllHoldings(), dao.getAllLots(), dao.getAllConsumptions(), dao.getAllPrices(), dao.getAllCorporateActions(), dao.getAllPending(), dao.getAllFixedDeposits(), dao.getAllSipPlans(), dao.getAllSipSkips(), dao.getAllFetchLog())
    }

    /**
     * Finds a holding by ISIN, then symbol (then, for a fund with no symbol, by its name), or creates it
     * with its own Investment-kind asset account. The account is named for the company or fund when
     * given, with the symbol in brackets for a stock.
     */
    suspend fun findOrCreateHolding(
        instrument: Instrument,
        symbol: String?,
        isin: String? = null,
        name: String? = null,
        fundClass: FundClass? = null,
        exitLoadDays: Int? = null,
        exitLoadBps: Int? = null,
        couponBps: Int? = null,
        maturityDate: LocalDate? = null,
    ): String = ledger.inTransaction {
        require(!symbol.isNullOrBlank() || !name.isNullOrBlank()) { "A holding needs a symbol or a name" }
        val accountName = holdingAccountName(instrument, symbol, name)
        val existing = isin?.let { dao.holdingByIsin(it) }
            ?: symbol?.takeIf { it.isNotBlank() }?.let { dao.holdingBySymbol(it) }
            ?: ledger.accountIdByName(accountName)?.let { dao.holdingForAccount(it) }
        if (existing != null) return@inTransaction existing.id
        val accountId = ledger.createAccount(accountName, AccountType.Asset, kind = AccountKind.Investment)
        addHolding(accountId, instrument, isin = isin, symbol = symbol?.takeIf { it.isNotBlank() }, fundClass = fundClass, exitLoadDays = exitLoadDays, exitLoadBps = exitLoadBps, couponBps = couponBps, maturityDate = maturityDate)
    }

    private fun holdingAccountName(instrument: Instrument, symbol: String?, name: String?) = when {
        name.isNullOrBlank() -> symbol!!
        instrument == Instrument.Stock && !symbol.isNullOrBlank() && !name.equals(symbol, ignoreCase = true) -> "$name ($symbol)"
        else -> name
    }

    suspend fun addHolding(
        accountId: String,
        instrument: Instrument,
        isin: String? = null,
        symbol: String? = null,
        fundClass: FundClass? = null,
        exitLoadDays: Int? = null,
        exitLoadBps: Int? = null,
        couponBps: Int? = null,
        maturityDate: LocalDate? = null,
    ): String {
        val id = newId()
        dao.insertHolding(HoldingEntity(id, accountId, instrument, isin, symbol, fundClass, exitLoadDays, exitLoadBps, couponBps, maturityDate?.toString()))
        return id
    }

    /**
     * Records a dividend: the net [amount] lands in [toAccountId], any [tds] withheld becomes a
     * receivable to claim at tax time, and the gross is income. Counts towards the holding's return.
     */
    suspend fun recordDividend(
        holdingId: String,
        date: LocalDate,
        amount: Paise,
        tds: Paise,
        toAccountId: String,
        payee: String,
        kind: CorporateActionKind = CorporateActionKind.Dividend,
    ): String {
        require(kind == CorporateActionKind.Dividend || kind == CorporateActionKind.Coupon) { "Only a dividend or a coupon is income" }
        require(amount.value > 0) { "The net amount must be positive" }
        require(tds.value >= 0) { "TDS can't be negative" }
        requireHolding(holdingId)
        return ledger.inTransaction {
            val income = ledger.createAccountIfAbsent(if (kind == CorporateActionKind.Coupon) "Income:Interest" else "Income:Dividends", AccountType.Income)
            val postings = mutableListOf(PostingLine(toAccountId, debit = amount), PostingLine(income, credit = amount + tds))
            if (tds.value > 0) postings += PostingLine(ledger.createAccountIfAbsent(TDS_RECEIVABLE, AccountType.Asset), debit = tds)
            val id = ledger.postTransaction(date, payee, postings)
            dao.insertCorporateAction(CorporateActionEntity(newId(), holdingId, kind, date.toString(), amountPaise = (amount + tds).value, transactionId = id))
            id
        }
    }

    /**
     * Records a split or bonus as a balanced entry that moves no money (the holding's cost is debited
     * and credited together) but carries the unit change, with the lots restated beside it. See [restate].
     * Trades dated before it can no longer be entered, since their units would be in the wrong terms.
     */
    suspend fun applyCorporateAction(holdingId: String, kind: RestateKind, ratio: Units, date: LocalDate): String {
        val holding = requireHolding(holdingId)
        return ledger.inTransaction {
            val plan = restate(openLots(holdingId), kind, ratio, date)
            val held = openLots(holdingId).filter { !it.acquiredOn.isAfter(date) && it.remainingUnits.micro > 0 }
            val cost = Paise(held.sumOf { it.remainingCost.value })
            check(cost.value > 0) { "Can't restate a holding with no cost" }
            val unitsAfter = Units(plan.created.sumOf { it.units.micro } + if (kind == RestateKind.Bonus) held.sumOf { it.remainingUnits.micro } else 0)
            val unitsBefore = Units(held.sumOf { it.remainingUnits.micro })
            val symbol = holding.symbol ?: "holding"
            val label = if (kind == RestateKind.Split) "Split $symbol ×${formatUnits(ratio)}" else "Bonus $symbol +${formatUnits(ratio)} per unit"
            val id = ledger.postTransaction(
                date, label,
                listOf(
                    PostingLine(holding.accountId, debit = cost, units = unitsAfter),
                    PostingLine(holding.accountId, credit = cost, units = unitsBefore),
                ),
            )
            dao.insertConsumptions(plan.consumed.map { LotConsumptionEntity(lotId = it.lotId, saleTransactionId = id, units = it.units.micro, costPaise = it.cost.value) })
            plan.created.forEachIndexed { i, lot ->
                // A split lot stands in for the one it replaces, so it keeps that lot's 31 January 2018 value too.
                val replaced = plan.consumed.getOrNull(i)
                val fmv = replaced?.let { r -> dao.getLot(r.lotId)?.let { old -> old.fmv2018Paise?.let { proRata(Paise(it), r.units, Units(old.units)).value } } }
                dao.insertLot(LotEntity(newId(), holdingId, lot.acquiredOn.toString(), lot.units.micro, lot.cost.value, fmv2018Paise = fmv, sourceTransactionId = id))
            }
            dao.insertCorporateAction(
                CorporateActionEntity(newId(), holdingId, if (kind == RestateKind.Split) CorporateActionKind.Split else CorporateActionKind.Bonus, date.toString(), ratioMicro = ratio.micro, transactionId = id),
            )
            id
        }
    }

    private suspend fun requireNoLaterRestatement(holdingId: String, date: LocalDate) {
        require(dao.restatementsAfter(holdingId, date.toString()) == 0) {
            "A split or bonus is recorded after $date; reverse it first, or enter the trade in post-action units"
        }
    }

    /** Lots that still have units unsold, oldest first, with what is left of each. */
    suspend fun openLots(holdingId: String): List<OpenLot> {
        val used = dao.consumptionsForHolding(holdingId).groupBy { it.lotId }
        return dao.lotsForHolding(holdingId).map { lot ->
            val consumed = used[lot.id].orEmpty()
            OpenLot(
                id = lot.id,
                acquiredOn = LocalDate.parse(lot.acquiredOn),
                remainingUnits = Units(lot.units - consumed.sumOf { it.units }),
                remainingCost = Paise(lot.costPaise - consumed.sumOf { it.costPaise }),
                lockUntil = lot.lockUntil?.let(LocalDate::parse),
            )
        }.filter { it.remainingUnits.micro > 0 }
    }

    suspend fun unitsHeld(holdingId: String): Units = openLots(holdingId).fold(Units.Zero) { acc, lot -> acc + lot.remainingUnits }

    /** Pays [amount] (net of every charge) from [fromAccountId] for [units] at [price], and opens a lot for them. */
    suspend fun buy(
        holdingId: String,
        date: LocalDate,
        units: Units,
        price: UnitPrice,
        amount: Paise,
        fromAccountId: String,
        payee: String,
        lockUntil: LocalDate? = null,
        memo: String? = null,
        tags: TransactionTags = TransactionTags(),
    ): String {
        require(units.micro > 0) { "Units bought must be positive" }
        val holding = requireHolding(holdingId)
        requireNoLaterRestatement(holdingId, date)
        return ledger.inTransaction {
            val id = ledger.postTransaction(
                date, payee,
                listOf(
                    PostingLine(holding.accountId, debit = amount, units = units, unitPrice = price),
                    PostingLine(fromAccountId, credit = amount),
                ),
                memo = memo, tags = tags,
            )
            dao.insertLot(LotEntity(newId(), holdingId, date.toString(), units.micro, amount.value, (lockUntil ?: defaultLock(holding, date))?.toString(), sourceTransactionId = id))
            id
        }
    }

    /**
     * Sells [units] first-in-first-out from lots bought on or before [date], paying [proceeds]
     * (net of every charge) into [toAccountId]. The gain or loss goes to [CAPITAL_GAINS_ACCOUNT] as
     * one line; the capital gains register splits it by term from the lots. Locked units (ELSS) can't be sold.
     */
    suspend fun sell(
        holdingId: String,
        date: LocalDate,
        units: Units,
        price: UnitPrice,
        proceeds: Paise,
        toAccountId: String,
        payee: String,
        memo: String? = null,
        tags: TransactionTags = TransactionTags(),
    ): String {
        require(proceeds.value > 0) { "Sale proceeds must be positive" }
        val holding = requireHolding(holdingId)
        requireNoLaterRestatement(holdingId, date)
        return ledger.inTransaction {
            val bought = openLots(holdingId).filter { !it.acquiredOn.isAfter(date) }
            val eligible = bought.filter { it.lockUntil == null || !it.lockUntil.isAfter(date) }
            if (eligible.sumOf { it.remainingUnits.micro } < units.micro && bought.sumOf { it.remainingUnits.micro } >= units.micro) {
                val next = bought.mapNotNull { it.lockUntil }.filter { it.isAfter(date) }.min()
                throw LockedUnitsException("Some of those units are locked until $next")
            }
            val consumed = allocateFifo(eligible, units)
            val cost = Paise(consumed.sumOf { it.cost.value })

            val postings = mutableListOf(
                PostingLine(toAccountId, debit = proceeds),
                PostingLine(holding.accountId, credit = cost, units = units, unitPrice = price),
            )
            // One leg for the whole sale: the ledger holds the money made, and the register works out the tax from the lots.
            val gain = proceeds - cost
            if (gain.value != 0L) {
                val gainsAccount = ledger.createAccountIfAbsent(CAPITAL_GAINS_ACCOUNT, AccountType.Income)
                postings += if (gain.value > 0) PostingLine(gainsAccount, credit = gain) else PostingLine(gainsAccount, debit = -gain)
            }
            val id = ledger.postTransaction(date, payee, postings, memo = memo, tags = tags)
            dao.insertConsumptions(consumed.map { LotConsumptionEntity(lotId = it.lotId, saleTransactionId = id, units = it.units.micro, costPaise = it.cost.value) })
            id
        }
    }

    // ---- Fixed deposits ----

    /**
     * Opens a deposit as its own asset account. The [principal] leaves [fromAccountId] (for an
     * already-running deposit, pass `Equity:Opening` so no bank balance moves). Interest is booked later by [accrueInterest].
     */
    suspend fun openDeposit(
        name: String,
        principal: Paise,
        rateBps: Int,
        compounding: Compounding,
        start: LocalDate,
        maturity: LocalDate,
        fromAccountId: String,
        autoRenew: Boolean = false,
        penaltyBps: Int = 0,
    ): String {
        require(principal.value > 0) { "The principal must be positive" }
        require(rateBps > 0) { "The rate must be positive" }
        require(maturity.isAfter(start)) { "A deposit must mature after it starts" }
        require(name.isNotBlank()) { "A deposit needs a name" }
        return ledger.inTransaction {
            val accountId = ledger.createAccount(name.trim(), AccountType.Asset, kind = AccountKind.FixedDeposit)
            val txn = ledger.postTransaction(start, "Open $name", listOf(PostingLine(accountId, debit = principal), PostingLine(fromAccountId, credit = principal)))
            dao.insertFixedDeposit(FixedDepositEntity(accountId, principal.value, rateBps, compounding, start.toString(), maturity.toString(), autoRenew, penaltyBps, openTransactionId = txn))
            accountId
        }
    }

    /**
     * Books the interest earned to [asOf] (capped at maturity) that the ledger doesn't hold yet, as income.
     * A deposit's posted interest is its balance above principal on that day, so this is always the exact top-up. Interest
     * already booked for later days is then brought back in line (see [settleLater]).
     */
    suspend fun accrueInterest(depositAccountId: String, asOf: LocalDate): Paise = ledger.inTransaction {
        val deposit = requireOpenDeposit(depositAccountId)
        val owed = Paise(deposit.principalPaise) + deposit.interestTo(asOf) - ledger.balanceOn(depositAccountId, asOf)
        if (owed != Paise.Zero) {
            postInterestAdjustment(deposit, owed, asOf)
            settleLater(deposit, asOf)
        }
        owed
    }

    /**
     * Sets a deposit to what its statement says it was worth on [date], principal included. What the books are short of
     * (or over) is booked as interest that day, and later interest starts from the confirmed value. Returns what was booked.
     */
    suspend fun confirmDeposit(depositAccountId: String, date: LocalDate, value: Paise): Paise = ledger.inTransaction {
        val deposit = requireOpenDeposit(depositAccountId)
        require(value.value >= deposit.principalPaise) { "That is less than the amount deposited" }
        require(!date.isBefore(LocalDate.parse(deposit.startDate))) { "That is before the deposit started" }
        deposit.confirmedOn?.let { require(!date.isBefore(LocalDate.parse(it))) { "This deposit was already confirmed on a later day" } }
        val gap = value - ledger.balanceOn(depositAccountId, date)
        postInterestAdjustment(deposit, gap, date)
        val confirmed = deposit.copy(confirmedOn = date.toString(), confirmedValuePaise = value.value)
        dao.updateFixedDeposit(confirmed)
        settleLater(confirmed, date)
        gap
    }

    /** Interest was booked for [date] while later interest already stood: the difference is taken back (or added) on the day of the last entry, so nothing counts twice. */
    private suspend fun settleLater(deposit: FixedDepositEntity, date: LocalDate) {
        // A confirmed day is settled on its own as well, so the books still show what the statement did.
        val days = listOfNotNull(deposit.confirmedOn?.let(LocalDate::parse)?.takeIf { it.isAfter(date) }, ledger.lastBookedAfter(deposit.accountId, date))
        for (day in days.distinct().sorted()) {
            postInterestAdjustment(deposit, Paise(deposit.principalPaise) + deposit.interestTo(day) - ledger.balanceOn(deposit.accountId, day), day)
        }
    }

    /**
     * Pays a deposit out on [date]: at maturity, or early at the penalty rate if [date] is before it. The
     * interest is topped up (or trimmed, after an early break) to what is owed, any [tds] withheld becomes a
     * receivable, and the rest goes to [toAccountId], or, if [renew], straight into a new deposit of the same term.
     * Returns what was paid out.
     */
    suspend fun closeDeposit(depositAccountId: String, date: LocalDate, toAccountId: String?, tds: Paise = Paise.Zero, renew: Boolean = false): Paise {
        require(tds.value >= 0) { "TDS can't be negative" }
        require(renew || toAccountId != null) { "Choose where the money goes" }
        return ledger.inTransaction {
            val deposit = requireOpenDeposit(depositAccountId)
            val start = LocalDate.parse(deposit.startDate)
            val maturity = LocalDate.parse(deposit.maturityDate)
            require(date.isAfter(start)) { "A deposit can't be closed before it starts" }
            deposit.confirmedOn?.let { require(!date.isBefore(LocalDate.parse(it))) { "This deposit was confirmed on a later day, so it can't have closed before it" } }
            val principal = Paise(deposit.principalPaise)
            val posted = ledger.accountBalance(depositAccountId) - principal
            val owed = if (date.isBefore(maturity)) {
                deposit.breakOn(date).proceeds - principal
            } else {
                deposit.interestTo(date)
            }
            postInterestAdjustment(deposit, owed - posted, date)
            val balance = principal + owed
            val payout = balance - tds
            require(payout.value > 0) { "TDS can't be as much as the deposit" }
            val name = requireNotNull(database.ledgerDao().getAccount(depositAccountId)).name
            val postings = mutableListOf(PostingLine(depositAccountId, credit = balance))
            var renewedInto: String? = null
            if (renew) {
                renewedInto = ledger.createAccount("$name (renewed ${date})", AccountType.Asset, kind = AccountKind.FixedDeposit)
                postings += PostingLine(renewedInto, debit = payout)
            } else {
                postings += PostingLine(toAccountId!!, debit = payout)
            }
            if (tds.value > 0) postings += PostingLine(ledger.createAccountIfAbsent(TDS_RECEIVABLE, AccountType.Asset), debit = tds)
            val txn = ledger.postTransaction(date, if (date.isBefore(maturity)) "Broke $name early" else "Matured $name", postings)
            dao.updateFixedDeposit(deposit.copy(closedOn = date.toString(), payoutPaise = payout.value, closeTransactionId = txn))
            if (renewedInto != null) {
                val term = ChronoUnit.DAYS.between(start, maturity)
                dao.insertFixedDeposit(
                    FixedDepositEntity(renewedInto, payout.value, deposit.rateBps, deposit.compounding, date.toString(), date.plusDays(term).toString(), deposit.autoRenew, deposit.penaltyBps, openTransactionId = txn),
                )
            }
            payout
        }
    }

    private suspend fun requireOpenDeposit(accountId: String): FixedDepositEntity {
        val deposit = dao.getFixedDeposit(accountId) ?: throw NoSuchElementException("No fixed deposit on account $accountId")
        check(deposit.closedOn == null) { "That deposit is already closed" }
        return deposit
    }

    /** Positive [delta] is more interest earned (income); negative takes back interest booked at a higher rate. Zero posts nothing. */
    private suspend fun postInterestAdjustment(deposit: FixedDepositEntity, delta: Paise, date: LocalDate): Paise {
        if (delta.value == 0L) return Paise.Zero
        val income = ledger.createAccountIfAbsent("Income:Interest", AccountType.Income)
        val postings = if (delta.value > 0) {
            listOf(PostingLine(deposit.accountId, debit = delta), PostingLine(income, credit = delta))
        } else {
            listOf(PostingLine(deposit.accountId, credit = -delta), PostingLine(income, debit = -delta))
        }
        ledger.postTransaction(date, "Interest on FD", postings)
        return delta
    }

    // ---- Editing and deleting ----

    /**
     * Changes what a holding is called and how it is classified. The account is renamed to match, and the symbol and
     * ISIN must not belong to another holding. Units, lots and the ledger are untouched.
     */
    suspend fun updateHolding(
        holdingId: String,
        name: String?,
        symbol: String?,
        isin: String?,
        fundClass: FundClass?,
        exitLoadDays: Int?,
        couponBps: Int? = null,
        maturityDate: LocalDate? = null,
        /** What one unit held today was worth on 31 January 2018; null leaves the lots' values alone unless [clearFmv2018]. */
        fmv2018: UnitPrice? = null,
        clearFmv2018: Boolean = false,
    ) = ledger.inTransaction {
        val holding = requireHolding(holdingId)
        val cleanSymbol = symbol?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val cleanIsin = isin?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val cleanName = name?.trim()?.takeIf { it.isNotEmpty() }
        require(cleanSymbol != null || cleanName != null) { "A holding needs a symbol or a name" }
        cleanSymbol?.let { s -> require(dao.holdingBySymbol(s)?.id.let { it == null || it == holdingId }) { "Another holding already uses the symbol $s" } }
        cleanIsin?.let { i -> require(dao.holdingByIsin(i)?.id.let { it == null || it == holdingId }) { "Another holding already uses the ISIN $i" } }
        ledger.renameAccount(holding.accountId, holdingAccountName(holding.instrument, cleanSymbol, cleanName))
        dao.updateHolding(
            holding.copy(
                symbol = cleanSymbol, isin = cleanIsin,
                fundClass = if (holding.instrument == Instrument.Bond) holding.fundClass else fundClass,
                exitLoadDays = if (holding.instrument == Instrument.MutualFund) exitLoadDays else holding.exitLoadDays,
                couponBps = if (holding.instrument == Instrument.Bond) couponBps else holding.couponBps,
                maturityDate = if (holding.instrument == Instrument.Bond) maturityDate?.toString() else holding.maturityDate,
            ),
        )
        if (fmv2018 != null || clearFmv2018) {
            for (lot in lotsHeldIn2018(holdingId)) dao.setFmv2018(lot.id, fmv2018?.let { marketValue(Units(lot.units), it).value })
        }
    }

    /** The lots whose cost can be lifted to their 31 January 2018 value: bought before the cutoff, and not since replaced by a split. */
    suspend fun lotsHeldIn2018(holdingId: String): List<LotEntity> {
        val holding = requireHolding(holdingId)
        val cutoff = rules.treatment(holding, LocalDate.now()).grandfatheredBefore ?: return emptyList()
        val splits = dao.getAllCorporateActions().mapNotNull { it.transactionId }.toSet()
        val replaced = dao.consumptionsForHolding(holdingId).filter { it.saleTransactionId in splits }.map { it.lotId }.toSet()
        return dao.lotsForHolding(holdingId).filter { LocalDate.parse(it.acquiredOn).isBefore(cutoff) && it.id !in replaced }
    }

    /**
     * Deletes a holding with everything that belongs to it: its trades, allotments, orders, dividends, splits, prices and
     * SIPs, and the entries they wrote, so it vanishes from the Transactions and Accountant pages and every balance and
     * total is worked out again without it. Refused, changing nothing, if any of those entries is reconciled or in a closed month.
     */
    suspend fun deleteHolding(holdingId: String) {
        val holding = requireHolding(holdingId)
        ledger.inTransaction {
            val entries = linkedSetOf<String>()
            entries += ledger.transactionIdsFor(holding.accountId)
            dao.getAllCorporateActions().filter { it.holdingId == holdingId }.mapNotNullTo(entries) { it.transactionId }
            for (order in dao.getAllPending().filter { it.holdingId == holdingId }) {
                entries += order.orderTransactionId
                order.allotmentTransactionId?.let(entries::add)
                order.cancelTransactionId?.let(entries::add)
            }
            // Investment rows first: they point at the entries, which can't go while anything still refers to them.
            dao.deleteConsumptionsForHolding(holdingId)
            dao.deleteLotsForHolding(holdingId)
            dao.deletePendingForHolding(holdingId)
            dao.deleteSkipsForHolding(holdingId)
            dao.deleteSipPlansForHolding(holdingId)
            dao.deleteCorporateActionsForHolding(holdingId)
            dao.deletePricesForHolding(holdingId)
            ledger.deleteEntries(entries, "Deleted ${holding.symbol ?: "holding"}")
            dao.deleteHolding(holdingId)
            ledger.deleteEmptyAccount(holding.accountId)
        }
    }

    /** The holding a buy or sell belongs to, found through the lots it made or used. */
    private suspend fun holdingOfTrade(transactionId: String): String {
        dao.lotsFromTransaction(transactionId).firstOrNull()?.let { return it.holdingId }
        val lotId = dao.getAllConsumptions().firstOrNull { it.saleTransactionId == transactionId }?.lotId
        return lotId?.let { dao.getLot(it)?.holdingId } ?: throw IllegalArgumentException("That entry isn't a trade")
    }

    private suspend fun removeTrade(transactionId: String, reason: String) {
        val holdingId = holdingOfTrade(transactionId)
        val lots = dao.lotsFromTransaction(transactionId)
        if (lots.any { dao.consumptionCountForLot(it.id) > 0 }) {
            throw IllegalLifecycleTransitionException("Later sales or a split have used these units; delete those first")
        }
        if (dao.consumptionCountForSale(transactionId) > 0) {
            val date = ledger.transaction(transactionId)?.date.orEmpty()
            val later = dao.consumptionsForHolding(holdingId).filter { it.saleTransactionId != transactionId }
                .any { (ledger.transaction(it.saleTransactionId)?.date ?: "") > date }
            if (later) throw IllegalLifecycleTransitionException("There are later sales or a split after this one; delete those first")
        }
        dao.deleteConsumptionsForSale(transactionId)
        lots.forEach { dao.deleteLot(it.id) }
        // Deleting an allotment puts its order back In Transit, to be allotted again.
        dao.reopenPendingForAllotment(transactionId)
        ledger.deleteEntries(listOf(transactionId), reason)
    }

    /** Deletes one buy or sell (or allotment) and its lot bookkeeping; the holding's units, cost and gains follow. */
    suspend fun deleteTrade(transactionId: String) = ledger.inTransaction { removeTrade(transactionId, "Trade deleted") }

    /**
     * Changes a buy or sell's date, units, amount or the account it moved money through, as one step: the old entry goes
     * and the new one is booked in its place, or nothing changes at all (say, if the new sale would exceed the units held).
     */
    suspend fun editTrade(transactionId: String, date: LocalDate, units: Units, amount: Paise, accountId: String) = ledger.inTransaction {
        val old = ledger.transaction(transactionId) ?: throw NoSuchElementException("No transaction with id $transactionId")
        if (dao.pendingCountForAllotment(transactionId) > 0) {
            throw IllegalLifecycleTransitionException("Allotted units can't be edited; delete the allotment to put the order back In Transit, then allot again")
        }
        val holdingId = holdingOfTrade(transactionId)
        val isBuy = dao.lotsFromTransaction(transactionId).isNotEmpty()
        removeTrade(transactionId, "Replaced by an edit")
        if (isBuy) buy(holdingId, date, units, impliedPrice(units, amount), amount, accountId, old.payee, memo = old.memo)
        else sell(holdingId, date, units, impliedPrice(units, amount), amount, accountId, old.payee, memo = old.memo)
    }

    /** Deletes a dividend or coupon and the income entry it wrote. */
    suspend fun deleteIncome(transactionId: String) = ledger.inTransaction {
        val actions = dao.corporateActionsForTransaction(transactionId)
        require(actions.isNotEmpty() && actions.all { it.kind == CorporateActionKind.Dividend || it.kind == CorporateActionKind.Coupon }) { "That entry isn't a dividend or coupon" }
        dao.deleteCorporateActionsForTransaction(transactionId)
        ledger.deleteEntries(listOf(transactionId), "Income deleted")
    }

    /**
     * Changes a deposit's terms. Name, rate, compounding, maturity, renewal and penalty can always change. While no interest
     * has been booked and the opening entry is still editable, a new principal or start date rewrites the opening entry.
     * After that, the start date is fixed, and a new principal goes in as a correction (see [correctDepositPrincipal])
     * dated [correctionDate], so reconciled entries stay as they were.
     */
    suspend fun updateDeposit(
        accountId: String,
        name: String,
        principal: Paise,
        rateBps: Int,
        compounding: Compounding,
        start: LocalDate,
        maturity: LocalDate,
        autoRenew: Boolean,
        penaltyBps: Int,
        correctionDate: LocalDate = LocalDate.now(),
    ) = ledger.inTransaction {
        val deposit = requireOpenDeposit(accountId)
        require(principal.value > 0) { "The principal must be positive" }
        require(rateBps > 0) { "The rate must be positive" }
        require(maturity.isAfter(start)) { "A deposit must mature after it starts" }
        val principalChanged = principal.value != deposit.principalPaise
        val startChanged = start.toString() != deposit.startDate
        if (principalChanged || startChanged) {
            val openId = deposit.openTransactionId ?: throw IllegalLifecycleTransitionException("This deposit's opening entry isn't recorded, so its principal and start date can't change")
            val interestBooked = deposit.confirmedOn != null || ledger.accountBalance(accountId).value != deposit.principalPaise
            val openingEditable = ledger.transaction(openId)?.status.let { it == TransactionStatus.Draft || it == TransactionStatus.Posted }
            if (!interestBooked && openingEditable) {
                val other = ledger.accountIdsIn(openId).first { it != accountId }
                val payee = ledger.transaction(openId)?.payee ?: "Open ${name.trim()}"
                ledger.edit(openId, start, payee, listOf(PostingLine(accountId, debit = principal), PostingLine(other, credit = principal)))
            } else {
                if (startChanged) {
                    throw IllegalLifecycleTransitionException(
                        if (interestBooked) "Interest has been booked on this deposit, so its start date can't change" else "This deposit's opening entry is reconciled, so its start date can't change",
                    )
                }
                correctPrincipal(deposit, principal, correctionDate)
            }
        }
        // Re-read: a correction has already written the new principal.
        val current = requireOpenDeposit(accountId)
        ledger.renameAccount(accountId, name)
        dao.updateFixedDeposit(
            current.copy(principalPaise = principal.value, rateBps = rateBps, compounding = compounding, startDate = start.toString(), maturityDate = maturity.toString(), autoRenew = autoRenew, penaltyBps = penaltyBps),
        )
    }

    /**
     * Fixes a principal that was entered wrong after interest was booked or the opening entry was reconciled. Nothing already
     * in the books is edited: on [date] (never before the deposit started) one entry moves the difference between the deposit
     * and the account it was paid from, and, if interest had been booked, a second one books the interest the new principal
     * earns to the last day interest was booked, less what is already there. Returns the principal correction's id.
     */
    suspend fun correctDepositPrincipal(accountId: String, principal: Paise, date: LocalDate): String = ledger.inTransaction {
        require(principal.value > 0) { "The principal must be positive" }
        correctPrincipal(requireOpenDeposit(accountId), principal, date)
    }

    private suspend fun correctPrincipal(deposit: FixedDepositEntity, principal: Paise, date: LocalDate): String {
        val accountId = deposit.accountId
        val old = Paise(deposit.principalPaise)
        require(principal != old) { "That is already the principal" }
        val openId = deposit.openTransactionId ?: throw IllegalLifecycleTransitionException("This deposit's opening entry isn't recorded, so its principal can't be corrected")
        deposit.confirmedValuePaise?.let { require(principal.value <= it) { "That is more than the value its statement confirmed" } }
        val start = LocalDate.parse(deposit.startDate)
        // The last day anything is booked on the deposit: its opening day if no interest is booked yet.
        val lastBooked = ledger.lastBookedAfter(accountId, start.minusDays(1)) ?: start
        val day = listOf(date, start, lastBooked).max()
        val from = ledger.accountIdsIn(openId).first { it != accountId }
        val name = ledger.accountName(accountId)
        val delta = principal - old
        val postings = if (delta.value > 0) {
            listOf(PostingLine(accountId, debit = delta), PostingLine(from, credit = delta))
        } else {
            listOf(PostingLine(accountId, credit = -delta), PostingLine(from, debit = -delta))
        }
        val id = ledger.postTransaction(
            day, "Principal correction: $name", postings,
            memo = "Principal corrected from ${old.formatInr(showPaise = true)} to ${principal.formatInr(showPaise = true)}",
        )
        val corrected = deposit.copy(principalPaise = principal.value)
        dao.updateFixedDeposit(corrected)
        if (lastBooked.isAfter(start) || deposit.confirmedOn != null) {
            // Interest was booked to lastBooked on the old principal; bring it to what the new one earns to that day.
            postInterestAdjustment(corrected, principal + corrected.interestTo(lastBooked) - ledger.balanceOn(accountId, day), day)
        }
        return id
    }

    /**
     * Deletes a deposit, its opening and interest entries and its account. A deposit tied to another by a renewal is refused
     * (delete the newer one first), as is one whose entries are reconciled or in a closed month.
     */
    suspend fun deleteDeposit(accountId: String) = ledger.inTransaction {
        dao.getFixedDeposit(accountId) ?: throw NoSuchElementException("No deposit with account $accountId")
        val entries = ledger.transactionIdsFor(accountId)
        val linked = dao.getAllFixedDeposits().map { it.accountId }.toSet() - accountId
        for (id in entries) {
            if (ledger.accountIdsIn(id).any { it in linked }) {
                throw IllegalLifecycleTransitionException("This deposit is linked to another by a renewal; delete the renewed deposit first")
            }
        }
        dao.deleteFixedDeposit(accountId)
        ledger.deleteEntries(entries, "Deposit deleted")
        ledger.deleteEmptyAccount(accountId)
    }

    // ---- SIPs ----

    /** Starts a monthly SIP into a fund. Instalments are proposed from [start]; each is confirmed with [payInstalment]. */
    suspend fun createSipPlan(holdingId: String, amount: Paise, dayOfMonth: Int, fromAccountId: String, start: LocalDate, end: LocalDate? = null): String {
        require(amount.value > 0) { "The SIP amount must be positive" }
        require(dayOfMonth in 1..31) { "Day of month must be 1 to 31" }
        require(end == null || end.isAfter(start)) { "A SIP must end after it starts" }
        check(requireHolding(holdingId).instrument == Instrument.MutualFund) { "A SIP goes into a mutual fund" }
        val id = newId()
        dao.insertSipPlan(SipPlanEntity(id, holdingId, amount.value, dayOfMonth, fromAccountId, start.toString(), end?.toString()))
        return id
    }

    /** Ends a SIP after [lastDate]; instalments due later are no longer proposed. */
    suspend fun stopSip(planId: String, lastDate: LocalDate) {
        val plan = dao.getSipPlan(planId) ?: throw NoSuchElementException("No SIP with id $planId")
        dao.updateSipPlan(plan.copy(endDate = lastDate.toString()))
    }

    /** Changes what a SIP pays and when. Instalments already paid keep the amount they were paid at. */
    suspend fun updateSip(planId: String, amount: Paise, dayOfMonth: Int, fromAccountId: String) {
        require(amount.value > 0) { "The SIP amount must be positive" }
        require(dayOfMonth in 1..31) { "Day of month must be 1 to 31" }
        val plan = dao.getSipPlan(planId) ?: throw NoSuchElementException("No SIP with id $planId")
        dao.updateSipPlan(plan.copy(amountPaise = amount.value, dayOfMonth = dayOfMonth, fromAccountId = fromAccountId))
    }

    /** Deletes a SIP and its skipped instalments. Orders it already placed stay, as the plain orders they are. */
    suspend fun deleteSip(planId: String) = ledger.inTransaction {
        dao.getSipPlan(planId) ?: throw NoSuchElementException("No SIP with id $planId")
        dao.detachOrdersFromPlan(planId)
        dao.deleteSkipsForPlan(planId)
        dao.deleteSipPlan(planId)
    }

    /**
     * Confirms an instalment as paid: the money goes In Transit for the fund, ready to be allotted units.
     * [due] must be one of the plan's own dates and not already paid; a skipped instalment can still be paid later.
     * Returns the order's id.
     */
    suspend fun payInstalment(planId: String, due: LocalDate): String = ledger.inTransaction {
        val plan = dao.getSipPlan(planId) ?: throw NoSuchElementException("No SIP with id $planId")
        val end = plan.endDate?.let(LocalDate::parse)
        require(sipDueDates(LocalDate.parse(plan.startDate), plan.dayOfMonth, due).lastOrNull() == due && (end == null || !due.isAfter(end))) {
            "That isn't one of this SIP's due dates"
        }
        val alreadyPaid = dao.getAllPending().any { it.sipPlanId == planId && it.orderDate == due.toString() && it.cancelTransactionId == null }
        check(!alreadyPaid) { "That instalment is already paid" }
        val holding = requireHolding(plan.holdingId)
        val name = database.ledgerDao().getAccount(holding.accountId)?.name ?: "fund"
        orderFund(plan.holdingId, due, Paise(plan.amountPaise), plan.fromAccountId, "SIP $name", sipPlanId = planId)
    }

    /** Skips an instalment on purpose: it stops being proposed, and still counts as missed. */
    suspend fun skipInstalment(planId: String, due: LocalDate) {
        dao.getSipPlan(planId) ?: throw NoSuchElementException("No SIP with id $planId")
        dao.insertSipSkip(SipSkipEntity(planId, due.toString()))
    }

    // ---- Fund purchases waiting for units (In Transit) ----

    /** Sends [amount] for a fund purchase: it leaves [fromAccountId] and waits In Transit until [allot] gives it units. */
    suspend fun orderFund(holdingId: String, date: LocalDate, amount: Paise, fromAccountId: String, payee: String, sipPlanId: String? = null): String {
        require(amount.value > 0) { "The amount must be positive" }
        val holding = requireHolding(holdingId)
        check(holding.instrument == Instrument.MutualFund) { "Only fund purchases go through In Transit" }
        return ledger.inTransaction {
            val inTransit = ledger.createAccountIfAbsent(IN_TRANSIT, AccountType.Asset, kind = AccountKind.Investment)
            val txn = ledger.postTransaction(date, payee, listOf(PostingLine(inTransit, debit = amount), PostingLine(fromAccountId, credit = amount)))
            val id = newId()
            dao.insertPending(PendingAllotmentEntity(id, holdingId, date.toString(), amount.value, txn, sipPlanId = sipPlanId))
            id
        }
    }

    /** Turns an open order into units: the In Transit money becomes [units] of the fund at [price] (implied by default), on [date]. */
    suspend fun allot(pendingId: String, date: LocalDate, units: Units, price: UnitPrice = UnitPrice(0)): String {
        require(units.micro > 0) { "Units allotted must be positive" }
        val pending = dao.getPending(pendingId) ?: throw NoSuchElementException("No order with id $pendingId")
        check(pending.isOpen) { "That order has already been allotted or cancelled" }
        require(!date.isBefore(LocalDate.parse(pending.orderDate))) { "Units can't be allotted before the order date" }
        val holding = requireHolding(pending.holdingId)
        requireNoLaterRestatement(holding.id, date)
        val amount = Paise(pending.amountPaise)
        val nav = if (price.tenThousandths > 0) price else impliedPrice(units, amount)
        return ledger.inTransaction {
            val inTransit = ledger.createAccountIfAbsent(IN_TRANSIT, AccountType.Asset, kind = AccountKind.Investment)
            val txn = ledger.postTransaction(
                date, "Allotment ${holding.symbol ?: ""}".trim(),
                listOf(PostingLine(holding.accountId, debit = amount, units = units, unitPrice = nav), PostingLine(inTransit, credit = amount)),
            )
            dao.insertLot(LotEntity(newId(), holding.id, date.toString(), units.micro, amount.value, defaultLock(holding, date)?.toString(), sourceTransactionId = txn))
            dao.updatePending(pending.copy(allotmentTransactionId = txn))
            txn
        }
    }

    /** Gives an open order's money back: it leaves In Transit and returns to the account it came from. */
    suspend fun cancelPending(pendingId: String, date: LocalDate): String {
        val pending = dao.getPending(pendingId) ?: throw NoSuchElementException("No order with id $pendingId")
        check(pending.isOpen) { "That order has already been allotted or cancelled" }
        return ledger.inTransaction {
            val inTransit = ledger.createAccountIfAbsent(IN_TRANSIT, AccountType.Asset, kind = AccountKind.Investment)
            val source = database.ledgerDao().getPostingsForTransaction(pending.orderTransactionId).first { it.creditPaise != null }.accountId
            val amount = Paise(pending.amountPaise)
            val txn = ledger.postTransaction(date, "Order cancelled", listOf(PostingLine(source, debit = amount), PostingLine(inTransit, credit = amount)))
            dao.updatePending(pending.copy(cancelTransactionId = txn))
            txn
        }
    }

    suspend fun recordPrice(holdingId: String, date: LocalDate, price: UnitPrice, source: String, status: PriceStatus, fetchedAt: Long = System.currentTimeMillis()) {
        requireHolding(holdingId)
        dao.insertPrice(PriceEntity(holdingId = holdingId, date = date.toString(), price = price.tenThousandths, source = source, status = status, fetchedAt = fetchedAt))
    }

    suspend fun latestPrice(holdingId: String): PriceEntity? = dao.latestPrice(holdingId)

    suspend fun holdings(): List<HoldingEntity> = dao.getAllHoldings()

    /** Holdings with units left, or an order on its way: the ones worth a price. */
    suspend fun heldHoldings(): List<HoldingEntity> {
        val waiting = dao.getAllPending().filter { it.isOpen }.map { it.holdingId }.toSet()
        return dao.getAllHoldings().filter { h -> h.id in waiting || openLots(h.id).any { it.remainingUnits.micro > 0 } }
    }

    /** Every download attempt, oldest first. */
    suspend fun fetchLog(): List<PriceFetchLogEntity> = dao.getAllFetchLog()

    /** Each holding's display name (its account's name), by holding id. */
    suspend fun holdingNames(): Map<String, String> =
        dao.getAllHoldings().associate { h -> h.id to (database.ledgerDao().getAccount(h.accountId)?.name ?: h.symbol ?: h.id) }

    /** Fills in an ISIN the exchange gave for a holding that has none, so every other source can find it too. Never replaces one. */
    suspend fun learnIsin(holdingId: String, isin: String) {
        val holding = requireHolding(holdingId)
        if (holding.isin == null && dao.holdingByIsin(isin) == null) dao.updateHolding(holding.copy(isin = isin))
    }

    /** Records what an exchange-traded fund invests in, as its AMFI category says, unless a type has been chosen already. */
    suspend fun learnFundClass(holdingId: String, fundClass: FundClass) {
        val holding = requireHolding(holdingId)
        if (holding.instrument == Instrument.Stock && holding.fundClass == null) dao.updateHolding(holding.copy(fundClass = fundClass))
    }

    /**
     * What an open order should have been allotted, from the first downloaded NAV on or after [from] (its order date by
     * default): the money less stamp duty, divided by that NAV, cut to the three decimals fund houses allot. Null while there is no such NAV.
     */
    suspend fun expectedAllotment(pendingId: String, from: LocalDate? = null): ExpectedAllotment? {
        val pending = dao.getPending(pendingId) ?: return null
        val start = from ?: LocalDate.parse(pending.orderDate)
        val nav = dao.firstPriceFrom(pending.holdingId, start.toString(), PriceSourceId.Amfi.key) ?: return null
        val date = LocalDate.parse(nav.date)
        val net = rules.afterStampDuty(Paise(pending.amountPaise), date)
        // paise ÷ (1/10,000 rupee) × 10⁸ micro-units, cut to thousandths of a unit.
        val micro = java.math.BigInteger.valueOf(net.value).multiply(java.math.BigInteger.valueOf(100_000_000)).divide(java.math.BigInteger.valueOf(nav.price)).toLong()
        return ExpectedAllotment(date, UnitPrice(nav.price), Units(micro / 1_000 * 1_000)).takeIf { it.units.micro > 0 }
    }

    suspend fun logFetch(entry: PriceFetchLogEntity) = dao.insertFetchLog(entry)

    /**
     * Stores a downloaded price with the status it has earned (plan.html → "Price status badges"): [PriceStatus.Stale] if
     * its date is more than [STALE_DAYS] old (a frozen NAV, a suspended stock), [PriceStatus.Suspicious] if it moved
     * more than 20% from the previous price within ten days, [PriceStatus.Mismatch] (for it and the manual price
     * it disagrees with) if a manual price for the same day differs by more than 1%, else [PriceStatus.Verified].
     * A price of zero or less is never stored. Returns null if nothing was stored.
     */
    suspend fun ingestPrice(holdingId: String, date: LocalDate, price: UnitPrice, source: String, today: LocalDate, fetchedAt: Long): PriceStatus? = ledger.inTransaction {
        if (price.tenThousandths <= 0) return@inTransaction null
        requireHolding(holdingId)
        val sameDay = dao.pricesFor(holdingId, date.toString())
        if (sameDay.any { it.source == source }) return@inTransaction null
        val manual = sameDay.firstOrNull { it.source == MANUAL_SOURCE }
        val previous = dao.latestPriceBefore(holdingId, date.toString())
        val status = when {
            date.isBefore(today.minusDays(STALE_DAYS)) -> PriceStatus.Stale
            manual != null && differsBy(price.tenThousandths, manual.price, 0.01) -> PriceStatus.Mismatch
            previous != null && !LocalDate.parse(previous.date).isBefore(date.minusDays(10)) && differsBy(price.tenThousandths, previous.price, 0.20) -> PriceStatus.Suspicious
            else -> PriceStatus.Verified
        }
        if (status == PriceStatus.Mismatch && manual != null) dao.updatePrice(manual.copy(status = PriceStatus.Mismatch))
        dao.insertPrice(PriceEntity(holdingId = holdingId, date = date.toString(), price = price.tenThousandths, source = source, status = status, fetchedAt = fetchedAt))
        status
    }

    private fun differsBy(a: Long, b: Long, fraction: Double) = b > 0 && kotlin.math.abs(a - b).toDouble() / b > fraction

    /** You've looked at a stale, suspicious or mismatched price and accept it: it becomes a confirmed (manual) price. */
    suspend fun confirmPrice(priceId: Long) {
        val price = dao.getPrice(priceId) ?: throw NoSuchElementException("No price with id $priceId")
        dao.updatePrice(price.copy(status = PriceStatus.Manual))
    }

    /** Settles a manual price that disagreed with a download: keep the downloaded one (now verified) or your own (now confirmed). */
    suspend fun resolveMismatch(holdingId: String, date: LocalDate, keepDownloaded: Boolean) = ledger.inTransaction {
        val rows = dao.pricesFor(holdingId, date.toString()).filter { it.status == PriceStatus.Mismatch }
        check(rows.isNotEmpty()) { "There's no mismatch to resolve on $date" }
        val (mine, downloaded) = rows.partition { it.source == MANUAL_SOURCE }
        if (keepDownloaded) {
            mine.forEach { dao.deletePrice(it.id) }
            downloaded.forEach { dao.updatePrice(it.copy(status = PriceStatus.Verified)) }
        } else {
            downloaded.forEach { dao.deletePrice(it.id) }
            mine.forEach { dao.updatePrice(it.copy(status = PriceStatus.Manual)) }
        }
    }

    private suspend fun requireHolding(id: String) = dao.getHolding(id) ?: throw NoSuchElementException("No holding with id $id")

    /** ELSS units are locked for three years from each purchase or allotment. */
    private fun defaultLock(holding: HoldingEntity, date: LocalDate): LocalDate? =
        if (holding.fundClass == FundClass.Elss) date.plusYears(ELSS_LOCK_YEARS) else null
}

/** The units an order should bring at the NAV of [date]. A suggestion: the fund house's statement is what counts. */
data class ExpectedAllotment(val date: LocalDate, val nav: UnitPrice, val units: Units)

/** Everything the Invest tab reads, in one consistent view. */
data class InvestSnapshot(
    val holdings: List<HoldingEntity>,
    val lots: List<LotEntity>,
    val consumptions: List<LotConsumptionEntity>,
    val prices: List<PriceEntity>,
    val corporateActions: List<CorporateActionEntity> = emptyList(),
    val pending: List<PendingAllotmentEntity> = emptyList(),
    val fixedDeposits: List<FixedDepositEntity> = emptyList(),
    val sipPlans: List<SipPlanEntity> = emptyList(),
    val sipSkips: List<SipSkipEntity> = emptyList(),
    val fetchLog: List<PriceFetchLogEntity> = emptyList(),
) {
    companion object { val Empty = InvestSnapshot(emptyList(), emptyList(), emptyList(), emptyList()) }
}

/** Where tax withheld at source waits until it is claimed (plan.html: TDS receivable). */
const val TDS_RECEIVABLE = "Assets:TDS Receivable"

/** Where fund purchases wait between payment and allotment (plan.html: "SIP via In Transit"). */
const val IN_TRANSIT = "Assets:Investments:In Transit"

private const val ELSS_LOCK_YEARS = 3L

/** A price older than this many days is shown as stale however it was obtained: longer than any run of market holidays. */
const val STALE_DAYS = 5L

/** The `source` of a price typed in by hand. */
const val MANUAL_SOURCE = "manual"
