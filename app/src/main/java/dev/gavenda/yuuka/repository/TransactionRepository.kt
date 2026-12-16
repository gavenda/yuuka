package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.Provisional
import dev.gavenda.yuuka.data.local.dao.*
import dev.gavenda.yuuka.data.local.entity.TransactionEntity
import dev.gavenda.yuuka.data.local.entity.TransactionTagEntity
import dev.gavenda.yuuka.data.local.entity.TransferEntity
import dev.gavenda.yuuka.data.local.entity.toDomain
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.Transaction
import dev.gavenda.yuuka.data.model.TransactionFilters
import dev.gavenda.yuuka.data.model.TransactionPage
import dev.gavenda.yuuka.data.model.UNCATEGORIZED_FILTER_ID
import dev.gavenda.yuuka.data.remote.ApiError
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.data.remote.FxClient
import dev.gavenda.yuuka.data.remote.dto.ExchangeRate
import dev.gavenda.yuuka.domain.positions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** What a transfer cost, in the source account's currency: an ordinary expense under a standard category. */
data class TransferFee(val amount: Long, val categoryId: String?)

/** The payee a transfer's fee posts under. */
const val TRANSFER_FEE_PAYEE = "Transfer fee"

/**
 * Local-first transaction repository backed by Room and synced to Cloud Firestore.
 */
