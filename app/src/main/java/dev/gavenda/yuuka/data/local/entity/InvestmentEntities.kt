package dev.gavenda.yuuka.data.local.entity

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import dev.gavenda.yuuka.data.model.PricePoint
import dev.gavenda.yuuka.data.model.Security
import dev.gavenda.yuuka.data.model.Trade

/** Every PSE stock at its latest close, every UITF at its latest NAVPU and every ETF looked up. */
@Entity(tableName = "securities")
data class SecurityEntity(
    @PrimaryKey val symbol: String,
    val name: String,
    val price: Long,
    val changeBp: Long?,
    val asOf: String,
    val logoUrl: String?,
    val kind: String,
    val provider: String?,
    val providerId: Int? = null,
    val classification: String?,
    val currency: String,
    val exchange: String?,
    val logoCheckedAt: String? = null,
    val updatedAt: String = "",
)

@Entity(tableName = "trades")
data class TradeEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val accountName: String?,
    val symbol: String,
    val name: String?,
    val kind: String,
    val occurredOn: String,
    val units: Long,
    val price: Long,
    val gross: Long?,
    val fees: Long,
    val amount: Long,
    val transactionId: String,
    val createdAt: String,
    val updatedAt: String,
)

/** A security's daily closes. */
@Entity(tableName = "stock_prices", primaryKeys = ["symbol", "day"])
data class StockPriceEntity(
    val symbol: String,
    val day: String,
    val close: Long,
)

/** Weekdays PHISIX had no close for, so backfill does not ask again. */
@Entity(tableName = "stock_price_gaps", primaryKeys = ["symbol", "day"])
data class StockPriceGapEntity(
    val symbol: String,
    val day: String,
)

/** Trust entities scraped from uitf.com.ph. */
@Entity(tableName = "fund_providers")
data class FundProviderEntity(
    @PrimaryKey val id: Int,
    val name: String,
    val checkedAt: String? = null,
)

fun Security.toEntity(
    providerId: Int? = null,
    logoCheckedAt: String? = null,
    updatedAt: String = "",
) = SecurityEntity(
    symbol = symbol,
    name = name,
    price = price,
    changeBp = changeBp,
    asOf = asOf,
    logoUrl = logoUrl,
    kind = kind,
    provider = provider,
    providerId = providerId,
    classification = classification,
    currency = currency,
    exchange = exchange,
    logoCheckedAt = logoCheckedAt,
    updatedAt = updatedAt,
)

fun SecurityEntity.toDomain() = Security(symbol, name, price, changeBp, asOf, logoUrl, kind, provider, classification, currency, exchange)

fun Trade.toEntity() = TradeEntity(
    id, accountId, accountName, symbol, name, kind, occurredOn, units, price, gross, fees, amount, transactionId, createdAt, updatedAt,
)
fun TradeEntity.toDomain() = Trade(
    id, accountId, accountName, symbol, name, kind, occurredOn, units, price, gross, fees, amount, transactionId, createdAt, updatedAt,
)

fun PricePoint.toEntity(symbol: String) = StockPriceEntity(symbol, day, close)
fun StockPriceEntity.toDomain() = PricePoint(day, close)
