package dev.gavenda.yuuka.repository

import androidx.room3.withWriteTransaction
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.local.dao.*
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.LedgerEngine
import dev.gavenda.yuuka.domain.mergePayeeHistory
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates cloud sync from Firestore into Room and keeps all local derived
 * fields (account balances, tag totals, running balances, summaries, trends)
 * consistent after every sync or local write.
 */
class SyncRepository(
    private val database: YuukaDatabase,
    private val firestore: FirestoreStore,
    private val accountDao: AccountDao,
    private val accountTypeDao: AccountTypeDao,
    private val categoryDao: CategoryDao,
    private val tagDao: TagDao,
    private val settingsDao: SettingsDao,
    private val roundUpRuleDao: RoundUpRuleDao,
    private val transferDao: TransferDao,
    private val transactionDao: TransactionDao,
    private val budgetDao: BudgetDao,
    private val incomePlanDao: IncomePlanDao,
    private val summaryDao: SummaryDao,
    private val payeeDao: PayeeDao,
    private val subscriptionDao: SubscriptionDao,
    private val investmentDao: InvestmentDao,
) {
    private val syncMutex = Mutex()
    private val _synced = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val synced: SharedFlow<Unit> = _synced.asSharedFlow()

    // Retained as no-ops so TransactionsViewModel stays cleanly decoupled.
    fun markTransactionsFresh() {}
    suspend fun discardStaleTransactions() {}

    /**
     * Pulls the full user ledger + packed market data from Cloud Firestore,
     * computes every derived figure locally, and replaces Room atomically.
     */
    suspend fun fullSync() = syncMutex.withLock {
        val cloud = firestore.pullAll()
        // Merge with local payee history so unsynced/in-flight remembered payees are never wiped
        // by a concurrent pull and any cross-device duplicates collapse into a single canonical row.
        val mergedPayees = mergePayeeHistory(cloud.payees, payeeDao.all())
        val derived = LedgerEngine.recompute(
            accountTypes = cloud.accountTypes,
            accounts = cloud.accounts,
            categories = cloud.categories,
            tags = cloud.tags,
            transactions = cloud.transactions,
            tagLinks = cloud.tagLinks,
            payees = mergedPayees.payees,
            subscriptions = cloud.subscriptions,
            trades = cloud.trades,
            securities = cloud.securities,
        )

        database.withWriteTransaction {
            settingsDao.upsert(cloud.settings)
            if (cloud.roundUpRule != null) roundUpRuleDao.upsert(cloud.roundUpRule) else roundUpRuleDao.clear()
            accountTypeDao.replaceAll(derived.accountTypes)
            accountDao.replaceAll(derived.accounts)
            categoryDao.replaceAll(cloud.categories)
            tagDao.replaceAll(derived.tags)
            transferDao.replaceAll(cloud.transfers)
            transactionDao.replaceAll(derived.transactions, cloud.tagLinks)
            budgetDao.replaceAll(cloud.budgets)
            incomePlanDao.replaceAll(cloud.incomePlans)
            payeeDao.replaceAll(derived.payees)
            subscriptionDao.replaceAll(derived.subscriptions)
            investmentDao.replaceSecurities(cloud.securities)
            investmentDao.replaceFundProviders(cloud.fundProviders)
            investmentDao.replaceTrades(derived.trades)
            if (cloud.prices.isNotEmpty()) investmentDao.insertPrices(cloud.prices)
            if (cloud.gaps.isNotEmpty()) investmentDao.insertGaps(cloud.gaps)
            summaryDao.clear()
        }
        if (mergedPayees.toUpsert.isNotEmpty() || mergedPayees.toDeleteIds.isNotEmpty()) {
            firestore.commitAsync { uid, batch ->
                mergedPayees.toUpsert.forEach { firestore.putPayee(batch, uid, it) }
                mergedPayees.toDeleteIds.forEach { firestore.deletePayee(batch, uid, it) }
            }
        }
        _synced.tryEmit(Unit)
    }

    /**
     * Recomputes all derived ledger values locally from Room after a mutation
     * (account balances, running balances, tag counts/totals, account type counts,
     * denormalized names/colors) and invalidates cached summaries so Dashboard and
     * Budget re-derive fresh figures immediately.
     */
    suspend fun recomputeLocalLedger() {
        val derived = LedgerEngine.recompute(
            accountTypes = accountTypeDao.all(),
            accounts = accountDao.all(),
            categories = categoryDao.all(),
            tags = tagDao.all(),
            transactions = transactionDao.all(),
            tagLinks = transactionDao.allTagLinks(),
            payees = payeeDao.all(),
            subscriptions = subscriptionDao.all(),
            trades = investmentDao.trades(),
            securities = investmentDao.allSecurities(),
        )
        database.withWriteTransaction {
            accountTypeDao.insertAll(derived.accountTypes)
            accountDao.insertAll(derived.accounts)
            tagDao.insertAll(derived.tags)
            transactionDao.insertRows(derived.transactions)
            payeeDao.insertAll(derived.payees)
            subscriptionDao.insertAll(derived.subscriptions)
            investmentDao.insertTrades(derived.trades)
            summaryDao.clear()
        }
        _synced.tryEmit(Unit)
    }

    /** Clears cached summary/trend rows (e.g. after budget, income plan, or market price updates). */
    suspend fun invalidateSummariesOnly() {
        summaryDao.clear()
        _synced.tryEmit(Unit)
    }

    /** Clears all local Room tables on explicit sign-out. */
    suspend fun clearLocalData() {
        database.withWriteTransaction {
            settingsDao.clear()
            roundUpRuleDao.clear()
            accountTypeDao.clear()
            accountDao.clear()
            categoryDao.clear()
            tagDao.clear()
            transferDao.clear()
            transactionDao.clear()
            budgetDao.clear()
            incomePlanDao.clear()
            summaryDao.clear()
            payeeDao.clear()
            subscriptionDao.clear()
            investmentDao.clearTrades()
            investmentDao.clearSecurities()
            investmentDao.clearPrices()
            investmentDao.clearGaps()
            investmentDao.clearFundProviders()
        }
        firestore.resetPending()
    }
}
