package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.model.IncomePlanMode
import org.junit.Assert.*
import org.junit.Test

class LedgerEngineTest {

    @Test
    fun `nextOccurrence clamps short months without losing anchor day`() {
        assertEquals("2026-02-28", nextOccurrence(31, "2026-01-31"))
        assertEquals("2026-03-31", nextOccurrence(31, "2026-02-28"))
        assertEquals("2028-02-29", nextOccurrence(31, "2028-01-31"))
    }

    @Test
    fun `stableId matches deterministic SHA-256 prefix format`() {
        val id1 = Ids.stable(Ids.TRANSACTION, "sub_123", "2026-11-01")
        val id2 = Ids.stable(Ids.TRANSACTION, "sub_123", "2026-11-01")
        val id3 = Ids.stable(Ids.TRANSACTION, "sub_123", "2026-12-01")
        assertEquals(id1, id2)
        assertNotEquals(id1, id3)
        assertTrue(id1.startsWith("txn_"))
        assertEquals(28, id1.length)
    }

    @Test
    fun `derived helpers calculate account balances, running balances, and tag totals correctly`() {
        val accounts = listOf(
            AccountEntity("acc_1", "BPI", "atp_1", "PHP", null, false, null, false, 100_000, false, "t", "t"),
            AccountEntity("acc_2", "Savings", "atp_1", "PHP", null, false, null, false, 50_000, false, "t", "t"),
        )
        val txns = listOf(
            TransactionEntity("txn_1", "acc_1", "cat_exp", -25_000, "2026-11-02", "Market", "", null, null, "manual", "2026-11-02T01:00:00Z", "t"),
            TransactionEntity("txn_2", "acc_1", "cat_tfr", -10_000, "2026-11-03", "BPI → Savings", "", "tfr_1", null, "manual", "2026-11-03T01:00:00Z", "t"),
            TransactionEntity("txn_3", "acc_2", "cat_tfr", 10_000, "2026-11-03", "BPI → Savings", "", "tfr_1", null, "manual", "2026-11-03T01:00:00Z", "t"),
        )
        // Tag applied to expense + both legs of transfer
        val links = listOf(
            TransactionTagEntity("txn_1", "tag_1"),
            TransactionTagEntity("txn_2", "tag_1"),
            TransactionTagEntity("txn_3", "tag_1"),
        )

        val balances = LedgerEngine.computeAccountBalances(accounts, txns)
        assertEquals(65_000L, balances["acc_1"])
        assertEquals(60_000L, balances["acc_2"])

        val running = LedgerEngine.computeRunningBalances(accounts, txns)
        assertEquals(75_000L, running["txn_1"])
        assertEquals(65_000L, running["txn_2"])

        // Tag counts transfer once (2 transactions total) and sums outflow leg only (-25_000 + -10_000 = -35_000)
        val tags = listOf(TagEntity("tag_1", "Weekly", "#2a78d6", "t", "t"))
        val stats = LedgerEngine.computeTagStats(tags, txns, links)["tag_1"]!!
        assertEquals(2, stats.first)
        assertEquals(-35_000L, stats.second)
    }

    @Test
    fun `computeSummary rolls up subcategories, excludes transfers and buy legs, computes percent budgets and holdings`() {
        val types = listOf(AccountTypeEntity("atp_1", "Checking", 0, false, "t", "t"))
        val accounts = listOf(
            AccountEntity("acc_1", "BPI", "atp_1", "PHP", null, false, null, false, 100_000, false, "t", "t"),
        )
        val cats = listOf(
            CategoryEntity("cat_gro", "Groceries", "expense", "#eb6834", 0, false, null, "t", "t", null),
            CategoryEntity("cat_mkt", "Market", "expense", "#eb6834", 0, false, "cat_gro", "t", "t", null),
            CategoryEntity("cat_sal", "Salary", "income", "#2a78d6", 0, false, null, "t", "t", null),
            CategoryEntity("cat_inv", "Investments", "transfer", "#2a78d6", 1, false, null, "t", "t", "investments"),
        )
        val txns = listOf(
            TransactionEntity("txn_inc", "acc_1", "cat_sal", 100_000, "2026-11-01", "Employer", "", null, null, "manual", "t", "t"),
            TransactionEntity("txn_sub", "acc_1", "cat_mkt", -10_000, "2026-11-02", "Corner", "", null, null, "manual", "t", "t"),
            TransactionEntity("txn_buy", "acc_1", "cat_inv", -50_000, "2026-11-03", "TEL", "Buy 10 TEL", null, null, "manual", "t", "t"),
        )
        val trades = listOf(
            TradeEntity("trd_1", "acc_1", "TEL", "buy", "2026-11-03", 100_000, 50_000, null, 0, "txn_buy", "t", "t"),
        )
        val securities = listOf(
            SecurityEntity("TEL", "PLDT", 60_000, 0, "2026-11-03", null, "stock", null, null, null, "PHP", null),
        )
        val budgets = listOf(
            BudgetEntity("bdg_1", "cat_gro", 0L, 2500, "t", "t"), // 25% of plannedIncome
        )
        val plans = listOf(
            IncomePlanEntity("inc_1", 100_000, IncomePlanMode.fixed.name, null, "t", "t"),
        )

        val summary = LedgerEngine.computeSummary(
            month = "2026-11",
            accounts = accounts,
            categories = cats,
            transactions = txns,
            budgets = budgets,
            incomePlans = plans,
            trades = trades,
            securities = securities,
            prices = emptyList(),
            accountTypes = types,
        )

        assertEquals(100_000L, summary.income)
        assertEquals(10_000L, summary.expenses) // trade buy leg excluded
        assertEquals(90_000L, summary.net)
        // Account balance: 100_000 + 100_000 - 10_000 - 50_000 = 140_000
        assertEquals(140_000L, summary.accounts.first().balance)
        assertEquals("Checking", summary.accounts.first().typeName)
        // Holdings: 10 shares (100_000 units_e4) * 6.00 (60_000 price_e4) = 6_000 centavos (valueOf(100_000, 60_000) = 6000)
        assertEquals(140_000L + 6_000L, summary.netWorth)

        val groceries = summary.categories.first { it.categoryId == "cat_gro" }
        assertEquals(25_000L, groceries.planned)
        assertEquals(25.0, groceries.plannedPercent!!, 0.001)
        assertEquals(10_000L, groceries.actual)
        assertEquals(15_000L, groceries.remaining)
        assertEquals(1, groceries.children.size)
        assertEquals(10_000L, groceries.children.first().actual)
    }
}
