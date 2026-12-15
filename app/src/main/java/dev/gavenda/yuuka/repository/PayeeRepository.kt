package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.Provisional
import dev.gavenda.yuuka.data.local.dao.AccountDao
import dev.gavenda.yuuka.data.local.dao.CategoryDao
import dev.gavenda.yuuka.data.local.dao.PayeeDao
import dev.gavenda.yuuka.data.local.entity.PayeeEntity
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.Payee
import dev.gavenda.yuuka.data.remote.FirestoreStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Remembered payees for the "what did I file this under last time" autosuggest. */
class PayeeRepository(
    private val firestore: FirestoreStore,
    private val dao: PayeeDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
) {
    val payees: Flow<List<Payee>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    /** Payees live locally in Room (kept in sync by [SyncRepository.fullSync] and [remember]). */
    suspend fun refresh(limit: Int = 50) {
        // Local Room table is already authoritative between full syncs.
    }

    /**
     * Records what a payee was filed under (newest use wins, matching case-insensitively).
     * Never remembers blank names, "Save the Change", or "Transfer fee".
     */
    suspend fun remember(
        rawPayee: String,
        kind: String,
        accountId: String?,
        toAccountId: String? = null,
        categoryId: String?,
        notes: String,
    ) {
        val payee = rawPayee.trim()
        if (payee.isEmpty() || payee == Provisional.ROUND_UP_PAYEE || payee == TRANSFER_FEE_PAYEE) return

        val now = Provisional.touchedAt()
        val existing = dao.byNameIgnoreCase(payee)
        val acc = accountId?.let { accountDao.byId(it) }
        val toAcc = toAccountId?.let { accountDao.byId(it) }
        val cat = categoryId?.let { categoryDao.byId(it) }

        val entity = PayeeEntity(
            id = existing?.id ?: Ids.new(Ids.PAYEE),
            payee = payee,
            kind = kind,
            accountId = accountId,
            accountName = acc?.name,
            toAccountId = toAccountId,
            toAccountName = toAcc?.name,
            categoryId = categoryId,
            categoryName = cat?.name,
            categoryColor = cat?.color,
            notes = notes,
            usedCount = (existing?.usedCount ?: 0) + 1,
            lastUsedAt = now,
            createdAt = existing?.createdAt?.ifBlank { now } ?: now,
            updatedAt = now,
        )
        dao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putPayee(batch, uid, entity) }
    }
}
