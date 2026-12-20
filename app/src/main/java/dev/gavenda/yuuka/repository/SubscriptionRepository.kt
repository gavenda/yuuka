package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.local.entity.SubscriptionEntity
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.Subscription
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.firstOccurrenceOnOrAfter
import dev.gavenda.yuuka.domain.utcToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.Instant

/** Monthly schedules posted automatically on-device by [dev.gavenda.yuuka.sync.SubscriptionRunner]. */
class SubscriptionRepository(
    private val firestore: FirestoreStore,
    database: YuukaDatabase,
    private val payeeRepository: PayeeRepository,
) {
    private val dao = database.subscriptionDao()
    private val accountDao = database.accountDao()
    private val categoryDao = database.categoryDao()

    val subscriptions: Flow<List<Subscription>> = combine(
        dao.observeAll(),
        accountDao.observeAll(),
        categoryDao.observeAll(),
    ) { subs, accounts, categories ->
        val accNames = accounts.associate { it.id to it.name }
        val catsById = categories.associateBy { it.id }
        subs.map { s ->
            val cat = s.categoryId?.let { catsById[it] }
            s.toDomain(
                accountName = accNames[s.accountId],
                categoryName = cat?.name,
                categoryColor = cat?.color,
            )
        }
    }.flowOn(Dispatchers.Default)

    suspend fun create(accountId: String, categoryId: String?, amount: Long, payee: String, notes: String, startOn: String) {
        val now = Instant.now().toString()
        val entity = SubscriptionEntity(
            id = Ids.new(Ids.SUBSCRIPTION),
            accountId = accountId,
            categoryId = categoryId,
            amount = amount,
            payee = payee,
            notes = notes,
            startOn = startOn,
            dayOfMonth = startOn.substring(8, 10).toInt(),
            nextRunOn = startOn,
            lastRunOn = null,
            enabled = true,
            createdAt = now,
            updatedAt = now,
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
            categoryId = categoryId,
            amount = amount,
            payee = payee,
            notes = notes,
            startOn = startOn ?: current.startOn,
            dayOfMonth = startOn?.substring(8, 10)?.toInt() ?: current.dayOfMonth,
            nextRunOn = startOn ?: current.nextRunOn,
            updatedAt = Instant.now().toString(),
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
                firstOccurrenceOnOrAfter(current.dayOfMonth, todayStr)
            } else {
                current.nextRunOn
            }
        } else {
            current.nextRunOn
        }
        val updated = current.copy(enabled = enabled, nextRunOn = nextRunOn, updatedAt = Instant.now().toString())
        dao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putSubscription(batch, uid, updated) }
    }

    /** Everything it already posted stays: those are ordinary transactions, and this is only its schedule. */
    suspend fun delete(id: String) {
        dao.deleteById(id)
        firestore.commitAsync { uid, batch -> firestore.deleteSubscription(batch, uid, id) }
    }
}
