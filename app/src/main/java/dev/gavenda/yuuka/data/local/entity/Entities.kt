package dev.gavenda.yuuka.data.local.entity

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * Local Room mirror of the user's Firestore ledger. Every screen observes
 * reactive Flows from here, while derived aggregates (balances, tag totals,
 * running balances, summaries, trends) are computed locally in [dev.gavenda.yuuka.domain.LedgerEngine].
 */

@Entity(tableName = "account_types")
data class AccountTypeEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sortOrder: Int,
    val archived: Boolean,
    val accountCount: Int,
    val createdAt: String,
    val updatedAt: String,
)

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val typeId: String,
    val typeName: String?,
    val currency: String,
    val logoUrl: String?,
    val logoInvertDark: Boolean,
    val bank: String?,
    val roundUpSource: Boolean,
    val startingBalance: Long,
    val balance: Long,
    val archived: Boolean,
    val createdAt: String,
    val updatedAt: String,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: String,
    val color: String,
    val sortOrder: Int,
    val archived: Boolean,
    val parentId: String?,
    val createdAt: String,
    val updatedAt: String,
    val system: String? = null,
)

/** A single row, pinned at id 0 — there is exactly one settings record per signed-in user. */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 0,
    val displayCurrency: String,
    val budgetMode: String,
    val defaultAccountId: String?,
    val createdAt: String,
    val updatedAt: String,
)

/** Single row, pinned at id 0 — mirrors [SettingsEntity]. */
@Entity(tableName = "round_up_rule")
data class RoundUpRuleEntity(
    @PrimaryKey val id: Int = 0,
    val enabled: Boolean,
    val roundTo: Long,
    val destinationAccountId: String?,
    val categoryId: String?,
    val createdAt: String?,
    val updatedAt: String?,
)

@Entity(tableName = "tags")
data class TagEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: String,
    val transactionCount: Int,
    val total: Long,
    val createdAt: String,
    val updatedAt: String,
)

@Entity(tableName = "transfers")
data class TransferEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val createdAt: String,
)

/**
 * Which tags a transaction wears. Deliberately without foreign keys: a transaction is written with
 * `REPLACE`, which deletes the old row first, and a cascade would take its links with it.
 */
@Entity(tableName = "transaction_tags", primaryKeys = ["transactionId", "tagId"], indices = [Index("tagId")])
data class TransactionTagEntity(
    val transactionId: String,
    val tagId: String,
)

@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val accountName: String?,
    val categoryId: String?,
    val categoryName: String?,
    val categoryColor: String?,
    val amount: Long,
    val occurredOn: String,
    val payee: String,
    val notes: String,
    val transferId: String?,
    /** The transfer this row is the fee of, an ordinary expense that goes when the transfer does. */
    val feeTransferId: String? = null,
    /** Where the row came from: `'manual'`, `'subscription'`, or `'round_up'`. */
    val source: String = "manual",
    /** Posted by a subscription at 00:00 UTC, so its time of day is not the user's to change. */
    val automated: Boolean,
    val runningBalance: Long,
    val createdAt: String,
    val updatedAt: String,
)

@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey val id: String,
    val categoryId: String,
    /** Null for a fixed budget, `YYYY-MM` for a monthly one. */
    val month: String?,
    val amount: Long,
    /** Basis points (0..10000), or null for a fixed amount. */
    val percentBp: Int?,
    val createdAt: String,
    val updatedAt: String,
)

@Entity(tableName = "income_plans")
data class IncomePlanEntity(
    @PrimaryKey val id: String,
    /** Null for a fixed plan, `YYYY-MM` for a monthly one. */
    val month: String?,
    val amount: Long,
    val mode: String,
    val grossAmount: Long?,
    val createdAt: String,
    val updatedAt: String,
)

/** Cached monthly summary / trend JSON, recomputed locally whenever the ledger changes. */
@Entity(tableName = "summaries")
data class SummaryEntity(
    @PrimaryKey val month: String,
    val json: String,
    val cachedAt: Long,
)

@Entity(tableName = "payees")
data class PayeeEntity(
    @PrimaryKey val id: String,
    val payee: String,
    val kind: String,
    val accountId: String?,
    val accountName: String?,
    val toAccountId: String?,
    val toAccountName: String?,
    val categoryId: String?,
    val categoryName: String?,
    val categoryColor: String?,
    val notes: String,
    val usedCount: Int,
    val lastUsedAt: String,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val accountName: String?,
    val categoryId: String?,
    val categoryName: String?,
    val categoryColor: String?,
    val amount: Long,
    val payee: String,
    val notes: String,
    val startOn: String,
    val dayOfMonth: Int,
    val nextRunOn: String,
    val lastRunOn: String?,
    val enabled: Boolean,
    val createdAt: String,
    val updatedAt: String,
)
