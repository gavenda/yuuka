package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Pure Kotlin ledger engine that computes every derived figure locally from Room:
 * account balances, running balances, tag totals, account type counts, monthly
 * [Summary], 12-month [Trend], subscription dates, and first-time provisioning.
 *
 * All money arithmetic uses signed integer minor units (centavos) — never floats.
 */
object LedgerEngine {
    /** Splits `YYYY-MM-DDTHH:MM` into date and optional `HH:MM`. */
    fun splitOccurrence(value: String): Pair<String, String?> {
        val date = value.take(10)
        val time = if (value.length >= 16 && value[10] == 'T') value.substring(11, 16) else null
        return date to time
    }

    /** Rejoins `YYYY-MM-DD` and optional `HH:MM` into the wire `occurredOn` string. */
    fun joinOccurrence(date: String, time: String?): String =
        if (!time.isNullOrBlank()) "${date}T$time" else date

    /** The date [day] falls on in [month] (`YYYY-MM`), clamped to the month's last day. */
    fun dateInMonth(month: String, day: Int): String {
        val ym = YearMonth.parse(month)
        val clamped = min(day, ym.lengthOfMonth())
        return "%04d-%02d-%02d".format(ym.year, ym.monthValue, clamped)
    }

    /** The occurrence of a monthly schedule anchored on [day] that follows [after]'s month. */
    fun nextOccurrence(day: Int, after: String): String =
        dateInMonth(addMonths(after.take(7), 1), day)

    /** The first occurrence of a monthly schedule anchored on [day] that is [from] or later. */
    fun firstOccurrenceOnOrAfter(day: Int, from: String): String {
        val thisMonth = dateInMonth(from.take(7), day)
        return if (thisMonth >= from) thisMonth else dateInMonth(addMonths(from.take(7), 1), day)
    }

    fun budgetMonthKey(budgetMode: String, month: String): String? =
        if (budgetMode == BudgetMode.monthly.name) month else null

    /**
     * Recomputes every denormalized & derived field across accounts, account types,
     * tags, transactions (including running balances), payees, subscriptions, and trades.
     */
    data class DerivedLedger(
        val accountTypes: List<AccountTypeEntity>,
        val accounts: List<AccountEntity>,
        val tags: List<TagEntity>,
        val transactions: List<TransactionEntity>,
        val payees: List<PayeeEntity>,
        val subscriptions: List<SubscriptionEntity>,
        val trades: List<TradeEntity>,
    )

