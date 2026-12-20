package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.YuukaDatabase
import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.model.Summary
import dev.gavenda.yuuka.data.model.Trend
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.LedgerEngine
import dev.gavenda.yuuka.domain.addMonths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import kotlin.math.roundToInt

/** Snapshot computed reactively from Room for one dashboard month. */
data class DashboardSnapshot(
    val summary: Summary,
    val previous: Summary,
    val trend: Trend,
)

private data class LedgerInputs(
    val accountTypes: List<AccountTypeEntity>,
    val accounts: List<AccountEntity>,
    val categories: List<CategoryEntity>,
    val transactions: List<TransactionEntity>,
    val budgets: List<BudgetEntity>,
    val incomePlans: List<IncomePlanEntity>,
    val trades: List<TradeEntity>,
    val securities: List<SecurityEntity>,
    val prices: List<StockPriceEntity>,
)

/**
 * Reactively derives monthly [Summary] and 12-month [Trend] directly from Room via
 * [LedgerEngine], and persists fixed budget & income plan edits to both Room and Firestore.
 */
class BudgetRepository(
    private val firestore: FirestoreStore,
    database: YuukaDatabase,
) {
    private val accountTypeDao = database.accountTypeDao()
    private val accountDao = database.accountDao()
    private val categoryDao = database.categoryDao()
    private val transactionDao = database.transactionDao()
    private val budgetDao = database.budgetDao()
    private val incomePlanDao = database.incomePlanDao()
    private val investmentDao = database.investmentDao()

    private val ledgerInputs: Flow<LedgerInputs> = combine(
        combine(
            accountTypeDao.observeAll(),
            accountDao.observeAll(),
            categoryDao.observeAll(),
            transactionDao.observeAll(),
            budgetDao.observeAll(),
        ) { accountTypes, accounts, categories, transactions, budgets ->
            LedgerInputs(accountTypes, accounts, categories, transactions, budgets, emptyList(), emptyList(), emptyList(), emptyList())
        },
        combine(
            incomePlanDao.observeAll(),
            investmentDao.observeTrades(),
            investmentDao.observeSecurities(),
            investmentDao.observeAllPrices(),
        ) { incomePlans, trades, securities, prices ->
            listOf(incomePlans, trades, securities, prices)
        },
    ) { base, rest ->
        @Suppress("UNCHECKED_CAST")
        base.copy(
            incomePlans = rest[0] as List<IncomePlanEntity>,
            trades = rest[1] as List<TradeEntity>,
            securities = rest[2] as List<SecurityEntity>,
            prices = rest[3] as List<StockPriceEntity>,
        )
    }.conflate()

    fun observeSummary(month: String): Flow<Summary> =
        ledgerInputs.map { input -> computeSummaryFor(month, input) }.flowOn(Dispatchers.Default)

    fun observeDashboard(month: String): Flow<DashboardSnapshot> =
        ledgerInputs.map { input ->
            DashboardSnapshot(
                summary = computeSummaryFor(month, input),
                previous = computeSummaryFor(addMonths(month, -1), input),
                trend = LedgerEngine.computeTrend(
                    month = month,
                    count = TREND_MONTHS,
                    accounts = input.accounts,
                    transactions = input.transactions,
                    trades = input.trades,
                    securities = input.securities,
                    prices = input.prices,
                ),
            )
        }.flowOn(Dispatchers.Default)

    private fun computeSummaryFor(month: String, input: LedgerInputs): Summary = LedgerEngine.computeSummary(
        month = month,
        accounts = input.accounts,
        categories = input.categories,
        transactions = input.transactions,
        budgets = input.budgets,
        incomePlans = input.incomePlans,
        trades = input.trades,
        securities = input.securities,
        prices = input.prices,
        accountTypes = input.accountTypes,
    )

    suspend fun setBudgetAmount(categoryId: String, amount: Long) =
        setBudget(categoryId, amount = amount, percentBp = null)

    suspend fun setBudgetPercent(categoryId: String, percent: Double) =
        setBudget(categoryId, amount = 0L, percentBp = (percent * 100.0).roundToInt().coerceIn(0, 10_000))

    private suspend fun setBudget(categoryId: String, amount: Long, percentBp: Int?) {
        val existing = budgetDao.forCategory(categoryId)
        val now = Instant.now().toString()
        val entity = BudgetEntity(
            id = existing?.id ?: Ids.new(Ids.BUDGET),
            categoryId = categoryId,
            amount = if (percentBp != null) 0L else amount,
            percentBp = percentBp,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        budgetDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putBudget(batch, uid, entity) }
    }

    suspend fun setIncomePlan(amount: Long, mode: String, grossAmount: Long?) {
        val existing = incomePlanDao.current()
        val now = Instant.now().toString()
        val entity = IncomePlanEntity(
            id = existing?.id ?: Ids.new(Ids.INCOME_PLAN),
            amount = amount,
            mode = mode,
            grossAmount = if (mode == "gross") grossAmount else null,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        incomePlanDao.upsert(entity)
        firestore.commitAsync { uid, batch -> firestore.putIncomePlan(batch, uid, entity) }
    }
}

/** How many months the dashboard's trend covers, ending at the month on show. */
const val TREND_MONTHS = 12