class TransactionRepository(
    private val firestore: FirestoreStore,
    private val fxClient: FxClient,
    private val syncRepository: SyncRepository,
    private val payeeRepository: PayeeRepository,
    private val dao: TransactionDao,
    private val transferDao: TransferDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val roundUpRuleDao: RoundUpRuleDao,
    private val investmentDao: InvestmentDao,
) {
    private suspend fun storeLocal(rows: List<TransactionEntity>, tagIds: List<String>) =
        dao.saveLocal(rows, rows.flatMap { row -> tagIds.map { TransactionTagEntity(row.id, it) } })

    fun observePage(filters: TransactionFilters, limit: Int, offset: Int = 0): Flow<List<Transaction>> {
        return dao.observePage(
            month = filters.month,
            filterAccounts = filters.accountIds.isNotEmpty(),
            accountIds = filters.accountIds.toList(),
            filterCategories = filters.categoryIds.isNotEmpty(),
            categoryIds = (filters.categoryIds - UNCATEGORIZED_FILTER_ID).toList(),
            categoryNone = UNCATEGORIZED_FILTER_ID in filters.categoryIds,
            filterTags = filters.tagIds.isNotEmpty(),
            tagIds = filters.tagIds.toList(),
            search = filters.search?.takeIf { it.isNotBlank() },
            limit = limit,
            offset = offset,
        ).map { list -> list.map { it.toDomain() } }
    }

    private suspend fun countMatching(filters: TransactionFilters): Int = dao.countPage(
        month = filters.month,
        filterAccounts = filters.accountIds.isNotEmpty(),
        accountIds = filters.accountIds.toList(),
        filterCategories = filters.categoryIds.isNotEmpty(),
        categoryIds = (filters.categoryIds - UNCATEGORIZED_FILTER_ID).toList(),
        categoryNone = UNCATEGORIZED_FILTER_ID in filters.categoryIds,
        filterTags = filters.tagIds.isNotEmpty(),
        tagIds = filters.tagIds.toList(),
        search = filters.search?.takeIf { it.isNotBlank() },
    )

    /** Answers the filtered total immediately from Room (all user transactions are kept locally). */
    suspend fun refreshPage(filters: TransactionFilters, limit: Int, offset: Int): TransactionPage {
        val total = countMatching(filters)
        val count = (total - offset).coerceIn(0, limit)
        return TransactionPage(transactions = List(count) { placeholderTxn() }, total = total, limit = limit, offset = offset)
    }

    suspend fun resync(filters: TransactionFilters, loaded: Int): Pair<Int, Int> {
        val total = countMatching(filters)
        return total to minOf(total, loaded.coerceAtLeast(50))
    }

    /** Returns the "Save the Change" round-up this create triggered, if any — its destination-account leg. */
    suspend fun createTransaction(
        accountId: String,
        categoryId: String?,
        amount: Long,
        occurredOn: String,
        payee: String,
        notes: String,
        tagIds: List<String>,
    ): Transaction? {
        val id = Ids.new(Ids.TRANSACTION)
        val account = accountDao.byId(accountId)
        val category = categoryId?.let { categoryDao.byId(it) }

        val row = Provisional.transaction(id, accountId, account, category, amount, occurredOn, payee, notes)
        val roundUpIds = Triple(Ids.new(Ids.TRANSFER), Ids.new(Ids.TRANSACTION), Ids.new(Ids.TRANSACTION))
        val roundUp = buildRoundUp(row, roundUpIds)

        storeLocal(listOfNotNull(row, roundUp?.first, roundUp?.second), tagIds)
        val roundUpTransfer = if (roundUp != null) {
            dao.deleteTagLinks(listOf(roundUp.first.id, roundUp.second.id))
            TransferEntity(roundUpIds.first, "round_up", row.createdAt).also { transferDao.upsert(it) }
        } else {
            null
        }

        firestore.commitAsync { uid, batch ->
            firestore.putTransaction(batch, uid, row, tagIds)
            if (roundUp != null && roundUpTransfer != null) {
                firestore.putTransfer(batch, uid, roundUpTransfer)
                firestore.putTransaction(batch, uid, roundUp.first, emptyList())
                firestore.putTransaction(batch, uid, roundUp.second, emptyList())
            }
        }

        payeeRepository.remember(
            rawPayee = payee,
            kind = if (amount >= 0) "income" else "expense",
            accountId = accountId,
            categoryId = categoryId,
            notes = notes,
        )
        syncRepository.recomputeLocalLedger()

        return roundUp?.second?.toDomain(emptyList())
    }

    private suspend fun buildRoundUp(
        purchase: TransactionEntity,
        ids: Triple<String, String, String>,
    ): Pair<TransactionEntity, TransactionEntity>? {
        val rule = roundUpRuleDao.current() ?: return null
        val destinationId = rule.destinationAccountId ?: return null
        if (!rule.enabled) return null

        val source = accountDao.byId(purchase.accountId) ?: return null
        if (!source.roundUpSource || purchase.accountId == destinationId) return null

        val amount = Provisional.roundUpFor(purchase.amount, rule.roundTo)
        if (amount <= 0) return null

        val category = rule.categoryId?.let { categoryDao.byId(it) }
        val (transferId, fromId, toId) = ids

        return Provisional.transaction(
            id = fromId,
            accountId = purchase.accountId,
            account = source,
            category = category,
            amount = -amount,
            occurredOn = purchase.occurredOn,
            payee = Provisional.ROUND_UP_PAYEE,
            notes = "",
            transferId = transferId,
            source = "round_up",
        ) to Provisional.transaction(
            id = toId,
            accountId = destinationId,
            account = accountDao.byId(destinationId),
            category = category,
            amount = amount,
            occurredOn = purchase.occurredOn,
            payee = Provisional.ROUND_UP_PAYEE,
            notes = "",
            transferId = transferId,
            source = "round_up",
        )
    }

    suspend fun updateTransaction(
        id: String,
        accountId: String,
        categoryId: String?,
        amount: Long,
        occurredOn: String,
        payee: String,
        notes: String,
        tagIds: List<String>,
    ) {
        val existing = dao.byId(id)
        val effectiveOccurredOn = if (existing?.source == "subscription") occurredOn.take(10) else occurredOn
        val row = Provisional.transaction(
            id = id,
            accountId = accountId,
            account = accountDao.byId(accountId),
            category = categoryId?.let { categoryDao.byId(it) },
            amount = amount,
            occurredOn = effectiveOccurredOn,
            payee = payee,
            notes = notes,
            transferId = existing?.transferId,
            feeTransferId = existing?.feeTransferId,
            source = existing?.source ?: "manual",
        ).copy(
            automated = existing?.automated ?: false,
            createdAt = existing?.createdAt ?: Provisional.touchedAt(),
        )
        storeLocal(listOf(row), tagIds)

        firestore.commitAsync { uid, batch -> firestore.putTransaction(batch, uid, row, tagIds) }
        if (existing?.transferId == null && existing?.feeTransferId == null) {
            payeeRepository.remember(
                rawPayee = payee,
                kind = if (amount >= 0) "income" else "expense",
                accountId = accountId,
                categoryId = categoryId,
                notes = notes,
            )
        }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun adjustAccountBalance(accountId: String, balance: Long, occurredOn: String, payee: String, notes: String) {
        val account = accountDao.byId(accountId) ?: throw ApiError(404, "Account not found.")
        val difference = balance - account.balance
        if (difference == 0L) throw ApiError(400, "Account is already at that balance.")
        val id = Ids.new(Ids.TRANSACTION)
        val finalPayee = payee.ifBlank { "Balance adjustment" }

        val row = Provisional.transaction(
            id = id,
            accountId = accountId,
            account = account,
            category = null,
            amount = difference,
            occurredOn = occurredOn,
            payee = finalPayee,
            notes = notes,
        )
        storeLocal(listOf(row), emptyList())

        firestore.commitAsync { uid, batch -> firestore.putTransaction(batch, uid, row, emptyList()) }
        if (payee.isNotBlank()) {
            payeeRepository.remember(
                rawPayee = payee,
                kind = if (difference >= 0) "income" else "expense",
                accountId = accountId,
                categoryId = null,
                notes = notes,
            )
        }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun createTransfer(
        fromAccountId: String,
        toAccountId: String,
        categoryId: String?,
        amount: Long,
        toAmount: Long,
        occurredOn: String,
        payee: String,
        notes: String,
        tagIds: List<String>,
        fee: TransferFee?,
    ) {
        val transferId = Ids.new(Ids.TRANSFER)
        val fromId = Ids.new(Ids.TRANSACTION)
        val toId = Ids.new(Ids.TRANSACTION)
        val feeId = fee?.let { Ids.new(Ids.TRANSACTION) }

        val legs = legsFor(transferId, fromId, toId, fromAccountId, toAccountId, categoryId, amount, toAmount, occurredOn, payee, notes)
        val transfer = TransferEntity(transferId, "manual", legs.first().createdAt)
        transferDao.upsert(transfer)
        storeLocal(legs, tagIds)

        val feeRow = fee?.let { storeFee(feeId!!, transferId, fromAccountId, it, occurredOn) }

        firestore.commitAsync { uid, batch ->
            firestore.putTransfer(batch, uid, transfer)
            legs.forEach { firestore.putTransaction(batch, uid, it, tagIds) }
            feeRow?.let { firestore.putTransaction(batch, uid, it, emptyList()) }
        }

        // Only remember a transfer's payee when the user actually typed one (never the composed `A → B`).
        val derivedName = Provisional.transferName(accountDao.byId(fromAccountId), accountDao.byId(toAccountId))
        val trimmedPayee = payee.trim()
        if (trimmedPayee.isNotEmpty() && trimmedPayee != derivedName) {
            payeeRepository.remember(
                rawPayee = trimmedPayee,
                kind = "transfer",
                accountId = fromAccountId,
                toAccountId = toAccountId,
                categoryId = categoryId,
                notes = notes,
            )
        }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun updateTransfer(
        transferId: String,
        fromId: String,
        fromAccountId: String,
        toAccountId: String,
        categoryId: String?,
        amount: Long,
        toAmount: Long,
        occurredOn: String,
        payee: String,
        notes: String,
        tagIds: List<String>,
        fee: TransferFee?,
        knownFeeId: String?,
    ) {
        val existingLegs = dao.byTransferId(transferId)
        val existingFrom = existingLegs.firstOrNull { it.id == fromId }
        val existingTo = existingLegs.firstOrNull { it.id != fromId }
        val toId = existingTo?.id ?: Ids.new(Ids.TRANSACTION)
        val existingFee = knownFeeId?.let { dao.byId(it) } ?: dao.feeOf(transferId)
        val feeId = existingFee?.id ?: Ids.new(Ids.TRANSACTION)

        val rawLegs = legsFor(transferId, fromId, toId, fromAccountId, toAccountId, categoryId, amount, toAmount, occurredOn, payee, notes)
        val legs = listOf(
            rawLegs[0].copy(
                createdAt = existingFrom?.createdAt ?: rawLegs[0].createdAt,
                source = existingFrom?.source ?: "manual",
            ),
            rawLegs[1].copy(
                createdAt = existingTo?.createdAt ?: rawLegs[1].createdAt,
                source = existingTo?.source ?: "manual",
            ),
        )
        storeLocal(legs, tagIds)

        val feeRow = when {
            fee != null -> storeFee(feeId, transferId, fromAccountId, fee, occurredOn, existingFee?.createdAt)
            existingFee != null -> {
                dao.deleteLocal(existingFee.id, null)
                null
            }
            else -> null
        }

        firestore.commitAsync { uid, batch ->
            legs.forEach { firestore.putTransaction(batch, uid, it, tagIds) }
            when {
                feeRow != null -> firestore.putTransaction(batch, uid, feeRow, emptyList())
                existingFee != null -> firestore.deleteTransaction(batch, uid, existingFee.id)
            }
        }
        val derivedName = Provisional.transferName(accountDao.byId(fromAccountId), accountDao.byId(toAccountId))
        val priorDerivedName = if (existingFrom != null && existingTo != null) {
            "${existingFrom.accountName ?: "—"} → ${existingTo.accountName ?: "—"}"
        } else {
            null
        }
        val trimmedPayee = payee.trim()
        if (trimmedPayee.isNotEmpty() && trimmedPayee != derivedName && trimmedPayee != priorDerivedName) {
            payeeRepository.remember(
                rawPayee = trimmedPayee,
                kind = "transfer",
                accountId = fromAccountId,
                toAccountId = toAccountId,
                categoryId = categoryId,
                notes = notes,
            )
        }
        syncRepository.recomputeLocalLedger()
    }

    private suspend fun legsFor(
        transferId: String,
        fromId: String,
        toId: String,
        fromAccountId: String,
        toAccountId: String,
        categoryId: String?,
        amount: Long,
        toAmount: Long,
        occurredOn: String,
        payee: String,
        notes: String,
    ): List<TransactionEntity> {
        val from = accountDao.byId(fromAccountId)
        val to = accountDao.byId(toAccountId)
        val category = categoryId?.let { categoryDao.byId(it) }
        val name = payee.ifBlank { Provisional.transferName(from, to) }

        return listOf(
            Provisional.transaction(fromId, fromAccountId, from, category, -amount, occurredOn, name, notes, transferId),
            Provisional.transaction(toId, toAccountId, to, category, toAmount, occurredOn, name, notes, transferId),
        )
    }

    private suspend fun storeFee(
        id: String,
        transferId: String,
        fromAccountId: String,
        fee: TransferFee,
        occurredOn: String,
        existingCreatedAt: String? = null,
    ): TransactionEntity {
        val account = accountDao.byId(fromAccountId)
        val category = fee.categoryId?.let { categoryDao.byId(it) }
        val row = Provisional.transaction(
            id, fromAccountId, account, category, -fee.amount, occurredOn, TRANSFER_FEE_PAYEE, "", feeTransferId = transferId,
        ).let { if (existingCreatedAt != null) it.copy(createdAt = existingCreatedAt) else it }
        dao.saveLocal(listOf(row), emptyList())
        return row
    }

    suspend fun transfer(transferId: String): List<Transaction> =
        dao.transferWithTags(transferId).map { it.toDomain() }

    /** Direct on-device FX lookup (Frankfurter + open.er-api.com). Online only. */
    suspend fun exchangeRate(from: String, to: String, date: String): ExchangeRate =
        fxClient.exchangeRate(from, to, date) ?: throw ApiError(404, "No exchange rate available.")

    suspend fun deleteTransactionOrTransfer(transaction: Transaction) {
        val transferId = transaction.transferId
        if (transferId != null) {
            val legIds = dao.byTransferId(transferId).map { it.id }
            val feeId = dao.feeOf(transferId)?.id
            dao.deleteLocal(transaction.id, transferId)
            transferDao.deleteById(transferId)
            firestore.commitAsync { uid, batch ->
                firestore.deleteTransfer(batch, uid, transferId)
                legIds.forEach { firestore.deleteTransaction(batch, uid, it) }
                feeId?.let { firestore.deleteTransaction(batch, uid, it) }
            }
            syncRepository.recomputeLocalLedger()
            return
        }

        // If this transaction is a trade's cash leg, validate and delete the trade with it.
        val trade = investmentDao.tradeByTransactionId(transaction.id)
        if (trade != null) {
            val remaining = investmentDao.trades().filter { it.id != trade.id }.map { it.toDomain() }
            if (positions(remaining) == null) {
                throw ApiError(409, "Deleting this trade would leave a later sell without enough shares.")
            }
            investmentDao.deleteTrade(trade.id)
        }

        dao.deleteLocal(transaction.id, null)
        firestore.commitAsync { uid, batch ->
            firestore.deleteTransaction(batch, uid, transaction.id)
            trade?.let { firestore.deleteTrade(batch, uid, it.id) }
        }
        syncRepository.recomputeLocalLedger()
    }

    private fun placeholderTxn() = Transaction(
        id = "", accountId = "", amount = 0, occurredOn = "", payee = "", runningBalance = 0,
    )
}