    fun recompute(
        accountTypes: List<AccountTypeEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        tags: List<TagEntity>,
        transactions: List<TransactionEntity>,
        tagLinks: List<TransactionTagEntity>,
        payees: List<PayeeEntity>,
        subscriptions: List<SubscriptionEntity>,
        trades: List<TradeEntity>,
        securities: List<SecurityEntity>,
    ): DerivedLedger {
        val typeById = accountTypes.associateBy { it.id }
        val catById = categories.associateBy { it.id }
        val secBySymbol = securities.associateBy { it.symbol }

        val countsByType = accounts.groupingBy { it.typeId }.eachCount()
        val updatedTypes = accountTypes.map { t ->
            t.copy(accountCount = countsByType[t.id] ?: 0)
        }

        val txnSumByAccount = mutableMapOf<String, Long>()
        transactions.forEach { t ->
            txnSumByAccount[t.accountId] = (txnSumByAccount[t.accountId] ?: 0L) + t.amount
        }

        val updatedAccounts = accounts.map { a ->
            a.copy(
                typeName = typeById[a.typeId]?.name,
                balance = a.startingBalance + (txnSumByAccount[a.id] ?: 0L),
            )
        }
        val accById = updatedAccounts.associateBy { it.id }

        // Compute running balance per account in chronological order:
        // (occurredOn date ASC, occurredTime NULL first then ASC, createdAt ASC, id ASC).
        val runningByTxnId = mutableMapOf<String, Long>()
        transactions.groupBy { it.accountId }.forEach { (accountId, accTxns) ->
            var running = accById[accountId]?.startingBalance ?: 0L
            val ordered = accTxns.sortedWith(
                compareBy<TransactionEntity> { it.occurredOn.take(10) }
                    .thenBy { splitOccurrence(it.occurredOn).second ?: "" }
                    .thenBy { it.createdAt }
                    .thenBy { it.id },
            )
            for (t in ordered) {
                running += t.amount
                runningByTxnId[t.id] = running
            }
        }

        val updatedTransactions = transactions.map { t ->
            val acc = accById[t.accountId]
            val cat = t.categoryId?.let { catById[it] }
            t.copy(
                accountName = acc?.name,
                categoryName = cat?.name,
                categoryColor = cat?.color,
                runningBalance = runningByTxnId[t.id] ?: t.runningBalance,
            )
        }

        // Tag stats: transfers count once (not per leg) and sum by their outflow leg.
        val txnById = updatedTransactions.associateBy { it.id }
        val linksByTag = tagLinks.groupBy { it.tagId }
        val updatedTags = tags.map { tag ->
            val links = linksByTag[tag.id].orEmpty()
            val seenTransfers = hashSetOf<String>()
            var count = 0
            var total = 0L
            for (link in links) {
                val txn = txnById[link.transactionId] ?: continue
                if (txn.transferId != null) {
                    if (seenTransfers.add(txn.transferId)) count++
                    if (txn.amount < 0) total += txn.amount
                } else {
                    count++
                    total += txn.amount
                }
            }
            tag.copy(transactionCount = count, total = total)
        }

        val updatedPayees = payees.map { p ->
            val acc = p.accountId?.let { accById[it] }
            val toAcc = p.toAccountId?.let { accById[it] }
            val cat = p.categoryId?.let { catById[it] }
            p.copy(
                accountName = acc?.name,
                toAccountName = toAcc?.name,
                categoryName = cat?.name,
                categoryColor = cat?.color,
            )
        }

        val updatedSubscriptions = subscriptions.map { s ->
            val acc = accById[s.accountId]
            val cat = s.categoryId?.let { catById[it] }
            s.copy(
                accountName = acc?.name,
                categoryName = cat?.name,
                categoryColor = cat?.color,
            )
        }

        val updatedTrades = trades.map { tr ->
            tr.copy(
                accountName = accById[tr.accountId]?.name,
                name = secBySymbol[tr.symbol]?.name ?: tr.name,
            )
        }

        return DerivedLedger(
            accountTypes = updatedTypes,
            accounts = updatedAccounts,
            tags = updatedTags,
            transactions = updatedTransactions,
            payees = updatedPayees,
            subscriptions = updatedSubscriptions,
            trades = updatedTrades,
        )
    }

    /**
     * What a user's holdings are worth at latest close (when [onOrBefore] is null)
     * or at the close on or before [onOrBefore] (`YYYY-MM-DD`). Mirrors `holdingsValue`
     * in `server/investments.ts`.
     */
    fun holdingsValue(
        trades: List<TradeEntity>,
        securities: List<SecurityEntity>,
        prices: List<StockPriceEntity>,
        onOrBefore: String? = null,
    ): Long {
        val filtered = if (onOrBefore != null) {
            trades.filter { it.occurredOn.take(10) <= onOrBefore }
        } else {
            trades
        }
        if (filtered.isEmpty()) return 0L

        val held = (positions(filtered.map { it.toDomain() }) ?: emptyList()).filter { it.units > 0 }
        if (held.isEmpty()) return 0L

        val secBySymbol = securities.associateBy { it.symbol }
        val pricesBySymbol = if (onOrBefore != null) prices.groupBy { it.symbol } else emptyMap()

        var total = 0L
        for (pos in held) {
            val priceE4: Long? = if (onOrBefore != null) {
                pricesBySymbol[pos.symbol]
                    ?.filter { it.day <= onOrBefore }
                    ?.maxByOrNull { it.day }
                    ?.close
            } else {
                secBySymbol[pos.symbol]?.price
            }
            total += if (priceE4 != null) valueOf(pos.units, priceE4) else pos.costBasis
        }
        return total
    }

