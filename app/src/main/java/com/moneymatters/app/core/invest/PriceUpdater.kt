package com.moneymatters.app.core.invest

import android.content.SharedPreferences
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

enum class PriceSourceId(val key: String, val label: String) {
    Nse("nse", "NSE"),
    Bse("bse", "BSE"),
    Amfi("amfi", "AMFI"),
}

/**
 * Where prices come from: the files the two exchanges and AMFI publish every trading day. The exchange addresses have a
 * `{yyyyMMdd}` placeholder for the trading day. All three are settings, because files like these do move (plan.html → "Prices").
 */
data class PriceSources(val nseUrlTemplate: String, val amfiUrl: String, val bseUrlTemplate: String = BSE_DEFAULT) {
    companion object {
        private const val BSE_DEFAULT = "https://www.bseindia.com/download/BhavCopy/Equity/BhavCopy_BSE_CM_0_0_0_{yyyyMMdd}_F_0000.CSV"
        val Default = PriceSources(
            nseUrlTemplate = "https://nsearchives.nseindia.com/content/cm/BhavCopy_NSE_CM_0_0_0_{yyyyMMdd}_F_0000.csv.zip",
            amfiUrl = "https://portal.amfiindia.com/spages/NAVAll.txt",
        )

        /** Addresses that used to be the default. One saved from the settings page is not a choice, so it moves on with the default. */
        internal val Retired = setOf("https://www.amfiindia.com/spages/NAVAll.txt")
    }
}

/** The investor's chosen sources, kept in plain preferences (they are addresses, not secrets). */
class PriceSourcePrefs(private val prefs: SharedPreferences) {
    fun sources(): PriceSources = PriceSources(
        saved(KEY_NSE) ?: PriceSources.Default.nseUrlTemplate,
        saved(KEY_AMFI) ?: PriceSources.Default.amfiUrl,
        saved(KEY_BSE) ?: PriceSources.Default.bseUrlTemplate,
    )

    private fun saved(key: String) = prefs.getString(key, null)?.takeIf { it.isNotBlank() && it !in PriceSources.Retired }

    fun save(sources: PriceSources) {
        prefs.edit().putString(KEY_NSE, sources.nseUrlTemplate.trim()).putString(KEY_AMFI, sources.amfiUrl.trim()).putString(KEY_BSE, sources.bseUrlTemplate.trim()).apply()
    }

    private companion object {
        const val KEY_NSE = "nse_url_template"
        const val KEY_AMFI = "amfi_url"
        const val KEY_BSE = "bse_url_template"
    }
}

/** What one source's run did. [message] is shown as is; [httpStatus] is set when the download itself failed. */
data class SourceResult(
    val source: PriceSourceId,
    val ok: Boolean,
    val message: String,
    val rowsParsed: Int = 0,
    val rowsMatched: Int = 0,
    val pricesStored: Int = 0,
    val priceDate: LocalDate? = null,
    val httpStatus: Int? = null,
)

private const val LOOKBACK_WEEKDAYS = 7
private val FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")

/** By this hour both exchanges have normally published the day's closing prices. */
private const val CLOSES_OUT_HOUR = 19

/** How long to leave a source alone after an answer, so opening the app often doesn't ask again and again for a file that isn't out yet. */
private const val ASK_AGAIN_MILLIS = 3 * 60 * 60 * 1000L
private const val RECLASSIFY_MILLIS = 7 * 24 * 60 * 60 * 1000L

private fun ByteArray.isWebPage() = firstOrNull { !it.toInt().toChar().isWhitespace() } == '<'.code.toByte()

/** The last weekday on or before [date]: the trading day to ask for (holidays are found by the file not existing). */
fun lastWeekdayOnOrBefore(date: LocalDate): LocalDate {
    var d = date
    while (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) d = d.minusDays(1)
    return d
}

/**
 * Downloads closing prices (for shares, exchange-traded funds and listed bonds) and AMFI NAVs (for funds), matches them to
 * holdings by ISIN (NSE falls back to the symbol, and then keeps the ISIN it finds), and stores each with the status it has earned.
 * NSE is asked first; BSE prices whatever NSE doesn't have, or everything when NSE can't be reached. Every attempt, good or bad,
 * is logged, and a source that fails never stops the others.
 */
