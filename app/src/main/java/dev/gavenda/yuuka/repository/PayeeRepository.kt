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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Remembered payees for the "what did I file this under last time" autosuggest. */
class PayeeRepository(
    private val firestore: FirestoreStore,
    private val dao: PayeeDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
) {
    private val rememberMutex = Mutex()

    val payees: Flow<List<Payee>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    /** Payees live locally in Room (kept in sync by [SyncRepository.fullSync] and [remember]). */
    suspend fun refresh() {
        // Local Room table is already authoritative between full syncs.
    }

    /**
     * Records what a payee was filed under (newest use wins, matching Unicode case-insensitively).
     * Never remembers blank names, "Save the Change", or "Transfer fee".
     */
    suspend fun remember(
        rawPayee: String,
        kind: String,
        accountId: String?,
        toAccountId: String? = null,
        categoryId: String?,
        notes: String,
    ) = rememberMutex.withLock {
        val payee = rawPayee.trim().take(200)
        if (
            payee.isEmpty() ||
            payee.equals(Provisional.ROUND_UP_PAYEE, ignoreCase = true) ||
            payee.equals(TRANSFER_FEE_PAYEE, ignoreCase = true)
        ) {
            return@withLock
        }

        val cleanAccountId = accountId?.trim()?.ifBlank { null }
        val cleanToAccountId = toAccountId?.trim()?.ifBlank { null }
        val cleanCategoryId = categoryId?.trim()?.ifBlank { null }
        val cleanNotes = notes.trim().take(1000)

        val now = Provisional.touchedAt()
        // Match in Kotlin for full Unicode case folding (SQLite COLLATE NOCASE is ASCII-only) and collapse any duplicates.
        val matches = dao.all().filter { it.payee.trim().equals(payee, ignoreCase = true) }
        val existing = matches.maxWithOrNull(compareBy<PayeeEntity> { it.lastUsedAt }.thenBy { it.usedCount })
        val duplicateIds = matches.map { it.id }.filter { it != existing?.id }
        val priorCount = matches.sumOf { it.usedCount.coerceAtLeast(1) }

        val acc = cleanAccountId?.let { accountDao.byId(it) }
        val toAcc = cleanToAccountId?.let { accountDao.byId(it) }
        val cat = cleanCategoryId?.let { categoryDao.byId(it) }

        val entity = PayeeEntity(
            id = existing?.id ?: Ids.new(Ids.PAYEE),
            payee = payee,
            kind = kind,
            accountId = cleanAccountId,
            accountName = acc?.name,
            toAccountId = cleanToAccountId,
            toAccountName = toAcc?.name,
            categoryId = cleanCategoryId,
            categoryName = cat?.name,
            categoryColor = cat?.color,
            notes = cleanNotes,
            usedCount = priorCount + 1,
            lastUsedAt = now,
            createdAt = existing?.createdAt?.ifBlank { now } ?: now,
            updatedAt = now,
        )
        dao.upsert(entity)
        duplicateIds.forEach { dao.deleteById(it) }
        firestore.commitAsync { uid, batch ->
            firestore.putPayee(batch, uid, entity)
            duplicateIds.forEach { firestore.deletePayee(batch, uid, it) }
        }
    }
}
