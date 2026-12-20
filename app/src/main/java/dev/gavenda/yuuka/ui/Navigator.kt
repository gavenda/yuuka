package dev.gavenda.yuuka.ui

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

/**
 * Handles forward and back navigation over a single Navigation 3 back stack rooted at [startRoute].
 */
class Navigator(
    val backStack: NavBackStack<NavKey>,
    private val startRoute: NavKey = Route.Transactions,
) {
    val currentRoute: NavKey?
        get() = backStack.lastOrNull()

    fun navigate(route: NavKey) {
        when {
            // Returning explicitly to the start route resets history back to home so Back exits cleanly.
            route == startRoute -> {
                if (backStack.size > 1) backStack.subList(1, backStack.size).clear()
            }
            // Top-level route: pop a detail sitting directly on it, or move it to the top deduplicated.
            route in TOP_LEVEL_ROUTES -> {
                if (backStack.lastOrNull() !in TOP_LEVEL_ROUTES && backStack.dropLast(1).lastOrNull() == route) {
                    backStack.removeLastOrNull()
                    return
                }
                if (backStack.lastOrNull() == route) return
                val idx = backStack.indexOf(route)
                if (idx >= 0) {
                    backStack.removeAt(idx)
                    if (idx < backStack.size && backStack[idx] !in TOP_LEVEL_ROUTES) {
                        backStack.removeAt(idx)
                    }
                }
                backStack.add(route)
            }
            // Already on show.
            backStack.lastOrNull() == route -> Unit
            // A detail screen: replace any sibling detail so Back returns directly to its parent screen.
            else -> {
                if (backStack.isNotEmpty() && backStack.last() !in TOP_LEVEL_ROUTES) {
                    backStack.removeLastOrNull()
                }
                backStack.add(route)
            }
        }
    }

    fun goBack() {
        if (backStack.size > 1) backStack.removeLastOrNull()
    }
}
