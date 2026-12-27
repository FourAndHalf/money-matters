package com.moneymatters.app.core.invest

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.moneymatters.app.core.ledger.LedgerDatabaseProvider
import com.moneymatters.app.core.ledger.LedgerRepository
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

private const val WORK_NAME = "daily-price-download"

/** The job this one replaces; installs that still have it scheduled drop it. */
private const val WEEKLY_WORK_NAME = "weekly-price-download"
private const val PERIOD_HOURS = 12L
private val MORNING = LocalTime.of(7, 30)
private val EVENING = LocalTime.of(19, 30)

/** Milliseconds from [now] until the next run: the evening, once closing prices are out, or the morning, once every NAV is. */
fun millisUntilNextPriceRun(now: LocalDateTime): Long {
    val today = now.toLocalDate()
    val next = listOf(today.atTime(MORNING), today.atTime(EVENING), today.plusDays(1).atTime(MORNING)).first { it.isAfter(now) }
    return Duration.between(now, next).toMillis()
}

/** Twice a day, downloads whatever prices are behind, even when the app isn't open. Weekends and holidays cost little: nothing is behind. */
class PriceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val database = LedgerDatabaseProvider.get(context)
        val ledger = LedgerRepository(database)
        val rules = CapitalGainsRules.load(context)
        val invest = InvestRepository(database, ledger, rules)
        val sources = PriceSourcePrefs(context.getSharedPreferences("price_sources", Context.MODE_PRIVATE))
        val results = PriceUpdater(invest, HttpPriceFetcher(), sources::sources).refreshIfDue(offlineGapMillis = 0)
        // A failed source is logged for the Prices screen; retrying only helps when the connection (not the file) was the problem.
        return if (results.any { !it.ok && it.message.startsWith("Couldn't connect") }) Result.retry() else Result.success()
    }

    companion object {
        /** Schedules the runs once; calling it again on every launch leaves the existing schedule alone. */
        fun schedule(context: Context, now: LocalDateTime = LocalDateTime.now(ZoneId.systemDefault())) {
            val request = PeriodicWorkRequestBuilder<PriceWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setInitialDelay(millisUntilNextPriceRun(now), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(WEEKLY_WORK_NAME)
            work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
