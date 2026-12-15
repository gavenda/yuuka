package dev.gavenda.yuuka.repository

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.Provisional
import dev.gavenda.yuuka.data.local.dao.AccountDao
import dev.gavenda.yuuka.data.local.dao.CategoryDao
import dev.gavenda.yuuka.data.local.dao.InvestmentDao
import dev.gavenda.yuuka.data.local.dao.TransactionDao
import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.model.EtfMatch
import dev.gavenda.yuuka.data.model.PricePoint
import dev.gavenda.yuuka.data.model.Security
import dev.gavenda.yuuka.data.model.SystemCategories
import dev.gavenda.yuuka.data.model.Trade
import dev.gavenda.yuuka.data.remote.ApiError
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.data.remote.YahooEtfClient
import dev.gavenda.yuuka.domain.legLabels
import dev.gavenda.yuuka.domain.positions
import dev.gavenda.yuuka.domain.tradeCash
import dev.gavenda.yuuka.sync.MarketDataRunner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * PSE stocks, UITFs, and ETFs. Prices come directly from PHISIX, uitf.com.ph,
 * and Yahoo Finance on-device via [MarketDataRunner] and [YahooEtfClient], and
 * trades + cash legs persist atomically to Room and Firestore.
 */
class InvestmentRepository(
    private val firestore: FirestoreStore,
    private val syncRepository: SyncRepository,
    private val yahooEtfClient: YahooEtfClient,
    private val marketDataRunner: MarketDataRunner,
    private val dao: InvestmentDao,
    private val transactionDao: TransactionDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
) {
    val securities: Flow<List<Security>> = dao.observeSecurities().map { list -> list.map { it.toDomain() } }
    val trades: Flow<List<Trade>> = dao.observeTrades().map { list -> list.map { it.toDomain() } }

    fun prices(symbol: String): Flow<List<PricePoint>> = dao.observePrices(symbol).map { list -> list.map { it.toDomain() } }

    suspend fun refresh() {
        marketDataRunner.runAll()
    }

    suspend fun refreshTrades() {
        // Trades live locally in Room and are synced in SyncRepository.fullSync().
    }

    /** Direct on-device Yahoo Finance ETF search. */
    suspend fun searchEtfs(query: String): List<EtfMatch> = yahooEtfClient.search(query)

    /** Resolves an ETF directly from Yahoo Finance (1y closes) and stores it in Room & Firestore. */
    suspend fun addSecurity(symbol: String): Security {
        val resolved = marketDataRunner.resolveEtf(symbol)
            ?: throw ApiError(404, "Could not find ETF $symbol on Yahoo Finance.")
        return resolved.toDomain()
    }

    /** Loads a symbol's price history from Firestore if not already cached locally. */
    suspend fun refreshPrices(symbol: String) {
        if (dao.pricesFor(symbol).isEmpty()) {
            val (prices, gaps) = firestore.fetchPriceHistory(symbol)
            if (prices.isNotEmpty()) dao.insertPrices(prices)
            if (gaps.isNotEmpty()) dao.insertGaps(gaps)
        }
    }

    suspend fun createTrade(
        accountId: String,
        symbol: String,
        kind: String,
        occurredOn: String,
        units: Long,
        price: Long,
        gross: Long?,
        fees: Long,
    ) {
        val id = Ids.new(Ids.TRADE)
        val transactionId = Ids.new(Ids.TRANSACTION)
        val amount = tradeCash(kind, units, price, fees, gross)
        val account = accountDao.byId(accountId)
        val name = dao.security(symbol)?.name
        val now = Provisional.touchedAt()

        val tradeEntity = TradeEntity(
            id = id,
            accountId = accountId,
            accountName = account?.name,
            symbol = symbol,
            name = name,
            kind = kind,
            occurredOn = occurredOn,
            units = units,
            price = price,
            gross = gross,
            fees = fees,
            amount = amount,
            transactionId = transactionId,
            createdAt = now,
            updatedAt = now,
        )

        val candidate = (dao.trades() + tradeEntity).map { it.toDomain() }
        if (positions(candidate) == null) {
            throw ApiError(409, "That sell exceeds the shares held at that date.")
        }

        val legRow = leg(transactionId, accountId, account, kind, symbol, name, occurredOn, units, amount, systemCategory(kind), now)
        transactionDao.saveLocal(listOf(legRow), emptyList())
        dao.upsertTrade(tradeEntity)

        firestore.commitAsync { uid, batch ->
            firestore.putTransaction(batch, uid, legRow, emptyList())
            firestore.putTrade(batch, uid, tradeEntity)
        }
        syncRepository.recomputeLocalLedger()
    }

    suspend fun updateTrade(
        id: String,
        accountId: String,
        symbol: String,
        kind: String,
        occurredOn: String,
        units: Long,
        price: Long,
        gross: Long?,
        fees: Long,
    ) {
        val existing = dao.trade(id) ?: return
        val amount = tradeCash(kind, units, price, fees, gross)
        val account = accountDao.byId(accountId)
        val name = dao.security(symbol)?.name
        val now = Provisional.touchedAt()

        val updatedTrade = existing.copy(
            accountId = accountId,
            accountName = account?.name,
            symbol = symbol,
            name = name,
            kind = kind,
            occurredOn = occurredOn,
            units = units,
            price = price,
            gross = gross,
            fees = fees,
            amount = amount,
            updatedAt = now,
        )

        val candidate = dao.trades().map { if (it.id == id) updatedTrade else it }.map { it.toDomain() }
        if (positions(candidate) == null) {
            throw ApiError(409, "This edit would leave a later sell without enough shares.")
        }

        val existingLeg = transactionDao.byId(existing.transactionId)
        val legRow = leg(
            existing.transactionId,
            accountId,
            account,
            kind,
            symbol,
            name,
            occurredOn,
            units,
            amount,
            systemCategory(kind),
            existingLeg?.createdAt ?: existing.createdAt,
            now,
        )
        transactionDao.saveLocal(listOf(legRow), emptyList())
        dao.upsertTrade(updatedTrade)

        firestore.commitAsync { uid, batch ->
            firestore.putTransaction(batch, uid, legRow, emptyList())
            firestore.putTrade(batch, uid, updatedTrade)
        }
        syncRepository.recomputeLocalLedger()
    }

    private suspend fun systemCategory(kind: String) = categoryDao.bySystem(SystemCategories.forTrade(kind))

    private fun leg(
        id: String,
        accountId: String,
        account: AccountEntity?,
        kind: String,
        symbol: String,
        name: String?,
        occurredOn: String,
        units: Long,
        amount: Long,
        category: CategoryEntity?,
        createdAt: String,
        updatedAt: String = createdAt,
    ): TransactionEntity {
        val (payee, notes) = legLabels(kind, symbol, name, units)
        return Provisional.transaction(
            id = id,
            accountId = accountId,
            account = account,
            category = category,
            amount = amount,
            occurredOn = occurredOn,
            payee = payee,
            notes = notes,
        ).copy(createdAt = createdAt, updatedAt = updatedAt)
    }

    suspend fun deleteTrade(id: String) {
        val trade = dao.trade(id) ?: return
        val remaining = dao.trades().filter { it.id != id }.map { it.toDomain() }
        if (positions(remaining) == null) {
            throw ApiError(409, "Deleting this trade would leave a later sell without enough shares.")
        }
        dao.deleteTrade(id)
        transactionDao.deleteLocal(trade.transactionId, null)

        firestore.commitAsync { uid, batch ->
            firestore.deleteTrade(batch, uid, id)
            firestore.deleteTransaction(batch, uid, trade.transactionId)
        }
        syncRepository.recomputeLocalLedger()
    }
}
