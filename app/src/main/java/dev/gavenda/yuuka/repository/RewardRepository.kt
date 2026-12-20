package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.local.entity.CashbackRuleEntity
import dev.gavenda.yuuka.data.local.entity.InterestRuleEntity
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.CashbackRule
import dev.gavenda.yuuka.data.model.InterestFrequency
import dev.gavenda.yuuka.data.model.InterestRule
import dev.gavenda.yuuka.data.remote.ApiError
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY
import dev.gavenda.yuuka.domain.LedgerEngine
import dev.gavenda.yuuka.domain.firstInterestOccurrenceOnOrAfter
import dev.gavenda.yuuka.domain.utcToday
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.Instant

/**
 * Local-first repository for automatic account interest schedules and expense cashback rules.
 */
class RewardRepository(
    private val firestore: FirestoreStore,
    database: YuukaDatabase,
) {
    private val interestDao = database.interestRuleDao()
    private val cashbackDao = database.cashbackRuleDao()
    private val accountDao = database.accountDao()
    private val categoryDao = database.categoryDao()
    private val transactionDao = database.transactionDao()

    val interestRules: Flow<List<InterestRule>> = combine(
        interestDao.observeAll(),
        accountDao.observeAll(),
        categoryDao.observeAll(),
        transactionDao.observeAll(),
    ) { rules, accounts, categories, transactions ->
        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }
        val balances = LedgerEngine.computeAccountBalances(accounts, transactions)
        rules.map { rule ->
            val acc = accountsById[rule.accountId]
            val cat = rule.categoryId?.let { categoriesById[it] }
            rule.toDomain(
                accountName = acc?.name,
                accountCurrency = acc?.currency ?: DEFAULT_CURRENCY,
                accountBalance = balances[rule.accountId] ?: acc?.startingBalance ?: 0L,
                categoryName = cat?.name,
                categoryColor = cat?.color,
            )
        }
    }.flowOn(Dispatchers.Default)

    val cashbackRules: Flow<List<CashbackRule>> = combine(
        cashbackDao.observeAll(),
        accountDao.observeAll(),
        categoryDao.observeAll(),
        transactionDao.observeAll(),
    ) { rules, accounts, categories, transactions ->
        val accountsById = accounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }
        val currentMonth = utcToday().toString().take(7)
        val earnedByAccount = transactions
            .filter { it.source == "cashback" && it.amount > 0L && it.occurredOn.startsWith(currentMonth) }
            .groupBy { it.accountId }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
        rules.map { rule ->
            val acc = accountsById[rule.accountId]
            val cat = rule.categoryId?.let { categoriesById[it] }
            rule.toDomain(
                accountName = acc?.name,
                accountCurrency = acc?.currency ?: DEFAULT_CURRENCY,
                categoryName = cat?.name,
                categoryColor = cat?.color,
                earnedThisMonth = earnedByAccount[rule.accountId] ?: 0L,
            )
        }
    }.flowOn(Dispatchers.Default)

    suspend fun createInterestRule(
        accountId: String,
        categoryId: String?,
        annualRateBp: Int,
        frequency: InterestFrequency,
        withholdingTaxBp: Int,
        balanceCap: Long?,
        startOn: String,
    ) {
        if (interestDao.byAccountId(accountId) != null) {
            throw ApiError(409, "This account already has an interest rule.")
        }
        val now = Instant.now().toString()
        val entity = InterestRuleEntity(
            id = Ids.new(Ids.INTEREST_RULE),
            accountId = accountId,
            categoryId = categoryId,
            annualRateBp = annualRateBp,
            frequency = frequency.name,
            withholdingTaxBp = withholdingTaxBp,
            balanceCap = balanceCap,
            startOn = startOn,
            dayOfMonth = startOn.substring(8, 10).toInt(),
            nextRunOn = startOn,
            lastRunOn = null,
            enabled = true,
            createdAt = now,
            updatedAt = now,
        )
        interestDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putInterestRule(batch, uid, entity) }
    }

    suspend fun updateInterestRule(
        id: String,
        accountId: String,
        categoryId: String?,
        annualRateBp: Int,
        frequency: InterestFrequency,
        withholdingTaxBp: Int,
        balanceCap: Long?,
        startOn: String?,
    ) {
        val current = interestDao.byId(id) ?: return
        val existingOnAccount = interestDao.byAccountId(accountId)
        if (existingOnAccount != null && existingOnAccount.id != id) {
            throw ApiError(409, "This account already has an interest rule.")
        }
        val updated = current.copy(
            accountId = accountId,
            categoryId = categoryId,
            annualRateBp = annualRateBp,
            frequency = frequency.name,
            withholdingTaxBp = withholdingTaxBp,
            balanceCap = balanceCap,
            startOn = startOn ?: current.startOn,
            dayOfMonth = startOn?.substring(8, 10)?.toInt() ?: current.dayOfMonth,
            nextRunOn = startOn ?: current.nextRunOn,
            updatedAt = Instant.now().toString(),
        )
        interestDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putInterestRule(batch, uid, updated) }
    }

    /** Resuming a paused interest rule skips any dates missed while paused rather than posting a backlog. */
    suspend fun setInterestEnabled(id: String, enabled: Boolean) {
        val current = interestDao.byId(id) ?: return
        val freq = runCatching { enumValueOf<InterestFrequency>(current.frequency) }.getOrDefault(InterestFrequency.monthly)
        val nextRunOn = if (enabled && !current.enabled) {
            val todayStr = utcToday().toString()
            if (current.nextRunOn < todayStr) {
                firstInterestOccurrenceOnOrAfter(freq, current.dayOfMonth, todayStr)
            } else {
                current.nextRunOn
            }
        } else {
            current.nextRunOn
        }
        val updated = current.copy(enabled = enabled, nextRunOn = nextRunOn, updatedAt = Instant.now().toString())
        interestDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putInterestRule(batch, uid, updated) }
    }

    /** Already-posted interest transactions stay in the ledger; only the rule is removed. */
    suspend fun deleteInterestRule(id: String) {
        interestDao.deleteById(id)
        firestore.commitAsync { uid, batch -> firestore.deleteInterestRule(batch, uid, id) }
    }

    suspend fun createCashbackRule(
        accountId: String,
        categoryId: String?,
        rateBp: Int,
        monthlyCap: Long?,
    ) {
        if (cashbackDao.byAccountId(accountId) != null) {
            throw ApiError(409, "This account already has a cashback rule.")
        }
        val now = Instant.now().toString()
        val entity = CashbackRuleEntity(
            id = Ids.new(Ids.CASHBACK_RULE),
            accountId = accountId,
            categoryId = categoryId,
            rateBp = rateBp,
            monthlyCap = monthlyCap,
            enabled = true,
            createdAt = now,
            updatedAt = now,
        )
        cashbackDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putCashbackRule(batch, uid, entity) }
    }

    suspend fun updateCashbackRule(
        id: String,
        accountId: String,
        categoryId: String?,
        rateBp: Int,
        monthlyCap: Long?,
    ) {
        val current = cashbackDao.byId(id) ?: return
        val existingOnAccount = cashbackDao.byAccountId(accountId)
        if (existingOnAccount != null && existingOnAccount.id != id) {
            throw ApiError(409, "This account already has a cashback rule.")
        }
        val updated = current.copy(
            accountId = accountId,
            categoryId = categoryId,
            rateBp = rateBp,
            monthlyCap = monthlyCap,
            updatedAt = Instant.now().toString(),
        )
        cashbackDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putCashbackRule(batch, uid, updated) }
    }

    suspend fun setCashbackEnabled(id: String, enabled: Boolean) {
        val current = cashbackDao.byId(id) ?: return
        val updated = current.copy(enabled = enabled, updatedAt = Instant.now().toString())
        cashbackDao.upsert(updated)
        firestore.commitAsync { uid, batch -> firestore.putCashbackRule(batch, uid, updated) }
    }

    /** Already-posted cashback transactions stay in the ledger; only the rule is removed. */
    suspend fun deleteCashbackRule(id: String) {
        cashbackDao.deleteById(id)
        firestore.commitAsync { uid, batch -> firestore.deleteCashbackRule(batch, uid, id) }
    }
}