    /**
     * Exact port of `GET /api/summary?month=YYYY-MM`.
     */
    fun computeSummary(
        month: String,
        settings: SettingsEntity?,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        transactions: List<TransactionEntity>,
        budgets: List<BudgetEntity>,
        incomePlans: List<IncomePlanEntity>,
        trades: List<TradeEntity>,
        securities: List<SecurityEntity>,
        prices: List<StockPriceEntity>,
    ): Summary {
        val start = "$month-01"
        val end = "${addMonths(month, 1)}-01"
        val budgetMonth = budgetMonthKey(settings?.budgetMode ?: BudgetMode.fixed.name, month)

        val nonDividendTradeTxnIds = trades
            .filter { it.kind != TradeKinds.DIVIDEND }
            .mapTo(hashSetOf()) { it.transactionId }

        val monthTxns = transactions.filter {
            val day = it.occurredOn.take(10)
            day >= start && day < end
        }

        val activeCategories = categories
            .filter { !it.archived }
            .sortedWith(compareBy<CategoryEntity> { it.kind }.thenBy { it.sortOrder }.thenBy { it.name.lowercase() })
        val activeCatById = activeCategories.associateBy { it.id }

        var income = 0L
        var expenses = 0L
        var roundUps = 0L
        val dailyMap = sortedMapOf<String, Long>()
        // Case-insensitive payee aggregation preserving first/highest seen spelling
        data class PayeeAgg(var name: String, var spent: Long, var count: Int)
        val payeeMap = mutableMapOf<String, PayeeAgg>()
        val signedByCategory = mutableMapOf<String, Long>()

        for (t in monthTxns) {
            val isTransfer = t.transferId != null
            val isTradeCash = t.id in nonDividendTradeTxnIds
            val day = t.occurredOn.take(10)

            if (!isTransfer && !isTradeCash) {
                if (t.amount > 0) {
                    income += t.amount
                } else {
                    val spent = -t.amount
                    expenses += spent
                    dailyMap[day] = (dailyMap[day] ?: 0L) + spent
                    if (t.payee.isNotEmpty()) {
                        val key = t.payee.lowercase()
                        val agg = payeeMap[key]
                        if (agg == null) {
                            payeeMap[key] = PayeeAgg(t.payee, spent, 1)
                        } else {
                            agg.spent += spent
                            agg.count += 1
                        }
                    }
                }
            }

            if (t.source == "round_up" && t.amount < 0) {
                roundUps += -t.amount
            }

            val cat = t.categoryId?.let { activeCatById[it] }
            if (cat != null && (cat.kind == CategoryKind.transfer.name) == isTransfer) {
                val delta = if (cat.kind == CategoryKind.transfer.name) {
                    if (t.amount < 0) -t.amount else 0L
                } else {
                    t.amount
                }
                signedByCategory[cat.id] = (signedByCategory[cat.id] ?: 0L) + delta
            }
        }

        val matchingBudgets = budgets.filter { it.month == budgetMonth }.associateBy { it.categoryId }
        val matchingIncomePlan = incomePlans.firstOrNull { it.month == budgetMonth }
        val plannedIncome = matchingIncomePlan?.amount ?: 0L
        val plannedIncomeMode = runCatching { IncomePlanMode.valueOf(matchingIncomePlan?.mode ?: "fixed") }
            .getOrDefault(IncomePlanMode.fixed)

        fun plannedFor(categoryId: String): Pair<Long, Double?> {
            val row = matchingBudgets[categoryId] ?: return 0L to null
            val bp = row.percentBp ?: return row.amount to null
            val planned = ((plannedIncome.toDouble() * bp) / 10_000.0).roundToLong()
            return planned to (bp / 100.0)
        }

        fun ownActual(cat: CategoryEntity): Long {
            val signed = signedByCategory[cat.id] ?: 0L
            return when (cat.kind) {
                CategoryKind.transfer.name -> signed
                CategoryKind.expense.name -> -signed
                else -> signed
            }
        }

        val parents = activeCategories.filter { it.parentId == null }
        val childrenByParent = activeCategories.filter { it.parentId != null }.groupBy { it.parentId!! }

        val breakdown = parents.map { parent ->
            val children = childrenByParent[parent.id].orEmpty().map { child ->
                SubcategoryBreakdown(
                    categoryId = child.id,
                    name = child.name,
                    color = child.color,
                    actual = ownActual(child),
                )
            }.sortedByDescending { it.actual }

            val actual = ownActual(parent) + children.sumOf { it.actual }
            val (planned, plannedPercent) = plannedFor(parent.id)
            CategoryBreakdown(
                categoryId = parent.id,
                name = parent.name,
                kind = enumValueOf(parent.kind),
                color = parent.color,
                planned = planned,
                plannedPercent = plannedPercent,
                actual = actual,
                remaining = planned - actual,
                children = children,
            )
        }

        val holdings = holdingsValue(trades, securities, prices)
        val sortedAccounts = accounts
            .sortedWith(compareBy<AccountEntity> { it.archived }.thenBy { it.name.lowercase() })
            .map { it.toDomain() }
        val netWorth = sortedAccounts.sumOf { it.balance } + holdings
        val cashflow = breakdown.filter { it.kind == CategoryKind.transfer }.sumOf { it.actual }
        val totalBudgeted = breakdown.filter { it.kind == CategoryKind.expense }.sumOf { it.planned }

        val topPayees = payeeMap.values
            .sortedWith(compareByDescending<PayeeAgg> { it.spent }.thenBy { it.name.lowercase() })
            .take(5)
            .map { PayeeSpend(it.name, it.spent, it.count) }

        return Summary(
            month = month,
            income = income,
            expenses = expenses,
            net = income - expenses,
            plannedIncome = plannedIncome,
            plannedIncomeMode = plannedIncomeMode,
            plannedIncomeGrossAmount = matchingIncomePlan?.grossAmount,
            netWorth = netWorth,
            cashflow = cashflow,
            totalBudgeted = totalBudgeted,
            accounts = sortedAccounts,
            categories = breakdown,
            dailySpend = dailyMap.entries.map { (date, amt) -> DailySpend(date, amt) },
            topPayees = topPayees,
            roundUps = roundUps,
            generatedAt = Instant.now().toString(),
            cached = false,
        )
    }

