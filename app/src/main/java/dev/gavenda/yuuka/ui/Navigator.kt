package dev.gavenda.yuuka.ui

import androidx.navigation3.runtime.NavKey

/**
 * Handles navigation events (forward and back) by updating the navigation state.
 */
class Navigator(val state: NavigationState) {
    fun navigate(route: NavKey) {
        val stack = state.backStacks[route]
        when {
            // The top-level route on show, picked again, goes back to its root: Settings from a screen
            // it opened is the way back to it.
            route == state.topLevelRoute -> {
                if (stack != null && stack.size > 1) stack.subList(1, stack.size).clear()
            }
            // Returning explicitly to the start route resets top-level history back to home so Back exits cleanly.
            route == state.startRoute && stack != null -> {
                if (state.topLevelBackStack.size > 1) {
                    state.topLevelBackStack.subList(1, state.topLevelBackStack.size).clear()
                }
                if (stack.size > 1) stack.subList(1, stack.size).clear()
            }
            // Another top-level route: move it to the top of visited history (deduplicated) while keeping its own stack.
            stack != null -> {
                state.topLevelBackStack.remove(route)
                state.topLevelBackStack.add(route)
            }
            // Already on show: with list and detail side by side, the row that opened it is still there to press.
            state.currentRoute == route -> Unit
            // A detail screen opened from the current top-level list: replace any sibling detail so switching
            // items in a two-pane list-detail layout never piles up duplicate NavKeys or extra Back presses.
            else -> {
                val currentStack = state.backStacks[state.topLevelRoute] ?: return
                if (currentStack.size > 1) currentStack.subList(1, currentStack.size).clear()
                currentStack.add(route)
            }
        }
    }

    fun goBack() {
        val currentStack = state.backStacks[state.topLevelRoute] ?: return
        when {
            currentStack.size > 1 -> currentStack.removeLastOrNull()
            state.topLevelBackStack.size > 1 -> state.topLevelBackStack.removeLastOrNull()
        }
    }
}
