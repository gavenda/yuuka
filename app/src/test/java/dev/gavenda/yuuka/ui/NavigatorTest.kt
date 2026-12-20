package dev.gavenda.yuuka.ui

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigatorTest {
    private fun newNavigator(): Navigator =
        Navigator(NavBackStack(Route.Transactions), startRoute = Route.Transactions)

    @Test
    fun settingsOpenedFromAccountsReturnsToAccountsBeforeTransactions() {
        val nav = newNavigator()

        nav.navigate(Route.Accounts)
        nav.navigate(Route.Settings)
        nav.navigate(Route.AccountTypes)
        assertEquals(Route.AccountTypes, nav.currentRoute)
        assertEquals(listOf<NavKey>(Route.Transactions, Route.Accounts, Route.Settings, Route.AccountTypes), nav.backStack.toList())

        nav.goBack()
        assertEquals(Route.Settings, nav.currentRoute)

        nav.goBack()
        assertEquals(Route.Accounts, nav.currentRoute)

        nav.goBack()
        assertEquals(Route.Transactions, nav.currentRoute)
        assertEquals(listOf<NavKey>(Route.Transactions), nav.backStack.toList())
    }

    @Test
    fun dashboardDrillDownsReturnToDashboardBeforeTransactions() {
        val nav = newNavigator()

        nav.navigate(Route.Dashboard)
        nav.navigate(Route.Budget)
        assertEquals(Route.Budget, nav.currentRoute)

        nav.goBack()
        assertEquals(Route.Dashboard, nav.currentRoute)

        nav.navigate(Route.Subscriptions)
        assertEquals(Route.Subscriptions, nav.currentRoute)

        nav.goBack()
        assertEquals(Route.Dashboard, nav.currentRoute)

        nav.goBack()
        assertEquals(Route.Transactions, nav.currentRoute)
    }

    @Test
    fun revisitingTopLevelRouteMovesToTopWithoutDuplicates() {
        val nav = newNavigator()

        nav.navigate(Route.Accounts)
        nav.navigate(Route.Investments)
        nav.navigate(Route.Accounts)

        assertEquals(listOf<NavKey>(Route.Transactions, Route.Investments, Route.Accounts), nav.backStack.toList())

        nav.goBack()
        assertEquals(Route.Investments, nav.currentRoute)

        nav.goBack()
        assertEquals(Route.Transactions, nav.currentRoute)
    }

    @Test
    fun navigatingToStartRouteResetsTopLevelHistoryToHome() {
        val nav = newNavigator()

        nav.navigate(Route.Dashboard)
        nav.navigate(Route.Budget)
        nav.navigate(Route.Accounts)
        nav.navigate(Route.Transactions)

        assertEquals(Route.Transactions, nav.currentRoute)
        assertEquals(listOf<NavKey>(Route.Transactions), nav.backStack.toList())
    }

    @Test
    fun switchingDetailItemsReplacesSiblingDetailWithoutDuplicates() {
        val nav = newNavigator()

        nav.navigate(Route.Investments)
        nav.navigate(Route.Holding("PSE:RCR"))
        nav.navigate(Route.Holding("PSE:CREIT"))
        nav.navigate(Route.InvestmentActivity)
        nav.navigate(Route.Holding("PSE:RCR"))

        assertEquals(Route.Holding("PSE:RCR"), nav.currentRoute)
        assertEquals(
            listOf<NavKey>(Route.Transactions, Route.Investments, Route.Holding("PSE:RCR")),
            nav.backStack.toList(),
        )

        nav.goBack()
        assertEquals(Route.Investments, nav.currentRoute)
    }

    @Test
    fun retappingActiveTopLevelRoutePopsDetailToRoot() {
        val nav = newNavigator()

        nav.navigate(Route.Accounts)
        nav.navigate(Route.Settings)
        nav.navigate(Route.AccountTypes)
        nav.navigate(Route.Settings)

        assertEquals(Route.Settings, nav.currentRoute)
        assertEquals(listOf<NavKey>(Route.Transactions, Route.Accounts, Route.Settings), nav.backStack.toList())
    }

    @Test
    fun goBackAtRootIsSafeNoOp() {
        val nav = newNavigator()

        nav.goBack()
        assertEquals(Route.Transactions, nav.currentRoute)
        assertEquals(listOf<NavKey>(Route.Transactions), nav.backStack.toList())
    }
}
