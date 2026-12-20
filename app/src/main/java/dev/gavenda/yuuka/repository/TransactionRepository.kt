package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.local.entity.TransactionEntity
import dev.gavenda.yuuka.data.local.entity.TransactionTagEntity
import dev.gavenda.yuuka.data.local.entity.toDomain
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.Transaction
import dev.gavenda.yuuka.data.model.TransactionFilters
import dev.gavenda.yuuka.data.model.UNCATEGORIZED_FILTER_ID
import dev.gavenda.yuuka.data.remote.ApiError
import dev.gavenda.yuuka.data.remote.ExchangeRate
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.data.remote.FxClient
import dev.gavenda.yuuka.domain.CASHBACK_PAYEE
import dev.gavenda.yuuka.domain.LedgerEngine
import dev.gavenda.yuuka.domain.ROUND_UP_PAYEE
import dev.gavenda.yuuka.domain.calculateCashback
import dev.gavenda.yuuka.domain.positions
import dev.gavenda.yuuka.domain.roundUpFor
import dev.gavenda.yuuka.domain.transferName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import java.time.Instant

/** What a transfer cost, in the source account's currency: an ordinary expense under a standard category. */
data class TransferFee(val amount: Long, val categoryId: String?)

/** The payee a transfer's fee posts under. */
const val TRANSFER_FEE_PAYEE = "Transfer fee"

/** Automations triggered by creating a manual transaction: optional Save the Change round-up and/or cashback credit. */
data class CreateTransactionResult(
    val roundUp: Transaction? = null,
    val cashback: Transaction? = null,
)

/**
 * Local-first transaction repository backed by Room and synced to Cloud Firestore.
 */
