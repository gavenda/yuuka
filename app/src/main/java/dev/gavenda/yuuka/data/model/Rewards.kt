package dev.gavenda.yuuka.data.model

import androidx.compose.runtime.Immutable
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY

@Suppress("EnumEntryName") // persisted Firestore values
enum class InterestFrequency {
    daily,
    monthly,
}

/**
 * Automatic interest earned on an account's balance, posted daily or monthly as an
 * ordinary automated income transaction at 00:00 UTC.
 */
@Immutable
data class InterestRule(
    val id: String,
    val accountId: String,
    val accountName: String? = null,
    val accountCurrency: String = DEFAULT_CURRENCY,
    val accountBalance: Long = 0L,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val categoryColor: String? = null,
    /** Annual rate (p.a.) in basis points: 100 = 1%, 425 = 4.25%. */
    val annualRateBp: Int,
    val frequency: InterestFrequency,
    /** Optional withholding tax in basis points: 2000 = 20%, 0 = none. */
    val withholdingTaxBp: Int = 0,
    /** Optional maximum balance in minor units that earns interest; null is uncapped. */
    val balanceCap: Long? = null,
    /** The date the schedule was started from; its day of the month anchors monthly payouts. */
    val startOn: String,
    val dayOfMonth: Int,
    /** The next UTC date (YYYY-MM-DD) this rule will post interest. */
    val nextRunOn: String,
    val lastRunOn: String? = null,
    /** Paused rules post nothing. */
    val enabled: Boolean = true,
    val createdAt: String = "",
    val updatedAt: String = "",
)

/**
 * Automatic cashback credited back to an account whenever a new manual expense is recorded on it.
 */
@Immutable
data class CashbackRule(
    val id: String,
    val accountId: String,
    val accountName: String? = null,
    val accountCurrency: String = DEFAULT_CURRENCY,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val categoryColor: String? = null,
    /** Cashback percentage in basis points: 100 = 1%, 150 = 1.5%. */
    val rateBp: Int,
    /** Optional maximum cashback earned per calendar month in minor units; null is uncapped. */
    val monthlyCap: Long? = null,
    /** Cashback already posted on this account in the current UTC calendar month (derived). */
    val earnedThisMonth: Long = 0L,
    /** Paused rules post nothing. */
    val enabled: Boolean = true,
    val createdAt: String = "",
    val updatedAt: String = "",
)
