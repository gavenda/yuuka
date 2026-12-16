package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.Provisional
import dev.gavenda.yuuka.data.local.dao.*
import dev.gavenda.yuuka.data.local.entity.RoundUpRuleEntity
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.*
import dev.gavenda.yuuka.data.remote.ApiError
import dev.gavenda.yuuka.data.remote.FirestoreStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Accounts, account types, categories, tags, settings, and the Save the Change rule.
 * Every write updates Room immediately (with cascades + local aggregate recomputation)
 * and persists to Cloud Firestore via [FirestoreStore].
 */
class LedgerRepository(
    private val firestore: FirestoreStore,
    private val syncRepository: SyncRepository,
    private val accountDao: AccountDao,
    private val accountTypeDao: AccountTypeDao,
    private val categoryDao: CategoryDao,
    private val settingsDao: SettingsDao,
    private val roundUpRuleDao: RoundUpRuleDao,
    private val tagDao: TagDao,
    private val transactionDao: TransactionDao,
    private val transferDao: TransferDao,
    private val budgetDao: BudgetDao,
    private val payeeDao: PayeeDao,
    private val subscriptionDao: SubscriptionDao,
    private val investmentDao: InvestmentDao,
) {
    val accounts: Flow<List<Account>> = accountDao.observeAll().map { list -> list.map { it.toDomain() } }
    val accountTypes: Flow<List<AccountType>> = accountTypeDao.observeAll().map { list -> list.map { it.toDomain() } }
    val categories: Flow<List<Category>> = categoryDao.observeAll().map { list -> list.map { it.toDomain() } }
    val tags: Flow<List<Tag>> = tagDao.observeAll().map { list -> list.map { it.toDomain() } }
    val settings: Flow<Settings?> = settingsDao.observe().map { it?.toDomain() }
    val roundUpRule: Flow<RoundUpRule?> = roundUpRuleDao.observe().map { it?.toDomain() }

    suspend fun refreshAll() {
        if (settingsDao.current() == null) {
            syncRepository.fullSync()
        }
    }

    suspend fun refreshAccounts() = refreshAll()
    suspend fun refreshCategories() = refreshAll()
    suspend fun refreshTags() = refreshAll()
    suspend fun refreshSettings() = refreshAll()
    suspend fun refreshRoundUpRule() = refreshAll()

    suspend fun updateSettings(
        displayCurrency: String? = null,
        budgetMode: String? = null,
        defaultAccountId: String? = null,
        clearDefaultAccount: Boolean = false,
    ) {
        val now = Provisional.touchedAt()
        val current = settingsDao.current()
        val updated = (current ?: dev.gavenda.yuuka.data.local.entity.SettingsEntity(
            id = 0,
            displayCurrency = "PHP",
            budgetMode = BudgetMode.fixed.name,
            defaultAccountId = null,
            createdAt = now,
            updatedAt = now,
        )).copy(
            displayCurrency = displayCurrency ?: current?.displayCurrency ?: "PHP",
            budgetMode = budgetMode ?: current?.budgetMode ?: BudgetMode.fixed.name,
            defaultAccountId = if (clearDefaultAccount) null else defaultAccountId ?: current?.defaultAccountId,
            updatedAt = now,
        )
        settingsDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putSettings(batch, uid, updated) }
        syncRepository.invalidateSummariesOnly()
    }

    suspend fun updateRoundUpRule(
        enabled: Boolean? = null,
        roundTo: Long? = null,
        destinationAccountId: String? = null,
        clearDestination: Boolean = false,
        categoryId: String? = null,
        clearCategory: Boolean = false,
    ) {
        val now = Provisional.touchedAt()
        val current = roundUpRuleDao.current()
        val updated = RoundUpRuleEntity(
            id = 0,
            enabled = enabled ?: current?.enabled ?: false,
            roundTo = roundTo ?: current?.roundTo ?: 1000L,
            destinationAccountId = if (clearDestination) null else destinationAccountId ?: current?.destinationAccountId,
            categoryId = if (clearCategory) null else categoryId ?: current?.categoryId,
            createdAt = current?.createdAt ?: now,
            updatedAt = now,
        )
        roundUpRuleDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putRoundUpRule(batch, uid, updated) }
    }

    suspend fun createAccountType(name: String, sortOrder: Int) {
        val id = Ids.new(Ids.ACCOUNT_TYPE)
        val entity = Provisional.accountType(id, name, sortOrder)
        accountTypeDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putAccountType(batch, uid, entity) }
    }

    suspend fun renameAccountType(id: String, name: String) {
        val current = accountTypeDao.byId(id) ?: return
        val updated = current.copy(name = name, updatedAt = Provisional.touchedAt())
        accountTypeDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccountType(batch, uid, updated) }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun reorderAccountTypes(ids: List<String>) {
        val now = Provisional.touchedAt()
        accountTypeDao.reorder(ids, now)
        val updated = ids.mapNotNull { accountTypeDao.byId(it) }
        firestore.commitAsync { uid, batch ->
            updated.forEach { firestore.putAccountType(batch, uid, it) }
        }
    }

    suspend fun setAccountTypeArchived(id: String, archived: Boolean) {
        val current = accountTypeDao.byId(id) ?: return
        val updated = current.copy(archived = archived, updatedAt = Provisional.touchedAt())
        accountTypeDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccountType(batch, uid, updated) }
    }

    suspend fun deleteAccountType(id: String) {
        val inUse = accountDao.countByType(id)
        if (inUse > 0) {
            throw ApiError(409, "$inUse account(s) still use this type. Move them to another type first, or archive this one to hide it.")
        }
        accountTypeDao.deleteById(id)
        firestore.commitAsync { uid, batch -> firestore.deleteAccountType(batch, uid, id) }
    }

    suspend fun createAccount(
        name: String,
        typeId: String,
        currency: String,
        startingBalance: Long,
        logoUrl: String,
        logoInvertDark: Boolean,
        bank: String?,
        roundUpSource: Boolean = false,
    ) {
        val id = Ids.new(Ids.ACCOUNT)
        val entity = Provisional.account(
            id = id,
            name = name,
            typeId = typeId,
            type = accountTypeDao.byId(typeId),
            currency = currency,
            startingBalance = startingBalance,
            logoUrl = logoUrl.takeIf { it.isNotBlank() },
            logoInvertDark = logoInvertDark,
            bank = bank,
            roundUpSource = roundUpSource,
        )
        accountDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putAccount(batch, uid, entity) }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun updateAccount(
        id: String,
        name: String,
        typeId: String,
        currency: String,
        startingBalance: Long,
        logoUrl: String,
        logoInvertDark: Boolean,
        bank: String?,
        roundUpSource: Boolean? = null,
    ) {
        val current = accountDao.byId(id) ?: return
        val updated = current.copy(
            name = name,
            typeId = typeId,
            typeName = accountTypeDao.byId(typeId)?.name,
            currency = currency,
            balance = current.balance - current.startingBalance + startingBalance,
            startingBalance = startingBalance,
            logoUrl = logoUrl.takeIf { it.isNotBlank() },
            logoInvertDark = logoInvertDark,
            bank = bank,
            roundUpSource = roundUpSource ?: current.roundUpSource,
            updatedAt = Provisional.touchedAt(),
        )
        accountDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccount(batch, uid, updated) }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun setAccountRoundUpSource(id: String, roundUpSource: Boolean) {
        val current = accountDao.byId(id) ?: return
        val updated = current.copy(roundUpSource = roundUpSource, updatedAt = Provisional.touchedAt())
        accountDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccount(batch, uid, updated) }
    }

    suspend fun setAccountArchived(id: String, archived: Boolean) {
        val current = accountDao.byId(id) ?: return
        val updated = current.copy(archived = archived, updatedAt = Provisional.touchedAt())
        accountDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccount(batch, uid, updated) }
    }

    /** Throws [ApiError] 409 when the account still has transactions and [includeTransactions] is false. */
    suspend fun deleteAccount(id: String, includeTransactions: Boolean = false) {
        val existingTxns = transactionDao.byAccountId(id)
        if (!includeTransactions && existingTxns.isNotEmpty()) {
            throw ApiError(409, "Account still has ${existingTxns.size} transaction(s). Archive it instead, or delete them too.")
        }

        // Collect all cascaded deletions: transfer parents, opposite legs + fees, trades, subscriptions.
        val transferIds = existingTxns.mapNotNull { it.transferId }.distinct()
        val deletedTxnIds = existingTxns.mapTo(hashSetOf()) { it.id }
        for (tid in transferIds) {
            transactionDao.byTransferId(tid).forEach { deletedTxnIds += it.id }
            transactionDao.feeOf(tid)?.let { deletedTxnIds += it.id }
            transactionDao.deleteByTransferId(tid)
            transferDao.deleteById(tid)
        }
        val deletedSubs = subscriptionDao.all().filter { it.accountId == id }
        val deletedTrades = investmentDao.trades().filter { it.accountId == id }

        accountDao.deleteById(id)
        transactionDao.deleteByAccountId(id)
        subscriptionDao.deleteByAccountId(id)
        investmentDao.deleteTradesByAccountId(id)

        val now = Provisional.touchedAt()
        val updatedSettings = settingsDao.current()?.takeIf { it.defaultAccountId == id }?.copy(defaultAccountId = null, updatedAt = now)
        updatedSettings?.let { settingsDao.upsert(it) }
        val updatedRoundUp = roundUpRuleDao.current()?.takeIf { it.destinationAccountId == id }?.copy(destinationAccountId = null, updatedAt = now)
        updatedRoundUp?.let { roundUpRuleDao.upsert(it) }
        val updatedPayees = payeeDao.all()
            .filter { it.accountId == id || it.toAccountId == id }
            .map { payee ->
                payee.copy(
                    accountId = if (payee.accountId == id) null else payee.accountId,
                    accountName = if (payee.accountId == id) null else payee.accountName,
                    toAccountId = if (payee.toAccountId == id) null else payee.toAccountId,
                    toAccountName = if (payee.toAccountId == id) null else payee.toAccountName,
                    updatedAt = now,
                )
            }
        if (updatedPayees.isNotEmpty()) payeeDao.insertAll(updatedPayees)

        firestore.commitAsync { uid, batch ->
            firestore.deleteAccount(batch, uid, id)
            deletedTxnIds.forEach { firestore.deleteTransaction(batch, uid, it) }
            transferIds.forEach { firestore.deleteTransfer(batch, uid, it) }
            deletedSubs.forEach { firestore.deleteSubscription(batch, uid, it.id) }
            deletedTrades.forEach { firestore.deleteTrade(batch, uid, it.id) }
            updatedSettings?.let { firestore.putSettings(batch, uid, it) }
            updatedRoundUp?.let { firestore.putRoundUpRule(batch, uid, it) }
            updatedPayees.forEach { firestore.putPayee(batch, uid, it) }
        }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun createCategory(name: String, kind: CategoryKind, color: String, parentId: String?) {
        val id = Ids.new(Ids.CATEGORY)
        val parent = parentId?.let { categoryDao.byId(it) }
        if (parent?.system != null) throw ApiError(409, "System categories cannot have subcategories.")
        val entity = Provisional.category(id, name, kind.name, color, parent)
        categoryDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putCategory(batch, uid, entity) }
        syncRepository.invalidateSummariesOnly()
    }

    suspend fun updateCategory(id: String, name: String, kind: CategoryKind, color: String) {
        val current = categoryDao.byId(id) ?: return
        if (current.system != null) throw ApiError(409, "System categories cannot be edited.")
        val effectiveKind = current.parentId?.let { categoryDao.byId(it)?.kind } ?: kind.name
        val now = Provisional.touchedAt()
        val updated = current.copy(name = name, kind = effectiveKind, color = color, updatedAt = now)
        categoryDao.upsert(updated)
        // Children inherit parent's kind if it changed.
        val children = if (current.parentId == null && current.kind != effectiveKind) {
            categoryDao.childrenOf(id).map { it.copy(kind = effectiveKind, updatedAt = now) }
        } else {
            emptyList()
        }
        if (children.isNotEmpty()) categoryDao.insertAll(children)

        firestore.commitAsync { uid, batch ->
            firestore.putCategory(batch, uid, updated)
            children.forEach { firestore.putCategory(batch, uid, it) }
        }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun setCategoryArchived(id: String, archived: Boolean) {
        val current = categoryDao.byId(id) ?: return
        if (current.system != null) throw ApiError(409, "System categories cannot be archived.")
        val updated = current.copy(archived = archived, updatedAt = Provisional.touchedAt())
        categoryDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putCategory(batch, uid, updated) }
        syncRepository.invalidateSummariesOnly()
    }

    /** Deleting a category never destroys history — transactions & subscriptions fall back to uncategorised; budgets cascade. */
    suspend fun deleteCategory(id: String) {
        val current = categoryDao.byId(id) ?: return
        if (current.system != null) throw ApiError(409, "System categories cannot be deleted.")

        val children = categoryDao.childrenOf(id)
        val removedIds = (listOf(id) + children.map { it.id }).toSet()
        val now = Provisional.touchedAt()

        val affectedTxns = transactionDao.all().filter { it.categoryId in removedIds }
        val affectedTxnTags = affectedTxns.associate { it.id to transactionDao.tagIdsOf(it.id) }
        val affectedSubs = subscriptionDao.all().filter { it.categoryId in removedIds }
        val deletedBudgets = budgetDao.all().filter { it.categoryId in removedIds }
        val updatedRoundUp = roundUpRuleDao.current()?.takeIf { it.categoryId in removedIds }?.copy(categoryId = null, updatedAt = now)
        val updatedPayees = payeeDao.all()
            .filter { it.categoryId in removedIds }
            .map { it.copy(categoryId = null, categoryName = null, categoryColor = null, updatedAt = now) }

        removedIds.forEach { cid ->
            categoryDao.deleteAndUncategorise(cid)
            subscriptionDao.uncategorise(cid)
            budgetDao.deleteByCategoryId(cid)
        }
        updatedRoundUp?.let { roundUpRuleDao.upsert(it) }
        if (updatedPayees.isNotEmpty()) payeeDao.insertAll(updatedPayees)

        firestore.commitAsync { uid, batch ->
            removedIds.forEach { firestore.deleteCategory(batch, uid, it) }
            deletedBudgets.forEach { firestore.deleteBudget(batch, uid, it.id) }
            affectedTxns.forEach { txn ->
                val cleared = txn.copy(categoryId = null, categoryName = null, categoryColor = null, updatedAt = now)
                firestore.putTransaction(batch, uid, cleared, affectedTxnTags[txn.id].orEmpty())
            }
            affectedSubs.forEach { sub ->
                val cleared = sub.copy(categoryId = null, categoryName = null, categoryColor = null, updatedAt = now)
                firestore.putSubscription(batch, uid, cleared)
            }
            updatedRoundUp?.let { firestore.putRoundUpRule(batch, uid, it) }
            updatedPayees.forEach { firestore.putPayee(batch, uid, it) }
        }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun createTag(name: String, color: String) {
        val id = Ids.new(Ids.TAG)
        val entity = Provisional.tag(id, name, color)
        tagDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putTag(batch, uid, entity) }
    }

    suspend fun updateTag(id: String, name: String, color: String) {
        val current = tagDao.byId(id) ?: return
        val updated = current.copy(name = name, color = color, updatedAt = Provisional.touchedAt())
        tagDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putTag(batch, uid, updated) }
    }

    /** Only the label comes off — transactions stay, with this tag removed from their `tagIds`. */
    suspend fun deleteTag(id: String) {
        val now = Provisional.touchedAt()
        val affectedTxnIds = transactionDao.allTagLinks().filter { it.tagId == id }.map { it.transactionId }.distinct()
        val affectedTxns = affectedTxnIds.mapNotNull { tid ->
            transactionDao.byId(tid)?.let { txn ->
                val remainingTags = transactionDao.tagIdsOf(tid).filter { it != id }
                txn.copy(updatedAt = now) to remainingTags
            }
        }

        tagDao.deleteAndUnlink(id)
        firestore.commitAsync { uid, batch ->
            firestore.deleteTag(batch, uid, id)
            affectedTxns.forEach { (txn, tags) -> firestore.putTransaction(batch, uid, txn, tags) }
        }
    }
}