class TransactionRepository(
    private val firestore: FirestoreStore,
    private val fxClient: FxClient,
    private val payeeRepository: PayeeRepository,
    database: YuukaDatabase,
) {
    private val dao = database.transactionDao()
    private val accountDao = database.accountDao()
    private val categoryDao = database.categoryDao()
    private val roundUpRuleDao = database.roundUpRuleDao()
    private val cashbackRuleDao = database.cashbackRuleDao()
    private val investmentDao = database.investmentDao()

    private val runningBalances: Flow<Map<String, Long>> = combine(
        accountDao.observeAll(),
        dao.observeAll(),
    ) { accounts, transactions ->
        LedgerEngine.computeRunningBalances(accounts, transactions)
    }.conflate().flowOn(Dispatchers.Default)

    private fun newTransaction(
        id: String,
        accountId: String,
        categoryId: String?,
        amount: Long,
        occurredOn: String,
        payee: String,
        notes: String,
        transferId: String? = null,
        feeTransferId: String? = null,
        source: String = "manual",
        createdAt: String? = null,
    ): TransactionEntity {
        val now = Instant.now().toString()
        return TransactionEntity(
            id = id,
            accountId = accountId,
            categoryId = categoryId,
            amount = amount,
            occurredOn = occurredOn,
            payee = payee,
            notes = notes,
            transferId = transferId,
            feeTransferId = feeTransferId,
            source = source,
            createdAt = createdAt ?: now,
            updatedAt = now,
        )
    }

    private suspend fun storeLocal(rows: List<TransactionEntity>, tagIds: List<String>) =
        dao.upsert(rows, rows.flatMap { row -> tagIds.map { TransactionTagEntity(row.id, it) } })

    fun observeFiltered(filters: TransactionFilters): Flow<List<Transaction>> = combine(
        dao.observeFiltered(
            filterAccounts = filters.accountIds.isNotEmpty(),
            accountIds = filters.accountIds.toList(),
            filterCategories = filters.categoryIds.isNotEmpty(),
            categoryIds = (filters.categoryIds - UNCATEGORIZED_FILTER_ID).toList(),
            categoryNone = UNCATEGORIZED_FILTER_ID in filters.categoryIds,
            filterTags = filters.tagIds.isNotEmpty(),
            tagIds = filters.tagIds.toList(),
            search = filters.search?.takeIf { it.isNotBlank() },
        ),
        accountDao.observeAll(),
        categoryDao.observeAll(),
        runningBalances,
    ) { list, accounts, categories, balances ->
        val accountNames = accounts.associate { it.id to it.name }
        val categoryById = categories.associateBy { it.id }
        list.map { item ->
            val txn = item.transaction
            val cat = txn.categoryId?.let { categoryById[it] }
            item.toDomain(
                accountName = accountNames[txn.accountId],
                categoryName = cat?.name,
                categoryColor = cat?.color,
                runningBalance = balances[txn.id] ?: 0L,
            )
        }
    }

    /** Returns any automations this create triggered: a "Save the Change" round-up leg and/or a cashback credit. */
    suspend fun createTransaction(
        accountId: String,
        categoryId: String?,
        amount: Long,
        occurredOn: String,
        payee: String,
        notes: String,
        tagIds: List<String>,
    ): CreateTransactionResult {
        val row = newTransaction(Ids.new(Ids.TRANSACTION), accountId, categoryId, amount, occurredOn, payee, notes)
        val roundUpIds = Triple(Ids.new(Ids.TRANSFER), Ids.new(Ids.TRANSACTION), Ids.new(Ids.TRANSACTION))
        val roundUp = buildRoundUp(row, roundUpIds)
        val cashback = buildCashback(row)

        dao.upsert(
            transactions = listOfNotNull(row, roundUp?.first, roundUp?.second, cashback),
            links = tagIds.map { TransactionTagEntity(row.id, it) },
        )

        firestore.commitAsync { uid, batch ->
            firestore.putTransaction(batch, uid, row, tagIds)
            if (roundUp != null) {
                firestore.putTransaction(batch, uid, roundUp.first, emptyList())
                firestore.putTransaction(batch, uid, roundUp.second, emptyList())
            }
            if (cashback != null) {
                firestore.putTransaction(batch, uid, cashback, emptyList())
            }
        }

        payeeRepository.remember(
            rawPayee = payee,
            kind = if (amount >= 0) "income" else "expense",
            accountId = accountId,
            categoryId = categoryId,
            notes = notes,
        )

        val roundUpDomain = roundUp?.second?.let { destLeg ->
            destLeg.toDomain(accountName = accountDao.byId(destLeg.accountId)?.name)
        }
        val cashbackDomain = cashback?.let { cb ->
            cb.toDomain(accountName = accountDao.byId(cb.accountId)?.name)
        }
        return CreateTransactionResult(roundUp = roundUpDomain, cashback = cashbackDomain)
    }

    private suspend fun buildCashback(purchase: TransactionEntity): TransactionEntity? {
        if (purchase.amount >= 0L) return null
        val rule = cashbackRuleDao.byAccountId(purchase.accountId) ?: return null
        if (!rule.enabled) return null

        val earnedThisMonth = if (rule.monthlyCap != null) {
            val month = purchase.occurredOn.take(7)
            dao.byAccountId(purchase.accountId)
                .filter { it.source == "cashback" && it.amount > 0L && it.occurredOn.startsWith(month) }
                .sumOf { it.amount }
        } else {
            0L
        }

        val amount = calculateCashback(purchase.amount, rule.rateBp, rule.monthlyCap, earnedThisMonth)
        if (amount <= 0L) return null

        return newTransaction(
            id = Ids.new(Ids.TRANSACTION),
            accountId = purchase.accountId,
            categoryId = rule.categoryId,
            amount = amount,
            occurredOn = purchase.occurredOn,
            payee = CASHBACK_PAYEE,
            notes = "",
            source = "cashback",
        )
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

        val amount = roundUpFor(purchase.amount, rule.roundTo)
        if (amount <= 0) return null

        val (transferId, fromId, toId) = ids

        return newTransaction(
            id = fromId,
            accountId = purchase.accountId,
            categoryId = rule.categoryId,
            amount = -amount,
            occurredOn = purchase.occurredOn,
            payee = ROUND_UP_PAYEE,
            notes = "",
            transferId = transferId,
            source = "round_up",
        ) to newTransaction(
            id = toId,
            accountId = destinationId,
            categoryId = rule.categoryId,
            amount = amount,
            occurredOn = purchase.occurredOn,
            payee = ROUND_UP_PAYEE,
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
        val effectiveOccurredOn = if (existing?.source == "subscription" || existing?.source == "interest") occurredOn.take(10) else occurredOn
        val row = newTransaction(
            id = id,
            accountId = accountId,
            categoryId = categoryId,
            amount = amount,
            occurredOn = effectiveOccurredOn,
            payee = payee,
            notes = notes,
            transferId = existing?.transferId,
            feeTransferId = existing?.feeTransferId,
            source = existing?.source ?: "manual",
            createdAt = existing?.createdAt,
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
    }

    suspend fun adjustAccountBalance(accountId: String, balance: Long, occurredOn: String, payee: String, notes: String) {
        val account = accountDao.byId(accountId) ?: throw ApiError(404, "Account not found.")
        val currentBalance = account.startingBalance + dao.byAccountId(accountId).sumOf { it.amount }
        val difference = balance - currentBalance
        if (difference == 0L) throw ApiError(400, "Account is already at that balance.")
        val finalPayee = payee.ifBlank { "Balance adjustment" }

        val row = newTransaction(
            id = Ids.new(Ids.TRANSACTION),
            accountId = accountId,
            categoryId = null,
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

        val derivedName = transferName(accountDao.byId(fromAccountId)?.name, accountDao.byId(toAccountId)?.name)
        val legs = legsFor(transferId, fromId, toId, fromAccountId, toAccountId, categoryId, amount, toAmount, occurredOn, payee, derivedName, notes)
        storeLocal(legs, tagIds)

        val feeRow = fee?.let { storeFee(feeId!!, transferId, fromAccountId, it, occurredOn) }

        firestore.commitAsync { uid, batch ->
            legs.forEach { firestore.putTransaction(batch, uid, it, tagIds) }
            feeRow?.let { firestore.putTransaction(batch, uid, it, emptyList()) }
        }

        // Only remember a transfer's payee when the user actually typed one (never the composed `A → B`).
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

        val derivedName = transferName(accountDao.byId(fromAccountId)?.name, accountDao.byId(toAccountId)?.name)
        val rawLegs = legsFor(transferId, fromId, toId, fromAccountId, toAccountId, categoryId, amount, toAmount, occurredOn, payee, derivedName, notes)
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
                dao.deleteById(existingFee.id)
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
        val priorDerivedName = if (existingFrom != null && existingTo != null) {
            transferName(accountDao.byId(existingFrom.accountId)?.name, accountDao.byId(existingTo.accountId)?.name)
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
    }

    private fun legsFor(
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
        derivedName: String,
        notes: String,
    ): List<TransactionEntity> {
        val name = payee.ifBlank { derivedName }
        return listOf(
            newTransaction(fromId, fromAccountId, categoryId, -amount, occurredOn, name, notes, transferId = transferId),
            newTransaction(toId, toAccountId, categoryId, toAmount, occurredOn, name, notes, transferId = transferId),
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
        val row = newTransaction(
            id = id,
            accountId = fromAccountId,
            categoryId = fee.categoryId,
            amount = -fee.amount,
            occurredOn = occurredOn,
            payee = TRANSFER_FEE_PAYEE,
            notes = "",
            feeTransferId = transferId,
            createdAt = existingCreatedAt,
        )
        dao.upsert(listOf(row), emptyList())
        return row
    }

    suspend fun transfer(transferId: String): List<Transaction> {
        val accountNames = accountDao.all().associate { it.id to it.name }
        val categoryById = categoryDao.all().associateBy { it.id }
        return dao.transferWithTags(transferId).map { item ->
            val cat = item.transaction.categoryId?.let { categoryById[it] }
            item.toDomain(
                accountName = accountNames[item.transaction.accountId],
                categoryName = cat?.name,
                categoryColor = cat?.color,
            )
        }
    }

    /** Direct on-device FX lookup (Frankfurter + open.er-api.com). Online only. */
    suspend fun exchangeRate(from: String, to: String, date: String): ExchangeRate =
        fxClient.exchangeRate(from, to, date) ?: throw ApiError(404, "No exchange rate available.")

    suspend fun deleteTransactionOrTransfer(transaction: Transaction) {
        val transferId = transaction.transferId
        if (transferId != null) {
            val legIds = dao.byTransferId(transferId).map { it.id }
            val feeId = dao.feeOf(transferId)?.id
            dao.deleteByTransferId(transferId)
            firestore.commitAsync { uid, batch ->
                legIds.forEach { firestore.deleteTransaction(batch, uid, it) }
                feeId?.let { firestore.deleteTransaction(batch, uid, it) }
            }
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

        dao.deleteById(transaction.id)
        firestore.commitAsync { uid, batch ->
            firestore.deleteTransaction(batch, uid, transaction.id)
            trade?.let { firestore.deleteTrade(batch, uid, it.id) }
        }
    }
}