    /**
     * Exact port of `GET /api/trend?month=YYYY-MM&months=12`.
     */
    fun computeTrend(
        month: String,
        count: Int,
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        trades: List<TradeEntity>,
        securities: List<SecurityEntity>,
        prices: List<StockPriceEntity>,
        todayUtc: String = Instant.now().atZone(ZoneOffset.UTC).toLocalDate().toString(),
    ): Trend {
        val first = addMonths(month, -(count - 1L))
        val start = "$first-01"
        val end = "${addMonths(month, 1)}-01"

        val nonDividendTradeTxnIds = trades
            .filter { it.kind != TradeKinds.DIVIDEND }
            .mapTo(hashSetOf()) { it.transactionId }

        val incomeByMonth = mutableMapOf<String, Long>()
        val expensesByMonth = mutableMapOf<String, Long>()
        val movementByMonth = mutableMapOf<String, Long>()
        var totalCashNow = accounts.sumOf { it.startingBalance }

        for (t in transactions) {
            totalCashNow += t.amount
            val day = t.occurredOn.take(10)
            val m = day.take(7)
            if (day >= start) {
                movementByMonth[m] = (movementByMonth[m] ?: 0L) + t.amount
                if (day < end && t.transferId == null && t.id !in nonDividendTradeTxnIds) {
                    if (t.amount > 0) {
                        incomeByMonth[m] = (incomeByMonth[m] ?: 0L) + t.amount
                    } else {
                        expensesByMonth[m] = (expensesByMonth[m] ?: 0L) + (-t.amount)
                    }
                }
            }
        }

        val months = (0 until count).map { idx ->
            val key = addMonths(first, idx.toLong())
            val monthEnd = "${addMonths(key, 1)}-01"
            val inc = incomeByMonth[key] ?: 0L
            val exp = expensesByMonth[key] ?: 0L
            val later = movementByMonth.entries.filter { it.key > key }.sumOf { it.value }
            val monthHoldings = if (monthEnd > todayUtc) {
                holdingsValue(trades, securities, prices, onOrBefore = null)
            } else {
                val dayBefore = LocalDate.parse(monthEnd).minusDays(1).toString()
                holdingsValue(trades, securities, prices, onOrBefore = dayBefore)
            }
            TrendMonth(
                month = key,
                income = inc,
                expenses = exp,
                net = inc - exp,
                netWorth = totalCashNow - later + monthHoldings,
            )
        }
        return Trend(month = month, months = months)
    }

