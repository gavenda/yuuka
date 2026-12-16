package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.data.model.CategoryKind
import dev.gavenda.yuuka.data.model.Payee
import dev.gavenda.yuuka.data.model.PayeeKind
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryPickerTest {
    private val food = Category(id = "food", name = "Food & Dining", kind = CategoryKind.expense, color = "#C25E5E", archived = false)
    private val coffee = Category(id = "coffee", name = "Coffee", kind = CategoryKind.expense, color = "#D97B48", parentId = "food", archived = false)
    private val groceries = Category(id = "groceries", name = "Groceries", kind = CategoryKind.expense, color = "#C25E5E", parentId = "food", archived = false)
    private val transport = Category(id = "transport", name = "Transport", kind = CategoryKind.expense, color = "#4E5D8C", archived = false)
    private val grab = Category(id = "grab", name = "Ride-hailing", kind = CategoryKind.expense, color = "#4E5D8C", parentId = "transport", archived = false)
    private val salary = Category(id = "salary", name = "Salary", kind = CategoryKind.income, color = "#4A7C59", archived = false)
    private val archived = Category(id = "old", name = "Old", kind = CategoryKind.expense, color = "#888888", archived = true)

    private val all = listOf(food, coffee, groceries, transport, grab, salary, archived)

    @Test
    fun filterCategoryGroupsMatchesParentOrChildren() {
        val groups = groupForPicker(expenseCategories(all))

        // Parent match keeps all its children
        val byParent = filterCategoryGroups(groups, "food")
        assertEquals(1, byParent.size)
        assertEquals("food", byParent[0].parent.id)
        assertEquals(listOf("coffee", "groceries"), byParent[0].children.map { it.id })

        // Child-only match keeps parent header + matching child only
        val byChild = filterCategoryGroups(groups, "ride")
        assertEquals(1, byChild.size)
        assertEquals("transport", byChild[0].parent.id)
        assertEquals(listOf("grab"), byChild[0].children.map { it.id })

        // Non-match returns empty
        assertEquals(emptyList<CategoryGroup>(), filterCategoryGroups(groups, "zzzz"))
    }

    @Test
    fun frequentCategoryIdsRanksActiveModeCategoriesByUsageThenRecency() {
        val payees = listOf(
            Payee(id = "p1", payee = "Starbucks", kind = PayeeKind.expense, categoryId = "coffee", usedCount = 4, lastUsedAt = "2026-12-10T00:00:00Z"),
            Payee(id = "p2", payee = "Cafe", kind = PayeeKind.expense, categoryId = "coffee", usedCount = 3, lastUsedAt = "2026-12-12T00:00:00Z"),
            Payee(id = "p3", payee = "Supermarket", kind = PayeeKind.expense, categoryId = "groceries", usedCount = 5, lastUsedAt = "2026-12-15T00:00:00Z"),
            Payee(id = "p4", payee = "Grab", kind = PayeeKind.expense, categoryId = "grab", usedCount = 5, lastUsedAt = "2026-12-11T00:00:00Z"),
            // Wrong kind (income) and archived must be excluded for expense groups
            Payee(id = "p5", payee = "Employer", kind = PayeeKind.income, categoryId = "salary", usedCount = 20, lastUsedAt = "2026-12-15T00:00:00Z"),
            Payee(id = "p6", payee = "Legacy", kind = PayeeKind.expense, categoryId = "old", usedCount = 99, lastUsedAt = "2026-12-15T00:00:00Z"),
        )

        val expenseGroups = groupForPicker(expenseCategories(all))
        // coffee = 7, groceries = 5 (newer), grab = 5 (older)
        assertEquals(listOf("coffee", "groceries", "grab"), frequentCategoryIds(payees, expenseGroups))

        val incomeGroups = groupForPicker(incomeCategories(all))
        assertEquals(listOf("salary"), frequentCategoryIds(payees, incomeGroups))
    }
}
