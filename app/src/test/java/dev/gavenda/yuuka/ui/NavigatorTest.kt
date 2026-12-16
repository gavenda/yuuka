package dev.gavenda.yuuka.ui

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigatorTest {
    private fun newNavigator(): Pair<NavigationState, Navigator> {
        val state = NavigationState(
            startRoute = Route.Transactions,
            topLevelBackStack = NavBackStack(Route.Transactions),
            backStacks = TOP_LEVEL_ROUTES.associateWith { NavBackStack(it) },
        )
        return state to Navigator(state)
    }

    @Test
    fun settingsOpenedFromAccountsReturnsToAccountsBeforeTransactions() {
        val (state, nav) = newNavigator()

        nav.navigate(Route.Accounts)
        nav.navigate(Route.Settings)
        nav.navigate(Route.AccountTypes)
        assertEquals(Route.AccountTypes, state.currentRoute)
        assertEquals(listOf(Route.Transactions, Route.Accounts, Route.Settings), state.stacksInUse)

        nav.goBack()
        assertEquals(Route.Settings, state.currentRoute)

        nav.goBack()
        assertEquals(Route.Accounts, state.currentRoute)

        nav.goBack()
        assertEquals(Route.Transactions, state.currentRoute)
        assertEquals(listOf(Route.Transactions), state.stacksInUse)
    }

    @Test
    fun dashboardDrillDownsReturnToDashboardBeforeTransactions() {
        val (state, nav) = newNavigator()

        nav.navigate(Route.Dashboard)
        nav.navigate(Route.Budget)
        assertEquals(Route.Budget, state.currentRoute)

        nav.goBack()
        assertEquals(Route.Dashboard, state.currentRoute)

        nav.navigate(Route.Subscriptions)
        assertEquals(Route.Subscriptions, state.currentRoute)

        nav.goBack()
        assertEquals(Route.Dashboard, state.currentRoute)

        nav.goBack()
        assertEquals(Route.Transactions, state.currentRoute)
    }

    @Test
    fun revisitingTopLevelRouteMovesToTopWithoutDuplicates() {
        val (state, nav) = newNavigator()

        nav.navigate(Route.Accounts)
        nav.navigate(Route.Investments)
        nav.navigate(Route.Accounts)

        assertEquals(listOf(Route.Transactions, Route.Investments, Route.Accounts), state.stacksInUse)

        nav.goBack()
        assertEquals(Route.Investments, state.currentRoute)

        nav.goBack()
        assertEquals(Route.Transactions, state.currentRoute)
    }

    @Test
    fun navigatingToStartRouteResetsTopLevelHistoryToHome() {
        val (state, nav) = newNavigator()

        nav.navigate(Route.Dashboard)
        nav.navigate(Route.Budget)
        nav.navigate(Route.Accounts)
        nav.navigate(Route.Transactions)

        assertEquals(Route.Transactions, state.currentRoute)
        assertEquals(listOf(Route.Transactions), state.stacksInUse)
    }

    @Test
    fun switchingDetailItemsReplacesSiblingDetailWithoutDuplicates() {
        val (state, nav) = newNavigator()

        nav.navigate(Route.Investments)
        nav.navigate(Route.Holding("PSE:RCR"))
        nav.navigate(Route.Holding("PSE:CREIT"))
        nav.navigate(Route.InvestmentActivity)
        nav.navigate(Route.Holding("PSE:RCR"))

        assertEquals(Route.Holding("PSE:RCR"), state.currentRoute)
        assertEquals(
            listOf<NavKey>(Route.Investments, Route.Holding("PSE:RCR")),
            state.backStacks[Route.Investments]?.toList(),
        )

        // One back press closes the detail pane cleanly back to Investments.
        nav.goBack()
        assertEquals(Route.Investments, state.currentRoute)
    }

    @Test
    fun retappingActiveTopLevelRoutePopsDetailToRoot() {
        val (state, nav) = newNavigator()

        nav.navigate(Route.Accounts)
        nav.navigate(Route.Settings)
        nav.navigate(Route.AccountTypes)
        nav.navigate(Route.Settings)

        assertEquals(Route.Settings, state.currentRoute)
        assertEquals(listOf(Route.Transactions, Route.Accounts, Route.Settings), state.stacksInUse)
    }

    @Test
    fun goBackAtRootIsSafeNoOp() {
        val (state, nav) = newNavigator()

        nav.goBack()
        assertEquals(Route.Transactions, state.currentRoute)
        assertEquals(listOf(Route.Transactions), state.stacksInUse)
    }
}
