package dev.gavenda.yuuka.data.local

import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.model.*

/** Normalized Room entity -> domain projection mappers. */

fun AccountTypeEntity.toDomain(accountCount: Int = 0) =
    AccountType(id, name, sortOrder, archived, accountCount, createdAt, updatedAt)

fun AccountEntity.toDomain(typeName: String? = null, balance: Long = startingBalance) =
    Account(id, name, typeId, typeName, currency, logoUrl, logoInvertDark, bank, roundUpSource, startingBalance, balance, archived, createdAt, updatedAt)

fun CategoryEntity.toDomain() = Category(
    id = id,
    name = name,
    kind = enumValueOf<CategoryKind>(kind),
    color = color,
    sortOrder = sortOrder,
    archived = archived,
    parentId = parentId,
    system = system,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun TagEntity.toDomain(transactionCount: Int = 0, total: Long = 0L) =
    Tag(id, name, color, transactionCount, total, createdAt, updatedAt)

fun SettingsEntity.toDomain() = Settings(displayCurrency, defaultAccountId, createdAt, updatedAt)

fun RoundUpRuleEntity.toDomain() = RoundUpRule(enabled, roundTo, destinationAccountId, categoryId, createdAt, updatedAt)

fun PayeeEntity.toDomain(
    accountName: String? = null,
    toAccountName: String? = null,
    categoryName: String? = null,
    categoryColor: String? = null,
) = Payee(
    id = id,
    payee = payee,
    kind = runCatching { enumValueOf<PayeeKind>(kind) }.getOrDefault(PayeeKind.expense),
    accountId = accountId,
    accountName = accountName,
    toAccountId = toAccountId,
    toAccountName = toAccountName,
    categoryId = categoryId,
    categoryName = categoryName,
    categoryColor = categoryColor,
    notes = notes,
    usedCount = usedCount,
    lastUsedAt = lastUsedAt,
)

/** Tags read in a steady order, so a transaction's chips do not shuffle between loads. */
fun TransactionWithTags.toDomain(
    accountName: String? = null,
    categoryName: String? = null,
    categoryColor: String? = null,
    runningBalance: Long = 0L,
) = transaction.toDomain(
    tags = tags.sortedBy { it.name.lowercase() }.map { TransactionTag(it.id, it.name, it.color) },
    accountName = accountName,
    categoryName = categoryName,
    categoryColor = categoryColor,
    runningBalance = runningBalance,
)

fun TransactionEntity.toDomain(
    tags: List<TransactionTag> = emptyList(),
    accountName: String? = null,
    categoryName: String? = null,
    categoryColor: String? = null,
    runningBalance: Long = 0L,
) = Transaction(
    id = id,
    accountId = accountId,
    accountName = accountName,
    categoryId = categoryId,
    categoryName = categoryName,
    categoryColor = categoryColor,
    amount = amount,
    occurredOn = occurredOn,
    payee = payee,
    notes = notes,
    transferId = transferId,
    feeTransferId = feeTransferId,
    automated = source == "subscription" || source == "interest",
    source = source,
    tags = tags,
    runningBalance = runningBalance,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun SubscriptionEntity.toDomain(
    accountName: String? = null,
    categoryName: String? = null,
    categoryColor: String? = null,
) = Subscription(
    id = id,
    accountId = accountId,
    accountName = accountName,
    categoryId = categoryId,
    categoryName = categoryName,
    categoryColor = categoryColor,
    amount = amount,
    payee = payee,
    notes = notes,
    startOn = startOn,
    dayOfMonth = dayOfMonth,
    nextRunOn = nextRunOn,
    lastRunOn = lastRunOn,
    enabled = enabled,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun InterestRuleEntity.toDomain(
    accountName: String? = null,
    accountCurrency: String = dev.gavenda.yuuka.domain.DEFAULT_CURRENCY,
    accountBalance: Long = 0L,
    categoryName: String? = null,
    categoryColor: String? = null,
) = InterestRule(
    id = id,
    accountId = accountId,
    accountName = accountName,
    accountCurrency = accountCurrency,
    accountBalance = accountBalance,
    categoryId = categoryId,
    categoryName = categoryName,
    categoryColor = categoryColor,
    annualRateBp = annualRateBp,
    frequency = runCatching { enumValueOf<InterestFrequency>(frequency) }.getOrDefault(InterestFrequency.monthly),
    withholdingTaxBp = withholdingTaxBp,
    balanceCap = balanceCap,
    startOn = startOn,
    dayOfMonth = dayOfMonth,
    nextRunOn = nextRunOn,
    lastRunOn = lastRunOn,
    enabled = enabled,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun CashbackRuleEntity.toDomain(
    accountName: String? = null,
    accountCurrency: String = dev.gavenda.yuuka.domain.DEFAULT_CURRENCY,
    categoryName: String? = null,
    categoryColor: String? = null,
    earnedThisMonth: Long = 0L,
) = CashbackRule(
    id = id,
    accountId = accountId,
    accountName = accountName,
    accountCurrency = accountCurrency,
    categoryId = categoryId,
    categoryName = categoryName,
    categoryColor = categoryColor,
    rateBp = rateBp,
    monthlyCap = monthlyCap,
    earnedThisMonth = earnedThisMonth,
    enabled = enabled,
    createdAt = createdAt,
    updatedAt = updatedAt,
)