class PriceUpdater(
    private val invest: InvestRepository,
    private val fetcher: PriceFetcher,
    private val sources: () -> PriceSources,
    private val today: () -> LocalDate = LocalDate::now,
    private val now: () -> Long = System::currentTimeMillis,
    private val time: () -> LocalTime = LocalTime::now,
) {
    suspend fun refresh(): List<SourceResult> = refreshExchanges() + refreshAmfi()

    /**
     * Downloads only what is behind: a source is asked when something it prices has no price for the latest day it should have
     * published, and it hasn't answered in the last few hours. [offlineGapMillis] is how long to wait after a failed connection.
     */
    suspend fun refreshIfDue(offlineGapMillis: Long = 15 * 60 * 1000L, onStart: () -> Unit = {}): List<SourceResult> {
        val expected = lastWeekdayOnOrBefore(if (time().hour >= CLOSES_OUT_HOUR) today() else today().minusDays(1))
        val log = invest.fetchLog()
        fun askedRecently(source: PriceSourceId): Boolean {
            val last = log.lastOrNull { it.source == source.key } ?: return false
            return now() - last.attemptedAt < if (!last.ok && last.httpStatus == null && last.rowsParsed == 0) offlineGapMillis else ASK_AGAIN_MILLIS
        }
        suspend fun behind(holdings: List<HoldingEntity>) = holdings.any { h -> invest.latestPrice(h.id)?.let { LocalDate.parse(it.date).isBefore(expected) } != false }
        val held = invest.heldHoldings()
        val exchangesDue = !askedRecently(PriceSourceId.Nse) && behind(held.filter { it.instrument == Instrument.Stock || it.isListedBond })
        val fundsBehind = behind(held.filter { it.instrument == Instrument.MutualFund })
        val classifiedLately = log.any { it.source == PriceSourceId.Amfi.key && it.ok && now() - it.attemptedAt < RECLASSIFY_MILLIS }
        val amfiDue = !askedRecently(PriceSourceId.Amfi) && (fundsBehind || (!classifiedLately && held.any { it.isUnclassifiedEtf }))
        if (exchangesDue || amfiDue) onStart()
        return (if (exchangesDue) refreshExchanges() else emptyList()) + (if (amfiDue) listOf(refreshAmfi()) else emptyList())
    }

    suspend fun refreshNse(): SourceResult = record(download(PriceSourceId.Nse, listed()).result)

    suspend fun refreshAmfi(): SourceResult = record(downloadAmfi())

    private suspend fun listed() = invest.heldHoldings().filter { it.instrument == Instrument.Stock || it.isListedBond }

    private suspend fun refreshExchanges(): List<SourceResult> {
        val nse = download(PriceSourceId.Nse, listed())
        val left = nse.missing.filter { it.isin != null }
        if (left.isEmpty()) return listOf(record(nse.result))
        val bse = download(PriceSourceId.Bse, left, from = nse.result.priceDate)
        // Holding only BSE stocks doesn't mean NSE is failing: its file arrived and was read.
        val nseResult = if (nse.result.rowsParsed > 0 && bse.result.rowsMatched > 0) nse.result.copy(ok = true) else nse.result
        return listOf(record(nseResult), record(bse.result))
    }

    private suspend fun record(result: SourceResult): SourceResult {
        invest.logFetch(
            PriceFetchLogEntity(
                source = result.source.key, attemptedAt = now(), ok = result.ok, httpStatus = result.httpStatus,
                rowsParsed = result.rowsParsed, rowsMatched = result.rowsMatched, message = result.message, priceDate = result.priceDate?.toString(),
            ),
        )
        return result
    }

    private fun failed(source: PriceSourceId, message: String, httpStatus: Int? = null, parsed: Int = 0) =
        SourceResult(source, ok = false, message = message, rowsParsed = parsed, httpStatus = httpStatus)

    /** One exchange's run, and the holdings it had no price for. */
    private class ExchangeRun(val result: SourceResult, val missing: List<HoldingEntity>)

    private suspend fun download(source: PriceSourceId, holdings: List<HoldingEntity>, from: LocalDate? = null): ExchangeRun {
        if (holdings.isEmpty()) return ExchangeRun(SourceResult(source, ok = true, message = "No stocks to price."), emptyList())
        val template = if (source == PriceSourceId.Bse) sources().bseUrlTemplate else sources().nseUrlTemplate
        var day = lastWeekdayOnOrBefore(from ?: today())
        repeat(LOOKBACK_WEEKDAYS) {
            when (val result = fetcher.fetch(template.replace("{yyyyMMdd}", FILE_DATE.format(day)))) {
                // BSE answers a day it has no file for with its home page, not a 404.
                is FetchResult.Ok -> if (source == PriceSourceId.Bse && result.bytes.isWebPage()) day = lastWeekdayOnOrBefore(day.minusDays(1)) else return process(source, result.bytes, holdings)
                // No file that day: a holiday, or not published yet. Try the trading day before.
                is FetchResult.Failed -> if (result.httpStatus == 404) day = lastWeekdayOnOrBefore(day.minusDays(1)) else return ExchangeRun(failed(source, result.reason, result.httpStatus), holdings)
            }
        }
        return ExchangeRun(failed(source, "No ${source.label} file found for the last $LOOKBACK_WEEKDAYS trading days${if (source == PriceSourceId.Nse) " (404)" else ""}. The address may have changed.", 404), holdings)
    }

    private suspend fun process(source: PriceSourceId, bytes: ByteArray, holdings: List<HoldingEntity>): ExchangeRun {
        val rows = parseNse(unzipFirst(bytes) ?: bytes.toString(Charsets.UTF_8))
        if (rows.isEmpty()) return ExchangeRun(failed(source, "The file downloaded, but no prices could be read from it. Its format may have changed."), holdings)
        val index = NseIndex(rows)
        val names = invest.holdingNames()
        val matched = mutableListOf<HoldingEntity>()
        var stored = 0
        for (h in holdings) {
            // A symbol means one company on NSE only; BSE is matched by ISIN alone.
            val bySymbol = if (source == PriceSourceId.Nse && h.isin == null && h.instrument == Instrument.Stock) h.symbol?.let(index::bySymbol) else null
            val row = h.isin?.let(index::byIsin) ?: bySymbol ?: continue
            if (bySymbol != null) invest.learnIsin(h.id, bySymbol.isin)
            matched += h
            if (invest.ingestPrice(h.id, row.date, row.close, source.key, today(), now()) != null) stored++
        }
        val missing = holdings - matched.toSet()
        // Listed bonds often don't trade in a day, so one with no price is not worth a line.
        val stocks = holdings.count { it.instrument == Instrument.Stock }
        val missingStocks = missing.filter { it.instrument == Instrument.Stock }
        val bonds = matched.count { it.instrument == Instrument.Bond }
        val date = rows.maxOf { it.date }
        val counts = listOfNotNull(
            "${stocks - missingStocks.size} of $stocks stocks".takeIf { stocks > 0 },
            "$bonds ${if (bonds == 1) "bond" else "bonds"}".takeIf { bonds > 0 || stocks == 0 },
        ).joinToString(" and ")
        val note = if (missingStocks.isEmpty()) "" else ". Not found: ${missingStocks.joinToString { names[it.id] ?: it.symbol ?: it.id }}"
        val result = SourceResult(
            source, ok = matched.isNotEmpty() || stocks == 0,
            message = "Closing prices for $date: matched $counts$note",
            rowsParsed = rows.size, rowsMatched = matched.size, pricesStored = stored, priceDate = date,
        )
        return ExchangeRun(result, missing)
    }

    private suspend fun downloadAmfi(): SourceResult {
        val held = invest.heldHoldings()
        val holdings = held.filter { it.instrument == Instrument.MutualFund }
        val etfs = held.filter { it.isUnclassifiedEtf }
        if (holdings.isEmpty() && etfs.isEmpty()) return SourceResult(PriceSourceId.Amfi, ok = true, message = "No funds to price.")
        return when (val result = fetcher.fetch(sources().amfiUrl)) {
            is FetchResult.Failed -> failed(PriceSourceId.Amfi, result.reason, result.httpStatus)
            is FetchResult.Ok -> processAmfi(result.bytes.toString(Charsets.UTF_8), holdings, etfs)
        }
    }

    private suspend fun processAmfi(text: String, holdings: List<HoldingEntity>, etfs: List<HoldingEntity>): SourceResult {
        val rows = parseAmfi(text)
        if (rows.isEmpty()) return failed(PriceSourceId.Amfi, "The file downloaded, but no NAVs could be read from it. Its format may have changed.")
        if (etfs.isNotEmpty()) {
            val categories = rows.flatMap { row -> row.isins.map { it to row.category } }.toMap()
            for (etf in etfs) categories[etf.isin]?.let(::fundClassOf)?.let { invest.learnFundClass(etf.id, it) }
        }
        // One ISIN can appear on several lines (plans, old copies); the newest line with a real NAV wins.
        val byIsin = HashMap<String, AmfiRow>()
        for (row in rows) {
            val nav = row.nav ?: continue
            if (nav.tenThousandths <= 0 || row.date == null) continue
            for (isin in row.isins) if (byIsin[isin]?.date?.isBefore(row.date) != false) byIsin[isin] = row
        }
        val names = invest.holdingNames()
        var matched = 0
        var stored = 0
        val missing = mutableListOf<String>()
        for (h in holdings) {
            val label = names[h.id] ?: h.id
            val row = h.isin?.let(byIsin::get)
            if (row == null) { missing += if (h.isin == null) "$label (no ISIN saved)" else label; continue }
            matched++
            if (invest.ingestPrice(h.id, row.date!!, row.nav!!, PriceSourceId.Amfi.key, today(), now()) != null) stored++
        }
        val date = rows.mapNotNull { it.date }.maxOrNull()
        val note = if (missing.isEmpty()) "" else ". Not found: ${missing.joinToString()}"
        return SourceResult(
            PriceSourceId.Amfi, ok = matched > 0 || holdings.isEmpty(),
            message = if (holdings.isEmpty()) "Fund list for $date read." else "NAVs${date?.let { " for $it" } ?: ""}: matched $matched of ${holdings.size} funds$note",
            rowsParsed = rows.size, rowsMatched = matched, pricesStored = stored, priceDate = date,
        )
    }
}
