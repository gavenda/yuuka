package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.data.model.CategoryKind
import dev.gavenda.yuuka.data.model.Payee

data class CategoryGroup(val parent: Category, val children: List<Category>)

/**
 * Groups a flat list into pickable options: each parent followed by its own
 * children. Choosing a parent or a child are both single choices, which is
 * what keeps a transaction from carrying two categories at once. Mirrors
 * `ledger.ts`'s `groupForPicker`.
 */
fun groupForPicker(categories: List<Category>): List<CategoryGroup> {
    val parents = categories.filter { it.parentId == null && !it.archived }
    return parents.map { parent -> CategoryGroup(parent, categories.filter { it.parentId == parent.id && !it.archived }) }
}

/**
 * Filters [groups] by a search [query], matching case-insensitively on parent or child names.
 * When a parent matches, all of its children stay visible under it; when only children match,
 * the parent stays as the group header above those matching children.
 */
fun filterCategoryGroups(groups: List<CategoryGroup>, query: String): List<CategoryGroup> {
    val needle = query.trim()
    if (needle.isEmpty()) return groups
    return groups.mapNotNull { group ->
        val parentMatches = group.parent.name.contains(needle, ignoreCase = true)
        if (parentMatches) {
            group
        } else {
            val matchingChildren = group.children.filter { it.name.contains(needle, ignoreCase = true) }
            if (matchingChildren.isEmpty()) null else group.copy(children = matchingChildren)
        }
    }
}

/**
 * The top [limit] most-used active categories among [groups], derived from remembered [payees]
 * usage counts (tie-broken by most recent use). Scoped to [groups] so switching between Expense,
 * Income, and Transfer automatically surfaces relevant quick-pick categories for that mode.
 */
fun frequentCategoryIds(payees: List<Payee>, groups: List<CategoryGroup>, limit: Int = 5): List<String> {
    if (payees.isEmpty() || groups.isEmpty() || limit <= 0) return emptyList()
    val activeById = groups.flatMap { listOf(it.parent) + it.children }.associateBy { it.id }
    val counts = HashMap<String, Int>()
    val latest = HashMap<String, String>()
    for (payee in payees) {
        val id = payee.categoryId ?: continue
        if (id !in activeById) continue
        counts[id] = (counts[id] ?: 0) + payee.usedCount.coerceAtLeast(1)
        val prev = latest[id]
        if (prev == null || payee.lastUsedAt > prev) latest[id] = payee.lastUsedAt
    }
    return counts.keys
        .sortedWith(
            compareByDescending<String> { counts[it] ?: 0 }
                .thenByDescending { latest[it].orEmpty() }
                .thenBy { activeById[it]?.name.orEmpty().lowercase() },
        )
        .take(limit)
}

fun expenseCategories(categories: List<Category>) = categories.filter { it.kind == CategoryKind.expense }

fun incomeCategories(categories: List<Category>) = categories.filter { it.kind == CategoryKind.income }

fun transferCategories(categories: List<Category>) = categories.filter { it.kind == CategoryKind.transfer }
