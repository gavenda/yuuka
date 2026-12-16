package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.Provisional
import dev.gavenda.yuuka.data.local.dao.AccountDao
import dev.gavenda.yuuka.data.local.dao.CategoryDao
import dev.gavenda.yuuka.data.local.dao.SubscriptionDao
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.Subscription
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.LedgerEngine
import dev.gavenda.yuuka.domain.utcToday
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Monthly schedules posted automatically on-device by [dev.gavenda.yuuka.sync.SubscriptionRunner].
 */
class SubscriptionRepository(
    private val firestore: FirestoreStore,
    private val dao: SubscriptionDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val payeeRepository: PayeeRepository,
) {
    val subscriptions: Flow<List<Subscription>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun refresh() {
        // Synced as part of SyncRepository.fullSync().
    }

    suspend fun create(accountId: String, categoryId: String?, amount: Long, payee: String, notes: String, startOn: String) {
        val id = Ids.new(Ids.SUBSCRIPTION)
        val entity = Provisional.subscription(
            id = id,
            accountId = accountId,
            account = accountDao.byId(accountId),
            category = categoryId?.let { categoryDao.byId(it) },
            amount = amount,
            payee = payee,
            notes = notes,
            startOn = startOn,
        )
        dao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putSubscription(batch, uid, entity) }
        payeeRepository.remember(
            rawPayee = payee,
            kind = if (amount >= 0) "income" else "expense",
            accountId = accountId,
            categoryId = categoryId,
            notes = notes,
        )
    }

    suspend fun update(id: String, accountId: String, categoryId: String?, amount: Long, payee: String, notes: String, startOn: String?) {
        val current = dao.byId(id) ?: return
        val updated = current.copy(
            accountId = accountId,
            accountName = accountDao.byId(accountId)?.name,
            categoryId = categoryId,
            categoryName = categoryId?.let { categoryDao.byId(it)?.name },
            categoryColor = categoryId?.let { categoryDao.byId(it)?.color },
            amount = amount,
            payee = payee,
            notes = notes,
            startOn = startOn ?: current.startOn,
            dayOfMonth = startOn?.substring(8, 10)?.toInt() ?: current.dayOfMonth,
            nextRunOn = startOn ?: current.nextRunOn,
            updatedAt = Provisional.touchedAt(),
        )
        dao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putSubscription(batch, uid, updated) }
        payeeRepository.remember(
            rawPayee = payee,
            kind = if (amount >= 0) "income" else "expense",
            accountId = accountId,
            categoryId = categoryId,
            notes = notes,
        )
    }

    /** Resuming a paused subscription skips whatever fell due while paused rather than posting a backlog. */
    suspend fun setEnabled(id: String, enabled: Boolean) {
        val current = dao.byId(id) ?: return
        val nextRunOn = if (enabled && !current.enabled) {
            val todayStr = utcToday().toString()
            if (current.nextRunOn < todayStr) {
                LedgerEngine.firstOccurrenceOnOrAfter(current.dayOfMonth, todayStr)
            } else {
                current.nextRunOn
            }
        } else {
            current.nextRunOn
        }
        val updated = current.copy(enabled = enabled, nextRunOn = nextRunOn, updatedAt = Provisional.touchedAt())
        dao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putSubscription(batch, uid, updated) }
    }

    /** Everything it already posted stays: those are ordinary transactions, and this is only its schedule. */
    suspend fun delete(id: String) {
        dao.deleteById(id)
        firestore.commitAsync { uid, batch -> firestore.deleteSubscription(batch, uid, id) }
    }
}
