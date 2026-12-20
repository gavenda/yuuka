package dev.gavenda.yuuka.data.model

import androidx.compose.runtime.Immutable

/** The part of a [Tag] a transaction carries: enough to draw its chip. */
@Immutable
data class TransactionTag(
    val id: String,
    val name: String,
    val color: String,
)

@Immutable
data class Transaction(
    val id: String,
    val accountId: String,
    val accountName: String? = null,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val categoryColor: String? = null,
    val amount: Long,
    val occurredOn: String,
    val payee: String,
    val notes: String = "",
    val transferId: String? = null,
    /** Set on the expense a transfer's fee posted: the transfer it was paid for. It goes when the transfer does. */
    val feeTransferId: String? = null,
    /** Posted by a scheduled automation (subscription or interest) at 00:00 UTC, so its time of day is not the user's to change. */
    val automated: Boolean = false,
    /** Origin of the row: `'manual'`, `'subscription'`, `'round_up'`, `'interest'`, or `'cashback'`. */
    val source: String = "manual",
    /** The tags it wears, in name order. Both legs of a transfer wear the same ones. */
    val tags: List<TransactionTag> = emptyList(),
    /** This account's own balance immediately after the transaction posted. */
    val runningBalance: Long,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Suppress("EnumEntryName") // persisted Firestore values
enum class IncomePlanMode {
    gross,
    fixed,
}

@Immutable
data class SubcategoryBreakdown(
    val categoryId: String,
    val name: String,
    val color: String,
    /** Already included in the parent's [actual]. */
    val actual: Long,
)

@Immutable
data class CategoryBreakdown(
    val categoryId: String,
    val name: String,
    val kind: CategoryKind,
    val color: String,
    val planned: Long,
    /** Set when [planned] is a share of the month's planned income rather than a fixed amount. */
    val plannedPercent: Double? = null,
    /** Includes everything filed under this category's children. */
    val actual: Long,
    val remaining: Long,
    val children: List<SubcategoryBreakdown> = emptyList(),
)

@Immutable
data class DailySpend(val date: String, val amount: Long)

/** One month of trend data; [netWorth] is what every account added up to at its end, worked back from today's balances. */
@Immutable
data class TrendMonth(val month: String, val income: Long, val expenses: Long, val net: Long, val netWorth: Long)

/** Income, spending and net worth month by month, oldest first, ending at [month]. */
data class Trend(val month: String, val months: List<TrendMonth> = emptyList())

/** One payee's share of a month's spending: a positive [amount] over [count] transactions. */
@Immutable
data class PayeeSpend(val payee: String, val amount: Long, val count: Int)

data class Summary(
    val month: String,
    val income: Long,
    val expenses: Long,
    val net: Long,
    /** The planned total for the month, set separately from actual income — what a percent-based budget is a share of. */
    val plannedIncome: Long,
    /** How [plannedIncome] was set, so the Budget screen can reopen its editor in the same mode. */
    val plannedIncomeMode: IncomePlanMode,
    val plannedIncomeGrossAmount: Long? = null,
    val netWorth: Long,
    /** Money moved into transfer-categorised destinations, e.g. investments. */
    val cashflow: Long,
    val totalBudgeted: Long,
    val accounts: List<Account> = emptyList(),
    val categories: List<CategoryBreakdown> = emptyList(),
    val dailySpend: List<DailySpend> = emptyList(),
    /** The payees the month's spending went to, the most first. Transfers are left out. */
    val topPayees: List<PayeeSpend> = emptyList(),
    /** What "Save the Change" rounded up this month, as a positive amount. */
    val roundUps: Long = 0,
)

@Suppress("EnumEntryName") // persisted Firestore values
enum class PayeeKind {
    expense,
    income,
    transfer,
}

/** A remembered payee and what it was last filed under. */
data class Payee(
    val id: String,
    val payee: String,
    val kind: PayeeKind,
    val accountId: String? = null,
    val accountName: String? = null,
    val toAccountId: String? = null,
    val toAccountName: String? = null,
    val categoryId: String? = null,
    val categoryName: String? = null,
    val categoryColor: String? = null,
    val notes: String = "",
    val usedCount: Int = 0,
    val lastUsedAt: String = "",
)
