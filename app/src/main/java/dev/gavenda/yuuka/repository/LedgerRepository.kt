package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.*
import dev.gavenda.yuuka.data.remote.ApiError
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.LedgerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant

/**
 * Accounts, account types, categories, tags, settings, and the Save the Change rule.
 * Writes normalized rows to Room immediately and commits to Cloud Firestore asynchronously;
 * derived counts, balances, and totals are projected reactively from Room Flows.
 */
class LedgerRepository(
    private val firestore: FirestoreStore,
    private val syncRepository: SyncRepository,
    database: YuukaDatabase,
) {
    private val accountDao = database.accountDao()
    private val accountTypeDao = database.accountTypeDao()
    private val categoryDao = database.categoryDao()
    private val settingsDao = database.settingsDao()
    private val roundUpRuleDao = database.roundUpRuleDao()
    private val tagDao = database.tagDao()
    private val transactionDao = database.transactionDao()
    private val budgetDao = database.budgetDao()
    private val payeeDao = database.payeeDao()
    private val subscriptionDao = database.subscriptionDao()
    private val interestRuleDao = database.interestRuleDao()
    private val cashbackRuleDao = database.cashbackRuleDao()
    private val investmentDao = database.investmentDao()

    val accounts: Flow<List<Account>> = combine(
        accountDao.observeAll(),
        accountTypeDao.observeAll(),
        transactionDao.observeAll(),
    ) { accounts, types, transactions ->
        val typeNameById = types.associate { it.id to it.name }
        val balances = LedgerEngine.computeAccountBalances(accounts, transactions)
        accounts.map { a ->
            a.toDomain(typeName = typeNameById[a.typeId], balance = balances[a.id] ?: a.startingBalance)
        }
    }.flowOn(Dispatchers.Default)

    val accountTypes: Flow<List<AccountType>> = combine(
        accountTypeDao.observeAll(),
        accountDao.observeAll(),
    ) { types, accounts ->
        val counts = accounts.groupingBy { it.typeId }.eachCount()
        types.map { it.toDomain(accountCount = counts[it.id] ?: 0) }
    }.flowOn(Dispatchers.Default)

    val categories: Flow<List<Category>> = categoryDao.observeAll().map { list -> list.map { it.toDomain() } }

    val tags: Flow<List<Tag>> = combine(
        tagDao.observeAll(),
        transactionDao.observeAll(),
        transactionDao.observeAllTagLinks(),
    ) { tags, transactions, links ->
        val stats = LedgerEngine.computeTagStats(tags, transactions, links)
        tags.map { tag ->
            val (count, total) = stats[tag.id] ?: (0 to 0L)
            tag.toDomain(transactionCount = count, total = total)
        }
    }.flowOn(Dispatchers.Default)

    val settings: Flow<Settings?> = settingsDao.observe().map { it?.toDomain() }
    val roundUpRule: Flow<RoundUpRule?> = roundUpRuleDao.observe().map { it?.toDomain() }

    suspend fun refreshAll() {
        if (settingsDao.current() == null) {
            syncRepository.fullSync()
        }
    }

    suspend fun updateSettings(
        displayCurrency: String? = null,
        defaultAccountId: String? = null,
        clearDefaultAccount: Boolean = false,
    ) {
        val now = Instant.now().toString()
        val current = settingsDao.current()
        val updated = (current ?: SettingsEntity(
            id = 0,
            displayCurrency = "PHP",
            defaultAccountId = null,
            createdAt = now,
            updatedAt = now,
        )).copy(
            displayCurrency = displayCurrency ?: current?.displayCurrency ?: "PHP",
            defaultAccountId = if (clearDefaultAccount) null else defaultAccountId ?: current?.defaultAccountId,
            updatedAt = now,
        )
        settingsDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putSettings(batch, uid, updated) }
    }

    suspend fun updateRoundUpRule(
        enabled: Boolean? = null,
        roundTo: Long? = null,
        destinationAccountId: String? = null,
        clearDestination: Boolean = false,
        categoryId: String? = null,
        clearCategory: Boolean = false,
    ) {
        val now = Instant.now().toString()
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
        val now = Instant.now().toString()
        val entity = AccountTypeEntity(Ids.new(Ids.ACCOUNT_TYPE), name, sortOrder, archived = false, createdAt = now, updatedAt = now)
        accountTypeDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putAccountType(batch, uid, entity) }
    }

    suspend fun renameAccountType(id: String, name: String) {
        val current = accountTypeDao.byId(id) ?: return
        val updated = current.copy(name = name, updatedAt = Instant.now().toString())
        accountTypeDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccountType(batch, uid, updated) }
    }

    suspend fun reorderAccountTypes(ids: List<String>) {
        val now = Instant.now().toString()
        accountTypeDao.reorder(ids, now)
        val updated = ids.mapNotNull { accountTypeDao.byId(it) }
        firestore.commitAsync { uid, batch ->
            updated.forEach { firestore.putAccountType(batch, uid, it) }
        }
    }

    suspend fun setAccountTypeArchived(id: String, archived: Boolean) {
        val current = accountTypeDao.byId(id) ?: return
        val updated = current.copy(archived = archived, updatedAt = Instant.now().toString())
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
        val now = Instant.now().toString()
        val entity = AccountEntity(
            id = Ids.new(Ids.ACCOUNT),
            name = name,
            typeId = typeId,
            currency = currency,
            logoUrl = logoUrl.takeIf { it.isNotBlank() },
            logoInvertDark = logoInvertDark,
            bank = bank,
            roundUpSource = roundUpSource,
            startingBalance = startingBalance,
            archived = false,
            createdAt = now,
            updatedAt = now,
        )
        accountDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putAccount(batch, uid, entity) }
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
            currency = currency,
            startingBalance = startingBalance,
            logoUrl = logoUrl.takeIf { it.isNotBlank() },
            logoInvertDark = logoInvertDark,
            bank = bank,
            roundUpSource = roundUpSource ?: current.roundUpSource,
            updatedAt = Instant.now().toString(),
        )
        accountDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccount(batch, uid, updated) }
    }

    suspend fun setAccountRoundUpSource(id: String, roundUpSource: Boolean) {
        val current = accountDao.byId(id) ?: return
        val updated = current.copy(roundUpSource = roundUpSource, updatedAt = Instant.now().toString())
        accountDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccount(batch, uid, updated) }
    }

    suspend fun setAccountArchived(id: String, archived: Boolean) {
        val current = accountDao.byId(id) ?: return
        val updated = current.copy(archived = archived, updatedAt = Instant.now().toString())
        accountDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putAccount(batch, uid, updated) }
    }

    /** Throws [ApiError] 409 when the account still has transactions and [includeTransactions] is false. */
    suspend fun deleteAccount(id: String, includeTransactions: Boolean = false) {
        val existingTxns = transactionDao.byAccountId(id)
        if (!includeTransactions && existingTxns.isNotEmpty()) {
            throw ApiError(409, "Account still has ${existingTxns.size} transaction(s). Archive it instead, or delete them too.")
        }

        val transferIds = existingTxns.mapNotNull { it.transferId }.distinct()
        val deletedTxnIds = existingTxns.mapTo(hashSetOf()) { it.id }
        for (tid in transferIds) {
            transactionDao.byTransferId(tid).forEach { deletedTxnIds += it.id }
            transactionDao.feeOf(tid)?.let { deletedTxnIds += it.id }
            transactionDao.deleteByTransferId(tid)
        }
        val deletedSubs = subscriptionDao.all().filter { it.accountId == id }
        val deletedInterestRules = interestRuleDao.all().filter { it.accountId == id }
        val deletedCashbackRules = cashbackRuleDao.all().filter { it.accountId == id }
        val deletedTrades = investmentDao.trades().filter { it.accountId == id }

        accountDao.deleteById(id)
        transactionDao.deleteByAccountId(id)
        subscriptionDao.deleteByAccountId(id)
        interestRuleDao.deleteByAccountId(id)
        cashbackRuleDao.deleteByAccountId(id)
        investmentDao.deleteTradesByAccountId(id)

        val now = Instant.now().toString()
        val updatedSettings = settingsDao.current()?.takeIf { it.defaultAccountId == id }?.copy(defaultAccountId = null, updatedAt = now)
        updatedSettings?.let { settingsDao.upsert(it) }
        val updatedRoundUp = roundUpRuleDao.current()?.takeIf { it.destinationAccountId == id }?.copy(destinationAccountId = null, updatedAt = now)
        updatedRoundUp?.let { roundUpRuleDao.upsert(it) }
        val updatedPayees = payeeDao.all()
            .filter { it.accountId == id || it.toAccountId == id }
            .map { payee ->
                payee.copy(
                    accountId = if (payee.accountId == id) null else payee.accountId,
                    toAccountId = if (payee.toAccountId == id) null else payee.toAccountId,
                    updatedAt = now,
                )
            }
        if (updatedPayees.isNotEmpty()) payeeDao.insertAll(updatedPayees)

        firestore.commitAsync { uid, batch ->
            firestore.deleteAccount(batch, uid, id)
            deletedTxnIds.forEach { firestore.deleteTransaction(batch, uid, it) }
            deletedSubs.forEach { firestore.deleteSubscription(batch, uid, it.id) }
            deletedInterestRules.forEach { firestore.deleteInterestRule(batch, uid, it.id) }
            deletedCashbackRules.forEach { firestore.deleteCashbackRule(batch, uid, it.id) }
            deletedTrades.forEach { firestore.deleteTrade(batch, uid, it.id) }
            updatedSettings?.let { firestore.putSettings(batch, uid, it) }
            updatedRoundUp?.let { firestore.putRoundUpRule(batch, uid, it) }
            updatedPayees.forEach { firestore.putPayee(batch, uid, it) }
        }
    }

    suspend fun createCategory(name: String, kind: CategoryKind, color: String, parentId: String?) {
        val parent = parentId?.let { categoryDao.byId(it) }
        if (parent?.system != null) throw ApiError(409, "System categories cannot have subcategories.")
        val now = Instant.now().toString()
        val entity = CategoryEntity(
            id = Ids.new(Ids.CATEGORY),
            name = name,
            kind = parent?.kind ?: kind.name,
            color = color,
            sortOrder = 0,
            archived = false,
            parentId = parent?.id,
            createdAt = now,
            updatedAt = now,
        )
        categoryDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putCategory(batch, uid, entity) }
    }

    suspend fun updateCategory(id: String, name: String, kind: CategoryKind, color: String, parentId: String? = null, updateParent: Boolean = false) {
        val current = categoryDao.byId(id) ?: return
        if (current.system != null) throw ApiError(409, "System categories cannot be edited.")
        val existingChildren = categoryDao.childrenOf(id)
        val effectiveParentId = if (updateParent && existingChildren.isEmpty() && parentId != id) {
            val newParent = parentId?.let { categoryDao.byId(it) }
            if (newParent?.system != null) throw ApiError(409, "System categories cannot have subcategories.")
            if (newParent?.parentId != null) throw ApiError(409, "Subcategories cannot be nested deeper than one level.")
            newParent?.id
        } else {
            current.parentId
        }
        val effectiveKind = effectiveParentId?.let { categoryDao.byId(it)?.kind } ?: kind.name
        val now = Instant.now().toString()
        val updated = current.copy(name = name, kind = effectiveKind, color = color, parentId = effectiveParentId, updatedAt = now)
        categoryDao.upsert(updated)
        val children = if (effectiveParentId == null && current.kind != effectiveKind) {
            existingChildren.map { it.copy(kind = effectiveKind, updatedAt = now) }
        } else {
            emptyList()
        }
        if (children.isNotEmpty()) categoryDao.insertAll(children)

        firestore.commitAsync { uid, batch ->
            firestore.putCategory(batch, uid, updated)
            children.forEach { firestore.putCategory(batch, uid, it) }
        }
    }

    suspend fun setCategoryArchived(id: String, archived: Boolean) {
        val current = categoryDao.byId(id) ?: return
        if (current.system != null) throw ApiError(409, "System categories cannot be archived.")
        val updated = current.copy(archived = archived, updatedAt = Instant.now().toString())
        categoryDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putCategory(batch, uid, updated) }
    }

    /** Deleting a category never destroys history — transactions & subscriptions fall back to uncategorised; budgets cascade. */
    suspend fun deleteCategory(id: String) {
        val current = categoryDao.byId(id) ?: return
        if (current.system != null) throw ApiError(409, "System categories cannot be deleted.")

        val children = categoryDao.childrenOf(id)
        val removedIds = (listOf(id) + children.map { it.id }).toSet()
        val now = Instant.now().toString()

        val affectedTxns = transactionDao.all().filter { it.categoryId in removedIds }
        val affectedTxnTags = affectedTxns.associate { it.id to transactionDao.tagIdsOf(it.id) }
        val affectedSubs = subscriptionDao.all().filter { it.categoryId in removedIds }
        val affectedInterestRules = interestRuleDao.all().filter { it.categoryId in removedIds }
        val affectedCashbackRules = cashbackRuleDao.all().filter { it.categoryId in removedIds }
        val deletedBudgets = budgetDao.all().filter { it.categoryId in removedIds }
        val updatedRoundUp = roundUpRuleDao.current()?.takeIf { it.categoryId in removedIds }?.copy(categoryId = null, updatedAt = now)
        val updatedPayees = payeeDao.all()
            .filter { it.categoryId in removedIds }
            .map { it.copy(categoryId = null, updatedAt = now) }

        removedIds.forEach { cid ->
            categoryDao.deleteAndUncategorise(cid)
            subscriptionDao.uncategorise(cid)
            interestRuleDao.uncategorise(cid)
            cashbackRuleDao.uncategorise(cid)
            budgetDao.deleteByCategoryId(cid)
        }
        updatedRoundUp?.let { roundUpRuleDao.upsert(it) }
        if (updatedPayees.isNotEmpty()) payeeDao.insertAll(updatedPayees)

        firestore.commitAsync { uid, batch ->
            removedIds.forEach { firestore.deleteCategory(batch, uid, it) }
            deletedBudgets.forEach { firestore.deleteBudget(batch, uid, it.id) }
            affectedTxns.forEach { txn ->
                val cleared = txn.copy(categoryId = null, updatedAt = now)
                firestore.putTransaction(batch, uid, cleared, affectedTxnTags[txn.id].orEmpty())
            }
            affectedSubs.forEach { sub ->
                val cleared = sub.copy(categoryId = null, updatedAt = now)
                firestore.putSubscription(batch, uid, cleared)
            }
            affectedInterestRules.forEach { rule ->
                val cleared = rule.copy(categoryId = null, updatedAt = now)
                firestore.putInterestRule(batch, uid, cleared)
            }
            affectedCashbackRules.forEach { rule ->
                val cleared = rule.copy(categoryId = null, updatedAt = now)
                firestore.putCashbackRule(batch, uid, cleared)
            }
            updatedRoundUp?.let { firestore.putRoundUpRule(batch, uid, it) }
            updatedPayees.forEach { firestore.putPayee(batch, uid, it) }
        }
    }

    suspend fun createTag(name: String, color: String) {
        val now = Instant.now().toString()
        val entity = TagEntity(Ids.new(Ids.TAG), name, color, createdAt = now, updatedAt = now)
        tagDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putTag(batch, uid, entity) }
    }

    suspend fun updateTag(id: String, name: String, color: String) {
        val current = tagDao.byId(id) ?: return
        val updated = current.copy(name = name, color = color, updatedAt = Instant.now().toString())
        tagDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putTag(batch, uid, updated) }
    }

    /** Only the label comes off — transactions stay, with this tag removed from their `tagIds`. */
    suspend fun deleteTag(id: String) {
        val now = Instant.now().toString()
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
