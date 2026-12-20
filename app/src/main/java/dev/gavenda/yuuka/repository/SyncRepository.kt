package dev.gavenda.yuuka.repository

import androidx.room3.withWriteTransaction
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.mergePayeeHistory
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Coordinates cloud sync from Firestore into normalized Room tables. */
class SyncRepository(
    private val database: YuukaDatabase,
    private val firestore: FirestoreStore,
) {
    private val syncMutex = Mutex()

    /** Pulls the full user ledger + packed market data from Cloud Firestore and replaces Room atomically. */
    suspend fun fullSync() = syncMutex.withLock {
        val cloud = firestore.pullAll()
        val mergedPayees = mergePayeeHistory(cloud.payees, database.payeeDao().all())

        database.withWriteTransaction {
            database.settingsDao().upsert(cloud.settings)
            if (cloud.roundUpRule != null) database.roundUpRuleDao().upsert(cloud.roundUpRule) else database.roundUpRuleDao().clear()
            database.accountTypeDao().replaceAll(cloud.accountTypes)
            database.accountDao().replaceAll(cloud.accounts)
            database.categoryDao().replaceAll(cloud.categories)
            database.tagDao().replaceAll(cloud.tags)
            database.transactionDao().replaceAll(cloud.transactions, cloud.tagLinks)
            database.budgetDao().replaceAll(cloud.budgets)
            database.incomePlanDao().replaceAll(cloud.incomePlans)
            database.payeeDao().replaceAll(mergedPayees.payees)
            database.subscriptionDao().replaceAll(cloud.subscriptions)
            database.interestRuleDao().replaceAll(cloud.interestRules)
            database.cashbackRuleDao().replaceAll(cloud.cashbackRules)
            database.investmentDao().replaceSecurities(cloud.securities)
            database.investmentDao().replaceFundProviders(cloud.fundProviders)
            database.investmentDao().replaceTrades(cloud.trades)
            if (cloud.prices.isNotEmpty()) database.investmentDao().insertPrices(cloud.prices)
            if (cloud.gaps.isNotEmpty()) database.investmentDao().insertGaps(cloud.gaps)
        }
        if (mergedPayees.toUpsert.isNotEmpty() || mergedPayees.toDeleteIds.isNotEmpty()) {
            firestore.commitAsync { uid, batch ->
                mergedPayees.toUpsert.forEach { firestore.putPayee(batch, uid, it) }
                mergedPayees.toDeleteIds.forEach { firestore.deletePayee(batch, uid, it) }
            }
        }
    }

    /** Clears all local Room tables on explicit sign-out. */
    suspend fun clearLocalData() {
        database.withWriteTransaction {
            database.settingsDao().clear()
            database.roundUpRuleDao().clear()
            database.accountTypeDao().clear()
            database.accountDao().clear()
            database.categoryDao().clear()
            database.tagDao().clear()
            database.transactionDao().clear()
            database.budgetDao().clear()
            database.incomePlanDao().clear()
            database.payeeDao().clear()
            database.subscriptionDao().clear()
            database.interestRuleDao().clear()
            database.cashbackRuleDao().clear()
            database.investmentDao().clearTrades()
            database.investmentDao().clearSecurities()
            database.investmentDao().clearPrices()
            database.investmentDao().clearGaps()
            database.investmentDao().clearFundProviders()
        }
        firestore.resetPending()
    }
}
