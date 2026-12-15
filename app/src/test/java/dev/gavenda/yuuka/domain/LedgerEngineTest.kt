package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.model.BudgetMode
import dev.gavenda.yuuka.data.model.CategoryKind
import dev.gavenda.yuuka.data.model.IncomePlanMode
import org.junit.Assert.*
import org.junit.Test

class LedgerEngineTest {

    @Test
    fun `split and join occurrence preserve untimed vs timed rows`() {
        assertEquals("2026-11-15" to null, LedgerEngine.splitOccurrence("2026-11-15"))
        assertEquals("2026-11-15" to "14:30", LedgerEngine.splitOccurrence("2026-11-15T14:30"))
        assertEquals("2026-11-15", LedgerEngine.joinOccurrence("2026-11-15", null))
        assertEquals("2026-11-15T09:05", LedgerEngine.joinOccurrence("2026-11-15", "09:05"))
    }

    @Test
    fun `nextOccurrence clamps short months without losing anchor day`() {
        assertEquals("2026-02-28", LedgerEngine.nextOccurrence(31, "2026-01-31"))
        assertEquals("2026-03-31", LedgerEngine.nextOccurrence(31, "2026-02-28"))
        assertEquals("2028-02-29", LedgerEngine.nextOccurrence(31, "2028-01-31"))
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
    fun `recompute calculates account balances, running balances, and tag totals correctly`() {
        val types = listOf(AccountTypeEntity("atp_1", "Checking", 0, false, 0, "t", "t"))
        val accounts = listOf(
            AccountEntity("acc_1", "BPI", "atp_1", null, "PHP", null, false, null, false, 100_000, 0, false, "t", "t"),
            AccountEntity("acc_2", "Savings", "atp_1", null, "PHP", null, false, null, false, 50_000, 0, false, "t", "t"),
        )
        val cats = listOf(
            CategoryEntity("cat_exp", "Groceries", "expense", "#eb6834", 0, false, null, "t", "t", null),
            CategoryEntity("cat_tfr", "Cashflow", "transfer", "#4a3aa7", 0, false, null, "t", "t", null),
        )
        val tags = listOf(TagEntity("tag_1", "Weekly", "#2a78d6", 0, 0, "t", "t"))
        val txns = listOf(
            TransactionEntity("txn_1", "acc_1", null, "cat_exp", null, null, -25_000, "2026-11-02", "Market", "", null, null, "manual", false, 0, "2026-11-02T01:00:00Z", "t"),
            TransactionEntity("txn_2", "acc_1", null, "cat_tfr", null, null, -10_000, "2026-11-03", "BPI → Savings", "", "tfr_1", null, "manual", false, 0, "2026-11-03T01:00:00Z", "t"),
            TransactionEntity("txn_3", "acc_2", null, "cat_tfr", null, null, 10_000, "2026-11-03", "BPI → Savings", "", "tfr_1", null, "manual", false, 0, "2026-11-03T01:00:00Z", "t"),
        )
        // Tag applied to expense + both legs of transfer
        val links = listOf(
            TransactionTagEntity("txn_1", "tag_1"),
            TransactionTagEntity("txn_2", "tag_1"),
            TransactionTagEntity("txn_3", "tag_1"),
        )

        val derived = LedgerEngine.recompute(types, accounts, cats, tags, txns, links, emptyList(), emptyList(), emptyList(), emptyList())

        assertEquals(2, derived.accountTypes.first().accountCount)
        val bpi = derived.accounts.first { it.id == "acc_1" }
        val sav = derived.accounts.first { it.id == "acc_2" }
        assertEquals(65_000L, bpi.balance)
        assertEquals(60_000L, sav.balance)

        val t1 = derived.transactions.first { it.id == "txn_1" }
        val t2 = derived.transactions.first { it.id == "txn_2" }
        assertEquals(75_000L, t1.runningBalance)
        assertEquals(65_000L, t2.runningBalance)

        // Tag counts transfer once (2 transactions total) and sums outflow leg only (-25_000 + -10_000 = -35_000)
        val tag = derived.tags.first()
        assertEquals(2, tag.transactionCount)
        assertEquals(-35_000L, tag.total)
    }

    @Test
    fun `computeSummary rolls up subcategories, excludes transfers and buy legs, computes percent budgets and holdings`() {
        val settings = SettingsEntity(0, "PHP", BudgetMode.fixed.name, null, "t", "t")
        val accounts = listOf(
            AccountEntity("acc_1", "BPI", "atp_1", "Checking", "PHP", null, false, null, false, 100_000, 140_000, false, "t", "t"),
        )
        val cats = listOf(
            CategoryEntity("cat_gro", "Groceries", "expense", "#eb6834", 0, false, null, "t", "t", null),
            CategoryEntity("cat_mkt", "Market", "expense", "#eb6834", 0, false, "cat_gro", "t", "t", null),
            CategoryEntity("cat_sal", "Salary", "income", "#2a78d6", 0, false, null, "t", "t", null),
            CategoryEntity("cat_inv", "Investments", "transfer", "#2a78d6", 1, false, null, "t", "t", "investments"),
        )
        val txns = listOf(
            TransactionEntity("txn_inc", "acc_1", "BPI", "cat_sal", "Salary", "#2a78d6", 100_000, "2026-11-01", "Employer", "", null, null, "manual", false, 200_000, "t", "t"),
            TransactionEntity("txn_sub", "acc_1", "BPI", "cat_mkt", "Market", "#eb6834", -10_000, "2026-11-02", "Corner", "", null, null, "manual", false, 190_000, "t", "t"),
            TransactionEntity("txn_buy", "acc_1", "BPI", "cat_inv", "Investments", "#2a78d6", -50_000, "2026-11-03", "TEL", "Buy 10 TEL", null, null, "manual", false, 140_000, "t", "t"),
        )
        val trades = listOf(
            TradeEntity("trd_1", "acc_1", "BPI", "TEL", "PLDT", "buy", "2026-11-03", 100_000, 50_000, null, 0, -50_000, "txn_buy", "t", "t"),
        )
        val securities = listOf(
            SecurityEntity("TEL", "PLDT", 60_000, 0, "2026-11-03", null, "stock", null, null, null, "PHP", null),
        )
        val budgets = listOf(
            BudgetEntity("bdg_1", "cat_gro", null, 0L, 2500, "t", "t"), // 25% of plannedIncome
        )
        val plans = listOf(
            IncomePlanEntity("inc_1", null, 100_000, IncomePlanMode.fixed.name, null, "t", "t"),
        )

        val summary = LedgerEngine.computeSummary(
            month = "2026-11",
            settings = settings,
            accounts = accounts,
            categories = cats,
            transactions = txns,
            budgets = budgets,
            incomePlans = plans,
            trades = trades,
            securities = securities,
            prices = emptyList(),
        )

        assertEquals(100_000L, summary.income)
        assertEquals(10_000L, summary.expenses) // trade buy leg excluded
        assertEquals(90_000L, summary.net)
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
