package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.local.toDomain
import dev.gavenda.yuuka.data.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.roundToLong

/**
 * Pure Kotlin ledger engine that derives account balances, running balances, tag stats,
 * monthly [Summary], and 12-month [Trend] directly from normalized Room entities.
 *
 * All money arithmetic uses signed integer minor units (centavos) — never floats.
 */
object LedgerEngine {
    /** Current balance per account (`startingBalance + sum(transactions)`). */
    fun computeAccountBalances(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
    ): Map<String, Long> {
        val txnSumByAccount = HashMap<String, Long>(accounts.size)
        for (t in transactions) {
            txnSumByAccount[t.accountId] = (txnSumByAccount[t.accountId] ?: 0L) + t.amount
        }
        return accounts.associate { a -> a.id to (a.startingBalance + (txnSumByAccount[a.id] ?: 0L)) }
    }

    /** Chronological running balance per transaction ID within each account. */
    fun computeRunningBalances(
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
    ): Map<String, Long> {
        val startingByAccount = accounts.associate { it.id to it.startingBalance }
        val runningByTxnId = HashMap<String, Long>(transactions.size)
        transactions.groupBy { it.accountId }.forEach { (accountId, accTxns) ->
            var running = startingByAccount[accountId] ?: 0L
            val ordered = accTxns.sortedWith(
                compareBy<TransactionEntity> { it.occurredOn }
                    .thenBy { it.createdAt }
                    .thenBy { it.id },
            )
            for (t in ordered) {
                running += t.amount
                runningByTxnId[t.id] = running
            }
        }
        return runningByTxnId
    }

    /** `(transactionCount, signedTotal)` per tag ID. Transfers count once and sum by their outflow leg. */
    fun computeTagStats(
        tags: List<TagEntity>,
        transactions: List<TransactionEntity>,
        tagLinks: List<TransactionTagEntity>,
    ): Map<String, Pair<Int, Long>> {
        val txnById = transactions.associateBy { it.id }
        val linksByTag = tagLinks.groupBy { it.tagId }
        return tags.associate { tag ->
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
            tag.id to (count to total)
        }
    }

    private fun holdingsValue(
        trades: List<Trade>,
        secBySymbol: Map<String, SecurityEntity>,
        pricesBySymbol: Map<String, List<StockPriceEntity>>,
        onOrBefore: String? = null,
    ): Long {
        val filtered = if (onOrBefore != null) trades.filter { it.occurredOn.take(10) <= onOrBefore } else trades
        if (filtered.isEmpty()) return 0L

        val held = (positions(filtered) ?: emptyList()).filter { it.units > 0 }
        if (held.isEmpty()) return 0L

        var total = 0L
        for (pos in held) {
            val priceE4: Long? = if (onOrBefore != null) {
                pricesBySymbol[pos.symbol]
                    ?.lastOrNull { it.day <= onOrBefore }
                    ?.close
            } else {
                secBySymbol[pos.symbol]?.price
            }
            total += if (priceE4 != null) valueOf(pos.units, priceE4) else pos.costBasis
        }
        return total
    }

    /** Computes the monthly [Summary] from normalized Room entities. */
    fun computeSummary(
        month: String,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        transactions: List<TransactionEntity>,
        budgets: List<BudgetEntity>,
        incomePlans: List<IncomePlanEntity>,
        trades: List<TradeEntity>,
        securities: List<SecurityEntity>,
        prices: List<StockPriceEntity>,
        accountTypes: List<AccountTypeEntity> = emptyList(),
    ): Summary {
        val start = "$month-01"
        val end = "${addMonths(month, 1)}-01"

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

        val matchingBudgets = budgets.associateBy { it.categoryId }
        val matchingIncomePlan = incomePlans.firstOrNull()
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

        val holdings = holdingsValue(
            trades = trades.map { it.toDomain() },
            secBySymbol = securities.associateBy { it.symbol },
            pricesBySymbol = emptyMap(),
        )
        val balances = computeAccountBalances(accounts, transactions)
        val typeNameById = accountTypes.associate { it.id to it.name }
        val sortedAccounts = accounts
            .sortedWith(compareBy<AccountEntity> { it.archived }.thenBy { it.name.lowercase() })
            .map { it.toDomain(typeName = typeNameById[it.typeId], balance = balances[it.id] ?: it.startingBalance) }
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
        )
    }

    /** Computes the 12-month [Trend] ending at [month]. */
    fun computeTrend(
        month: String,
        count: Int,
        accounts: List<AccountEntity>,
        transactions: List<TransactionEntity>,
        trades: List<TradeEntity>,
        securities: List<SecurityEntity>,
        prices: List<StockPriceEntity>,
        todayUtc: String = utcToday().toString(),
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

        val domainTrades = trades.map { it.toDomain() }
        val secBySymbol = securities.associateBy { it.symbol }
        val pricesBySymbol = prices.groupBy { it.symbol }.mapValues { (_, list) -> list.sortedBy { it.day } }

        val months = (0 until count).map { idx ->
            val key = addMonths(first, idx.toLong())
            val monthEnd = "${addMonths(key, 1)}-01"
            val inc = incomeByMonth[key] ?: 0L
            val exp = expensesByMonth[key] ?: 0L
            val later = movementByMonth.entries.filter { it.key > key }.sumOf { it.value }
            val monthHoldings = if (monthEnd > todayUtc) {
                holdingsValue(domainTrades, secBySymbol, pricesBySymbol, onOrBefore = null)
            } else {
                val dayBefore = LocalDate.parse(monthEnd).minusDays(1).toString()
                holdingsValue(domainTrades, secBySymbol, pricesBySymbol, onOrBefore = dayBefore)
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
}