    /** Default initial data provisioned on first sign-in for a brand-new user. */
    data class DefaultProvision(
        val settings: SettingsEntity,
        val accountTypes: List<AccountTypeEntity>,
        val categories: List<CategoryEntity>,
    )

    fun defaultProvision(uid: String, now: String = Instant.now().toString()): DefaultProvision {
        val settings = SettingsEntity(
            id = 0,
            displayCurrency = DEFAULT_CURRENCY,
            budgetMode = BudgetMode.fixed.name,
            defaultAccountId = null,
            createdAt = now,
            updatedAt = now,
        )

        val defaultTypeNames = listOf("Checking", "Savings", "Cash", "Credit Card", "Investment", "Loan")
        val types = defaultTypeNames.mapIndexed { idx, name ->
            AccountTypeEntity(
                id = Ids.stable(Ids.ACCOUNT_TYPE, uid, name),
                name = name,
                sortOrder = idx,
                archived = false,
                accountCount = 0,
                createdAt = now,
                updatedAt = now,
            )
        }

        data class CatDef(
            val name: String,
            val kind: CategoryKind,
            val color: String,
            val sortOrder: Int,
            val children: List<String> = emptyList(),
            val system: String? = null,
        )

        val defs = listOf(
            CatDef("Rent", CategoryKind.expense, "#2a78d6", 0),
            CatDef("Groceries", CategoryKind.expense, "#eb6834", 1, listOf("Supermarket", "Market")),
            CatDef("Utilities", CategoryKind.expense, "#1baf7a", 2, listOf("Electricity", "Water", "Internet")),
            CatDef("Transport", CategoryKind.expense, "#eda100", 3, listOf("Fuel", "Fares")),
            CatDef("Dining Out", CategoryKind.expense, "#e87ba4", 4),
            CatDef("Health", CategoryKind.expense, "#008300", 5),
            CatDef("Entertainment", CategoryKind.expense, "#4a3aa7", 6),
            CatDef("Miscellaneous", CategoryKind.expense, "#e34948", 7),
            CatDef("Salary", CategoryKind.income, "#2a78d6", 0),
            CatDef("Interest", CategoryKind.income, "#eb6834", 1),
            CatDef("Investments", CategoryKind.income, "#008300", 2, system = SystemCategories.INVESTMENT_INCOME),
            CatDef("Cashflow", CategoryKind.transfer, "#4a3aa7", 0, listOf("Savings", "Debt Repayment")),
            CatDef("Investments", CategoryKind.transfer, "#2a78d6", 1, system = SystemCategories.INVESTMENTS),
        )

        val categories = mutableListOf<CategoryEntity>()
        for (def in defs) {
            val parentId = Ids.stable(Ids.CATEGORY, uid, def.kind.name, def.name)
            categories += CategoryEntity(
                id = parentId,
                name = def.name,
                kind = def.kind.name,
                color = def.color,
                sortOrder = def.sortOrder,
                archived = false,
                parentId = null,
                createdAt = now,
                updatedAt = now,
                system = def.system,
            )
            def.children.forEachIndexed { childIdx, childName ->
                categories += CategoryEntity(
                    id = Ids.stable(Ids.CATEGORY, uid, def.kind.name, def.name, childName),
                    name = childName,
                    kind = def.kind.name,
                    color = def.color,
                    sortOrder = childIdx,
                    archived = false,
                    parentId = parentId,
                    createdAt = now,
                    updatedAt = now,
                    system = null,
                )
            }
        }

        return DefaultProvision(settings, types, categories)
    }
}
