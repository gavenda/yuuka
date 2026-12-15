package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.Provisional
import dev.gavenda.yuuka.data.local.dao.*
import dev.gavenda.yuuka.data.local.entity.BudgetEntity
import dev.gavenda.yuuka.data.local.entity.IncomePlanEntity
import dev.gavenda.yuuka.data.local.entity.SummaryEntity
import dev.gavenda.yuuka.data.model.BudgetMode
import dev.gavenda.yuuka.data.model.Summary
import dev.gavenda.yuuka.data.model.Trend
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.data.remote.apiJson
import dev.gavenda.yuuka.domain.LedgerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/**
 * Computes monthly [Summary] and 12-month [Trend] directly from Room via
 * [LedgerEngine], and persists budget & income plan edits to both Room and Firestore.
 */
class BudgetRepository(
    private val firestore: FirestoreStore,
    private val syncRepository: SyncRepository,
    private val settingsDao: SettingsDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val budgetDao: BudgetDao,
    private val incomePlanDao: IncomePlanDao,
    private val summaryDao: SummaryDao,
    private val investmentDao: InvestmentDao,
) {
    fun observeSummary(month: String): Flow<Summary?> =
        summaryDao.observe(month).map { entity -> entity?.let { apiJson.decodeFromString(Summary.serializer(), it.json) } }
            .flowOn(Dispatchers.Default)

    suspend fun refreshSummary(month: String): Summary {
        val summary = LedgerEngine.computeSummary(
            month = month,
            settings = settingsDao.current(),
            accounts = accountDao.all(),
            categories = categoryDao.all(),
            transactions = transactionDao.all(),
            budgets = budgetDao.all(),
            incomePlans = incomePlanDao.all(),
            trades = investmentDao.trades(),
            securities = investmentDao.allSecurities(),
            prices = investmentDao.allPrices(),
        )
        summaryDao.upsert(SummaryEntity(month, apiJson.encodeToString(Summary.serializer(), summary), System.currentTimeMillis()))
        return summary
    }

    fun observeTrend(month: String): Flow<Trend?> =
        summaryDao.observe(trendKey(month)).map { entity -> entity?.let { apiJson.decodeFromString(Trend.serializer(), it.json) } }
            .flowOn(Dispatchers.Default)

    suspend fun refreshTrend(month: String): Trend {
        val trend = LedgerEngine.computeTrend(
            month = month,
            count = TREND_MONTHS,
            accounts = accountDao.all(),
            transactions = transactionDao.all(),
            trades = investmentDao.trades(),
            securities = investmentDao.allSecurities(),
            prices = investmentDao.allPrices(),
        )
        summaryDao.upsert(SummaryEntity(trendKey(month), apiJson.encodeToString(Trend.serializer(), trend), System.currentTimeMillis()))
        return trend
    }

    private fun trendKey(month: String) = "trend:$month"

    suspend fun setBudgetAmount(categoryId: String, month: String, amount: Long) =
        setBudget(categoryId, month, amount = amount, percentBp = null)

    suspend fun setBudgetPercent(categoryId: String, month: String, percent: Double) =
        setBudget(categoryId, month, amount = 0L, percentBp = (percent * 100.0).roundToInt().coerceIn(0, 10_000))

    private suspend fun setBudget(categoryId: String, month: String, amount: Long, percentBp: Int?) {
        val mode = settingsDao.current()?.budgetMode ?: BudgetMode.fixed.name
        val storedMonth = LedgerEngine.budgetMonthKey(mode, month)
        val existing = budgetDao.forCategoryAndMonth(categoryId, storedMonth)
        val now = Provisional.touchedAt()
        val entity = BudgetEntity(
            id = existing?.id ?: Ids.new(Ids.BUDGET),
            categoryId = categoryId,
            month = storedMonth,
            amount = if (percentBp != null) 0L else amount,
            percentBp = percentBp,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        budgetDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putBudget(batch, uid, entity) }
        syncRepository.invalidateSummariesOnly()
    }

    suspend fun setIncomePlan(month: String, amount: Long, mode: String, grossAmount: Long?) {
        val budgetMode = settingsDao.current()?.budgetMode ?: BudgetMode.fixed.name
        val storedMonth = LedgerEngine.budgetMonthKey(budgetMode, month)
        val existing = incomePlanDao.forMonth(storedMonth)
        val now = Provisional.touchedAt()
        val entity = IncomePlanEntity(
            id = existing?.id ?: Ids.new(Ids.INCOME_PLAN),
            month = storedMonth,
            amount = amount,
            mode = mode,
            grossAmount = if (mode == "gross") grossAmount else null,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        incomePlanDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putIncomePlan(batch, uid, entity) }
        syncRepository.invalidateSummariesOnly()
    }
}

/** How many months the dashboard's trend covers, ending at the month on show. */
const val TREND_MONTHS = 12
