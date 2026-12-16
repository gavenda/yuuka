package dev.gavenda.yuuka.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator

/**
 * Create a navigation state that persists config changes and process death.
 */
@Composable
fun rememberNavigationState(
    startRoute: NavKey,
    topLevelRoutes: Set<NavKey>,
): NavigationState {
    val topLevelBackStack = rememberNavBackStack(startRoute)
    val backStacks = topLevelRoutes.associateWith { key -> rememberNavBackStack(key) }

    return remember(startRoute, topLevelRoutes, topLevelBackStack, backStacks) {
        NavigationState(
            startRoute = startRoute,
            topLevelBackStack = topLevelBackStack,
            backStacks = backStacks,
        )
    }
}

/**
 * State holder for navigation state: a back stack for each top-level route (so each keeps its own
 * detail history while another is on show) plus [topLevelBackStack], which records the order top-level
 * routes were visited so Back returns to the previous screen before finally reaching [startRoute].
 *
 * @param startRoute the start route. The user exits the app through this route.
 * @param topLevelBackStack visited top-level routes in order, always rooted at [startRoute]
 * @param backStacks the back stacks for each top-level route
 */
class NavigationState(
    val startRoute: NavKey,
    val topLevelBackStack: NavBackStack<NavKey>,
    val backStacks: Map<NavKey, NavBackStack<NavKey>>,
) {
    /** The active top-level route. */
    val topLevelRoute: NavKey
        get() = topLevelBackStack.lastOrNull() ?: startRoute

    /** Visited top-level stacks in order, rooted at [startRoute] so predictive back previews the true previous screen. */
    val stacksInUse: List<NavKey>
        get() = if (topLevelBackStack.isEmpty()) listOf(startRoute) else topLevelBackStack.toList()

    /** The screen on show: the top of the current top-level route's stack. */
    val currentRoute: NavKey?
        get() = backStacks[topLevelRoute]?.lastOrNull()
}

/**
 * Convert [NavigationState] into the entries [androidx.navigation3.ui.NavDisplay] shows. Each entry keeps
 * its own saved state and its own ViewModels, both let go of once it leaves its stack.
 */
@Composable
fun NavigationState.toEntries(
    entryProvider: (NavKey) -> NavEntry<NavKey>,
): SnapshotStateList<NavEntry<NavKey>> {
    val decoratedEntries = backStacks.mapValues { (_, stack) ->
        val decorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
            rememberViewModelStoreNavEntryDecorator<NavKey>(),
        )
        rememberDecoratedNavEntries(
            backStack = stack,
            entryDecorators = decorators,
            entryProvider = entryProvider,
        )
    }

    return stacksInUse
        .flatMap { decoratedEntries[it] ?: emptyList() }
        .toMutableStateList()
}
