package dev.gavenda.yuuka.sync

import android.content.Context
import android.util.Log
import androidx.work.*
import dev.gavenda.yuuka.auth.AuthManager
import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.local.dao.*
import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.model.SecurityKinds
import dev.gavenda.yuuka.data.remote.*
import dev.gavenda.yuuka.domain.LedgerEngine
import dev.gavenda.yuuka.repository.SyncRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

private const val TAG = "BackgroundJobs"
private const val MAX_CATCH_UP = 12
private const val BACKFILL_PER_RUN = 20
private const val BACKFILL_DAYS = 366L
private const val LOGOS_PER_RUN = 5
private const val LOGO_RECHECK_DAYS = 90L
private const val HELD_UITF_HOURS = 6L
private const val CATALOGUE_UITF_HOURS = 24L
private const val ETF_STALE_HOURS = 6L

/**
 * Posts every enabled subscription whose `nextRunOn <= today (UTC)` as an ordinary
 * automated transaction (`source = "subscription"`, `occurredTime = null`), using
 * deterministic [Ids.stable] so repeated runs across retries or devices never duplicate rows.
 */
class SubscriptionRunner(
    private val firestore: FirestoreStore,
    private val subscriptionDao: SubscriptionDao,
    private val transactionDao: TransactionDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val syncRepository: SyncRepository,
) {
    suspend fun runDue(now: Instant = Instant.now()): Int {
        val through = now.atZone(ZoneOffset.UTC).toLocalDate().toString()
        val nowIso = now.toString()
        val due = subscriptionDao.all()
            .filter { it.enabled && it.nextRunOn <= through }
            .sortedWith(compareBy<SubscriptionEntity> { it.nextRunOn }.thenBy { it.id })
        if (due.isEmpty()) return 0

        var posted = 0
        for (sub in due) {
            try {
                val occurrences = mutableListOf<Pair<String, String>>()
                var date = sub.nextRunOn
                while (date <= through && occurrences.size < MAX_CATCH_UP) {
                    val next = LedgerEngine.nextOccurrence(sub.dayOfMonth, date)
                    occurrences += date to next
                    date = next
                }
                if (occurrences.isEmpty()) continue

                val account = accountDao.byId(sub.accountId) ?: continue
                val category = sub.categoryId?.let { categoryDao.byId(it) }
                val newTxns = mutableListOf<TransactionEntity>()

                for ((occDate, _) in occurrences) {
                    val txnId = Ids.stable(Ids.TRANSACTION, sub.id, occDate)
                    if (transactionDao.byId(txnId) != null) continue
                    newTxns += TransactionEntity(
                        id = txnId,
                        accountId = sub.accountId,
                        accountName = account.name,
                        categoryId = sub.categoryId,
                        categoryName = category?.name,
                        categoryColor = category?.color,
                        amount = sub.amount,
                        occurredOn = occDate,
                        payee = sub.payee,
                        notes = sub.notes,
                        transferId = null,
                        feeTransferId = null,
                        source = "subscription",
                        automated = true,
                        runningBalance = account.balance + sub.amount,
                        createdAt = nowIso,
                        updatedAt = nowIso,
                    )
                }

                val lastPosted = occurrences.last().first
                val nextRun = occurrences.last().second
                val updatedSub = sub.copy(nextRunOn = nextRun, lastRunOn = lastPosted, updatedAt = nowIso)

                if (newTxns.isNotEmpty()) {
                    transactionDao.insertRows(newTxns)
                    posted += newTxns.size
                }
                subscriptionDao.upsert(updatedSub)

                firestore.commitAsync { uid, batch ->
                    newTxns.forEach { firestore.putTransaction(batch, uid, it, emptyList()) }
                    firestore.putSubscription(batch, uid, updatedSub)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Subscription ${sub.id} failed", e)
            }
        }

        if (posted > 0) {
            syncRepository.recomputeLocalLedger()
        }
        return posted
    }
}

/**
 * On-device market price runner replacing the Cloudflare Worker crons:
 * - PSE stocks latest close (PHISIX), historical backfill for held stocks, and PSE Edge logos.
 * - UITF NAVPU scraping (uitf.com.ph) for held/due trust entities.
 * - Held ETF price refresh (Yahoo Finance).
 */
class MarketDataRunner(
    private val firestore: FirestoreStore,
    private val investmentDao: InvestmentDao,
    private val phisix: PhisixClient,
    private val uitf: UitfClient,
    private val yahoo: YahooEtfClient,
    private val syncRepository: SyncRepository,
) {
    suspend fun runAll(now: Instant = Instant.now(), forceStocks: Boolean = false) {
        var changed = false
        runCatching { if (refreshPseStocks(now, forceStocks)) changed = true }
            .onFailure { Log.w(TAG, "PSE refresh failed", it) }
        runCatching { if (backfillHeldStocks(now)) changed = true }
            .onFailure { Log.w(TAG, "PSE backfill failed", it) }
        runCatching { if (resolveHeldLogos(now)) changed = true }
            .onFailure { Log.w(TAG, "PSE logo lookup failed", it) }
        runCatching { if (refreshDueUitf(now)) changed = true }
            .onFailure { Log.w(TAG, "UITF refresh failed", it) }
        runCatching { if (refreshStaleEtfs(now)) changed = true }
            .onFailure { Log.w(TAG, "ETF refresh failed", it) }
        if (changed) {
            syncRepository.invalidateSummariesOnly()
        }
    }

    suspend fun refreshPseStocks(now: Instant = Instant.now(), force: Boolean = false): Boolean {
        val day = PhisixClient.latestCloseDay(now)
        val existingStocks = investmentDao.securitiesByKind(SecurityKinds.STOCK)
        if (!force) {
            val latest = existingStocks.maxOfOrNull { it.asOf }
            if (latest != null && latest >= day) return false
        }

        val quotes = phisix.fetchAllStocks() ?: return false
        val nowIso = now.toString()
        val bySym = existingStocks.associateBy { it.symbol }.toMutableMap()
        val heldSyms = investmentDao.trades().mapTo(hashSetOf()) { it.symbol }
        val newPrices = mutableListOf<StockPriceEntity>()

        for (q in quotes) {
            val prev = bySym[q.symbol]
            bySym[q.symbol] = SecurityEntity(
                symbol = q.symbol,
                name = q.name,
                price = q.priceE4,
                changeBp = q.changeBp,
                asOf = day,
                logoUrl = prev?.logoUrl,
                kind = SecurityKinds.STOCK,
                provider = null,
                providerId = null,
                classification = null,
                currency = "PHP",
                exchange = null,
                logoCheckedAt = prev?.logoCheckedAt,
                updatedAt = nowIso,
            )
            if (q.symbol in heldSyms) {
                newPrices += StockPriceEntity(q.symbol, day, q.priceE4)
            }
        }

        val updatedList = bySym.values.sortedBy { it.symbol }
        investmentDao.insertSecurities(updatedList)
        if (newPrices.isNotEmpty()) investmentDao.insertPrices(newPrices)

        runCatching {
            firestore.putMarketSecurities("stocks", updatedList)
            for (sym in heldSyms) {
                if (bySym.containsKey(sym)) {
                    firestore.putPriceHistory(sym, investmentDao.pricesFor(sym), investmentDao.gapsFor(sym))
                }
            }
        }
        return true
    }

    suspend fun backfillHeldStocks(now: Instant = Instant.now(), budget: Int = BACKFILL_PER_RUN): Boolean {
        val stockSyms = investmentDao.securitiesByKind(SecurityKinds.STOCK).mapTo(hashSetOf()) { it.symbol }
        val held = investmentDao.trades().map { it.symbol }.distinct().filter { it in stockSyms }.sorted()
        if (held.isEmpty()) return false

        val end = LocalDate.parse(PhisixClient.latestCloseDay(now))
        val from = end.minusDays(BACKFILL_DAYS)
        val wanted = mutableListOf<Pair<String, String>>()

        for (sym in held) {
            val have = (investmentDao.pricesFor(sym).map { it.day } + investmentDao.gapsFor(sym).map { it.day }).toHashSet()
            var d = end
            while (!d.isBefore(from)) {
                if (d.dayOfWeek.value < 6 && d.toString() !in have) {
                    wanted += sym to d.toString()
                }
                d = d.minusDays(1)
            }
        }
        if (wanted.isEmpty()) return false

        wanted.sortWith(compareByDescending<Pair<String, String>> { it.second }.thenBy { it.first })
        val touchedSyms = hashSetOf<String>()
        for ((sym, day) in wanted.take(budget)) {
            val close = runCatching { phisix.fetchHistoricalClose(sym, day) }.getOrNull()
            if (close != null) {
                investmentDao.insertPrices(listOf(StockPriceEntity(sym, day, close)))
            } else {
                investmentDao.insertGaps(listOf(StockPriceGapEntity(sym, day)))
            }
            touchedSyms += sym
        }
        touchedSyms.forEach { sym ->
            runCatching {
                firestore.putPriceHistory(sym, investmentDao.pricesFor(sym), investmentDao.gapsFor(sym))
            }
        }
        return touchedSyms.isNotEmpty()
    }

    suspend fun resolveHeldLogos(now: Instant = Instant.now(), budget: Int = LOGOS_PER_RUN): Boolean {
        val staleCutoff = now.minusSeconds(LOGO_RECHECK_DAYS * 86400).toString()
        val heldSyms = investmentDao.trades().mapTo(hashSetOf()) { it.symbol }
        val stocks = investmentDao.securitiesByKind(SecurityKinds.STOCK)
        val candidates = stocks
            .filter { it.symbol in heldSyms && (it.logoCheckedAt == null || it.logoCheckedAt < staleCutoff) }
            .sortedWith(compareBy<SecurityEntity> { it.logoCheckedAt != null }.thenBy { it.symbol })
            .take(budget)
        if (candidates.isEmpty()) return false

        val nowIso = now.toString()
        var updated = false
        for (sec in candidates) {
            val logo = runCatching { phisix.fetchLogo(sec.symbol) }.getOrElse { continue }
            investmentDao.upsertSecurity(sec.copy(logoUrl = logo, logoCheckedAt = nowIso))
            updated = true
        }
        if (updated) {
            runCatching { firestore.putMarketSecurities("stocks", investmentDao.securitiesByKind(SecurityKinds.STOCK)) }
        }
        return updated
    }

    suspend fun refreshDueUitf(now: Instant = Instant.now()): Boolean {
        var providers = investmentDao.allFundProviders()
        if (providers.isEmpty()) {
            val fetched = uitf.fetchProviders()
            if (fetched.isEmpty()) return false
            providers = fetched.map { FundProviderEntity(it.id, it.name, null) }
            investmentDao.replaceFundProviders(providers)
            runCatching { firestore.putFundProviders(providers) }
            return false
        }

        val heldSyms = investmentDao.trades().mapTo(hashSetOf()) { it.symbol }
        val existingFunds = investmentDao.securitiesByKind(SecurityKinds.FUND)
        val heldProviderIds = existingFunds.filter { it.symbol in heldSyms }.mapNotNullTo(hashSetOf()) { it.providerId }

        val heldCutoff = now.minusSeconds(HELD_UITF_HOURS * 3600).toString()
        val catCutoff = now.minusSeconds(CATALOGUE_UITF_HOURS * 3600).toString()
        val due = providers
            .filter { p ->
                p.checkedAt == null ||
                    p.checkedAt < catCutoff ||
                    (p.id in heldProviderIds && p.checkedAt < heldCutoff)
            }
            .sortedWith(
                compareByDescending<FundProviderEntity> { it.id in heldProviderIds }
                    .thenBy { it.checkedAt != null }
                    .thenBy { it.checkedAt ?: "" },
            )
            .firstOrNull() ?: return false

        val nowIso = now.toString()
        investmentDao.upsertFundProviders(listOf(due.copy(checkedAt = nowIso)))

        val page = uitf.fetchProviderPage(due.id) ?: return false
        val bySym = existingFunds.associateBy { it.symbol }.toMutableMap()
        val touchedHeld = hashSetOf<String>()

        for (fund in page.funds) {
            val sym = UitfClient.fundSymbol(fund.fundId)
            val prev = bySym[sym]
            if (prev != null && prev.asOf > page.asOf) continue

            val priorClose = investmentDao.pricesFor(sym)
                .filter { it.day < page.asOf && it.close > 0 }
                .maxByOrNull { it.day }
                ?.close
            val changeBp = priorClose?.let { (((fund.navE4 - it) * 10_000.0) / it).roundToLong() }

            bySym[sym] = SecurityEntity(
                symbol = sym,
                name = fund.name,
                price = fund.navE4,
                changeBp = changeBp,
                asOf = page.asOf,
                logoUrl = null,
                kind = SecurityKinds.FUND,
                provider = due.name,
                providerId = due.id,
                classification = fund.classification.ifBlank { null },
                currency = "PHP",
                exchange = null,
                logoCheckedAt = null,
                updatedAt = nowIso,
            )
            investmentDao.insertPrices(listOf(StockPriceEntity(sym, page.asOf, fund.navE4)))
            if (sym in heldSyms) touchedHeld += sym
        }

        val updatedFunds = bySym.values.sortedBy { it.symbol }
        investmentDao.insertSecurities(updatedFunds)
        runCatching {
            firestore.putFundProviders(investmentDao.allFundProviders())
            firestore.putMarketSecurities("funds", updatedFunds)
            for (sym in touchedHeld) {
                firestore.putPriceHistory(sym, investmentDao.pricesFor(sym), investmentDao.gapsFor(sym))
            }
        }
        return true
    }

    suspend fun refreshStaleEtfs(now: Instant = Instant.now()): Boolean {
        val cutoff = now.minusSeconds(ETF_STALE_HOURS * 3600).toString()
        val heldSyms = investmentDao.trades().mapTo(hashSetOf()) { it.symbol }
        val etfs = investmentDao.securitiesByKind(SecurityKinds.ETF)
        val due = etfs
            .filter { it.updatedAt < cutoff }
            .sortedWith(compareByDescending<SecurityEntity> { it.symbol in heldSyms }.thenBy { it.updatedAt })
            .take(10)
        if (due.isEmpty()) return false

        val nowIso = now.toString()
        var changed = false
        for (etf in due) {
            val chart = runCatching { yahoo.fetchChart(etf.symbol, range = "5d") }.getOrNull()
            if (chart != null) {
                investmentDao.upsertSecurity(
                    etf.copy(
                        name = chart.name,
                        price = chart.priceE4,
                        changeBp = chart.changeBp,
                        asOf = chart.asOf,
                        currency = chart.currency,
                        exchange = chart.exchange,
                        updatedAt = nowIso,
                    ),
                )
                investmentDao.insertPrices(chart.closes.map { (d, c) -> StockPriceEntity(etf.symbol, d, c) })
                runCatching {
                    firestore.putPriceHistory(etf.symbol, investmentDao.pricesFor(etf.symbol), investmentDao.gapsFor(etf.symbol))
                }
                changed = true
            } else {
                investmentDao.upsertSecurity(etf.copy(updatedAt = nowIso))
            }
        }
        if (changed) {
            runCatching { firestore.putMarketSecurities("etfs", investmentDao.securitiesByKind(SecurityKinds.ETF)) }
        }
        return changed
    }

    /** Resolves an ETF by symbol from Yahoo Finance (1y history), storing it in Room & Firestore. */
    suspend fun resolveEtf(symbol: String): SecurityEntity? {
        val chart = yahoo.fetchChart(symbol, range = "1y") ?: return null
        val nowIso = Instant.now().toString()
        val entity = SecurityEntity(
            symbol = chart.symbol,
            name = chart.name,
            price = chart.priceE4,
            changeBp = chart.changeBp,
            asOf = chart.asOf,
            logoUrl = null,
            kind = SecurityKinds.ETF,
            provider = null,
            providerId = null,
            classification = null,
            currency = chart.currency,
            exchange = chart.exchange,
            logoCheckedAt = null,
            updatedAt = nowIso,
        )
        investmentDao.upsertSecurity(entity)
        investmentDao.insertPrices(chart.closes.map { (d, c) -> StockPriceEntity(symbol, d, c) })
        runCatching {
            firestore.putMarketSecurities("etfs", investmentDao.securitiesByKind(SecurityKinds.ETF))
            firestore.putPriceHistory(symbol, investmentDao.pricesFor(symbol), investmentDao.gapsFor(symbol))
        }
        return entity
    }
}

/**
 * Periodic WorkManager job replacing Cloudflare Worker crons:
 * pulls cloud state, posts any due subscriptions, and refreshes PSE/UITF/ETF market prices.
 */
class BackgroundSyncWorker(
    context: Context,
    params: WorkerParameters,
    private val authManager: AuthManager,
    private val syncRepository: SyncRepository,
    private val subscriptionRunner: SubscriptionRunner,
    private val marketDataRunner: MarketDataRunner,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (authManager.currentUid == null) return Result.success()
        return try {
            syncRepository.fullSync()
            subscriptionRunner.runDue()
            marketDataRunner.runAll()
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Background sync failed", e)
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "yuuka-background-sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<BackgroundSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
