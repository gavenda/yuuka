package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.local.entity.PayeeEntity
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.Payee
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.ROUND_UP_PAYEE
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/** Remembered payees for the "what did I file this under last time" autosuggest. */
class PayeeRepository(
    private val firestore: FirestoreStore,
    database: YuukaDatabase,
) {
    private val dao = database.payeeDao()
    private val accountDao = database.accountDao()
    private val categoryDao = database.categoryDao()
    private val rememberMutex = Mutex()

    val payees: Flow<List<Payee>> = combine(
        dao.observeAll(),
        accountDao.observeAll(),
        categoryDao.observeAll(),
    ) { payees, accounts, categories ->
        val accountNames = accounts.associate { it.id to it.name }
        val categoryById = categories.associateBy { it.id }
        payees.map { entity ->
            val cat = entity.categoryId?.let { categoryById[it] }
            entity.toDomain(
                accountName = entity.accountId?.let { accountNames[it] },
                toAccountName = entity.toAccountId?.let { accountNames[it] },
                categoryName = cat?.name,
                categoryColor = cat?.color,
            )
        }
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
            payee.equals(ROUND_UP_PAYEE, ignoreCase = true) ||
            payee.equals(TRANSFER_FEE_PAYEE, ignoreCase = true)
        ) {
            return@withLock
        }

        val cleanAccountId = accountId?.trim()?.ifBlank { null }
        val cleanToAccountId = toAccountId?.trim()?.ifBlank { null }
        val cleanCategoryId = categoryId?.trim()?.ifBlank { null }
        val cleanNotes = notes.trim().take(1000)

        val now = Instant.now().toString()
        // Match in Kotlin for full Unicode case folding (SQLite COLLATE NOCASE is ASCII-only) and collapse any duplicates.
        val matches = dao.all().filter { it.payee.trim().equals(payee, ignoreCase = true) }
        val existing = matches.maxWithOrNull(compareBy<PayeeEntity> { it.lastUsedAt }.thenBy { it.usedCount })
        val duplicateIds = matches.map { it.id }.filter { it != existing?.id }
        val priorCount = matches.sumOf { it.usedCount.coerceAtLeast(1) }

        val entity = PayeeEntity(
            id = existing?.id ?: Ids.new(Ids.PAYEE),
            payee = payee,
            kind = kind,
            accountId = cleanAccountId,
            toAccountId = cleanToAccountId,
            categoryId = cleanCategoryId,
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
