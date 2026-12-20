package dev.gavenda.yuuka.data.local.dao

import androidx.room3.*
import dev.gavenda.yuuka.data.local.entity.FundProviderEntity
import dev.gavenda.yuuka.data.local.entity.SecurityEntity
import dev.gavenda.yuuka.data.local.entity.StockPriceEntity
import dev.gavenda.yuuka.data.local.entity.StockPriceGapEntity
import dev.gavenda.yuuka.data.local.entity.TradeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface InvestmentDao {
    @Query("SELECT * FROM securities ORDER BY symbol")
    fun observeSecurities(): Flow<List<SecurityEntity>>

    @Query("SELECT * FROM securities ORDER BY symbol")
    suspend fun allSecurities(): List<SecurityEntity>

    @Query("SELECT * FROM securities WHERE kind = :kind ORDER BY symbol")
    suspend fun securitiesByKind(kind: String): List<SecurityEntity>

    @Query("SELECT * FROM securities WHERE symbol = :symbol")
    suspend fun security(symbol: String): SecurityEntity?

    @Query("DELETE FROM securities")
    suspend fun clearSecurities()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSecurities(securities: List<SecurityEntity>)

    @Upsert
    suspend fun upsertSecurity(security: SecurityEntity)

    @Transaction
    suspend fun replaceSecurities(securities: List<SecurityEntity>) {
        clearSecurities()
        insertSecurities(securities)
    }

    @Query("SELECT * FROM trades ORDER BY occurredOn DESC, createdAt DESC")
    fun observeTrades(): Flow<List<TradeEntity>>

    @Query("SELECT * FROM trades")
    suspend fun trades(): List<TradeEntity>

    @Query("SELECT * FROM trades WHERE id = :id")
    suspend fun trade(id: String): TradeEntity?

    @Query("SELECT * FROM trades WHERE transactionId = :transactionId LIMIT 1")
    suspend fun tradeByTransactionId(transactionId: String): TradeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrade(trade: TradeEntity)

    @Query("DELETE FROM trades WHERE id = :id")
    suspend fun deleteTrade(id: String)

    @Query("DELETE FROM trades WHERE accountId = :accountId")
    suspend fun deleteTradesByAccountId(accountId: String)

    @Query("DELETE FROM trades")
    suspend fun clearTrades()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrades(trades: List<TradeEntity>)

    @Transaction
    suspend fun replaceTrades(trades: List<TradeEntity>) {
        clearTrades()
        insertTrades(trades)
    }

    @Query("SELECT * FROM stock_prices WHERE symbol = :symbol ORDER BY day ASC")
    fun observePrices(symbol: String): Flow<List<StockPriceEntity>>

    @Query("SELECT * FROM stock_prices WHERE symbol = :symbol ORDER BY day ASC")
    suspend fun pricesFor(symbol: String): List<StockPriceEntity>

    @Query("SELECT * FROM stock_prices")
    fun observeAllPrices(): Flow<List<StockPriceEntity>>

    @Query("SELECT * FROM stock_prices")
    suspend fun allPrices(): List<StockPriceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrices(prices: List<StockPriceEntity>)

    @Query("DELETE FROM stock_prices")
    suspend fun clearPrices()

    @Query("SELECT * FROM stock_price_gaps WHERE symbol = :symbol")
    suspend fun gapsFor(symbol: String): List<StockPriceGapEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGaps(gaps: List<StockPriceGapEntity>)

    @Query("DELETE FROM stock_price_gaps")
    suspend fun clearGaps()

    @Query("SELECT * FROM fund_providers ORDER BY id ASC")
    suspend fun allFundProviders(): List<FundProviderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFundProviders(providers: List<FundProviderEntity>)

    @Query("DELETE FROM fund_providers")
    suspend fun clearFundProviders()

    @Transaction
    suspend fun replaceFundProviders(providers: List<FundProviderEntity>) {
        clearFundProviders()
        upsertFundProviders(providers)
    }
}
