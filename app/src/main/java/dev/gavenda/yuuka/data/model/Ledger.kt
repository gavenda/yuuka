package dev.gavenda.yuuka.data.model

/** Per-user preferences. */
data class Settings(
    /** The currency every aggregate figure is displayed in. */
    val displayCurrency: String,
    /** Which account a new transaction opens on. Null falls back to the first active account. */
    val defaultAccountId: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

/**
 * The "Save the Change" round-up rule. Not provisioned on sign-in — a user who
 * never opens the feature never gets a row, so a missing rule reads the same
 * as this default (disabled, no destination).
 */
data class RoundUpRule(
    val enabled: Boolean = false,
    /** Minor-unit multiple to round up to: 1000 (₱10) or 10000 (₱100). */
    val roundTo: Long = 1000,
    val destinationAccountId: String? = null,
    /** Must be a transfer-scope category — a round-up posts as an ordinary transfer. Null stays uncategorized. */
    val categoryId: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
)

/** A user-defined account type. Everyone starts with a default set. */
data class AccountType(
    val id: String,
    val name: String,
    val sortOrder: Int,
    val archived: Boolean,
    /** How many accounts currently use it — a type in use cannot be deleted. */
    val accountCount: Int,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class Account(
    val id: String,
    val name: String,
    val typeId: String,
    val typeName: String? = null,
    val currency: String,
    /** Optional http(s) image URL shown beside the account. */
    val logoUrl: String? = null,
    /** Applies an invert filter to the logo in dark mode, for a dark mark that would otherwise disappear. */
    val logoInvertDark: Boolean = false,
    /** A preset bank's key ([dev.gavenda.yuuka.ui.common.Banks]), whose logo replaces [logoUrl]; null for Custom. */
    val bank: String? = null,
    /** Whether this account's own purchases round up under "Save the Change". */
    val roundUpSource: Boolean = false,
    val startingBalance: Long,
    val balance: Long,
    val archived: Boolean,
    val createdAt: String = "",
    val updatedAt: String = "",
)

/** A user-defined label. Unlike a category it changes no figure — it is only there to read a transaction by. */
data class Tag(
    val id: String,
    val name: String,
    val color: String,
    /** How many transactions wear it. A transfer counts once, not once per leg. */
    val transactionCount: Int = 0,
    /** What its transactions come to, in minor units and signed like them; a transfer counts by its outflow leg. */
    val total: Long = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
)

/**
 * What a category is for. [income] and [expense] categorise spending and
 * income; [transfer] categorises movements between the user's own accounts.
 */
enum class CategoryKind {
    income,
    expense,
    transfer,
}

data class Category(
    val id: String,
    val name: String,
    val kind: CategoryKind,
    val color: String,
    val sortOrder: Int = 0,
    val archived: Boolean,
    /** Null for a top-level category. Nesting is one level deep. */
    val parentId: String? = null,
    /**
     * Set on a category nobody can change, which a trade's cash is filed under: [SystemCategories.INVESTMENTS]
     * (the transfer Investments) a buy's and a sell's, [SystemCategories.INVESTMENT_INCOME] a dividend's.
     */
    val system: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

/** The keys of the system categories, as the API names them (`SYSTEM_CATEGORIES`). */
object SystemCategories {
    const val INVESTMENTS = "investments"
    const val INVESTMENT_INCOME = "investment_income"

    /** Where a trade of this kind files its cash. */
    fun forTrade(kind: String): String = if (kind == "dividend") INVESTMENT_INCOME else INVESTMENTS
}
