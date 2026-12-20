package dev.gavenda.yuuka.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import dev.gavenda.yuuka.R
import kotlinx.serialization.Serializable

/**
 * Every screen the shell can show, as the key Navigation 3 keeps on the back stack. Serializable, so
 * the back stack survives the process being killed.
 */
@Serializable
sealed interface Route : NavKey {
    @Serializable data object Dashboard : Route
    @Serializable data object Transactions : Route
    @Serializable data object Budget : Route
    @Serializable data object Accounts : Route
    @Serializable data object Categories : Route
    @Serializable data object Tags : Route
    @Serializable data object Subscriptions : Route
    @Serializable data object Investments : Route
    @Serializable data class Holding(val symbol: String) : Route
    @Serializable data object InvestmentActivity : Route
    @Serializable data object Settings : Route
    @Serializable data object AccountTypes : Route
    @Serializable data object SaveTheChange : Route
    @Serializable data object Rewards : Route
}

/** Top-level destinations shown in the bottom bar or navigation drawer. */
enum class Destination(
    val route: Route,
    @StringRes val labelRes: Int,
    @DrawableRes val icon: Int,
    @DrawableRes val iconSelected: Int,
) {
    DASHBOARD(Route.Dashboard, R.string.destination_dashboard, R.drawable.dashboard_48px, R.drawable.dashboard_fill_48px),
    TRANSACTIONS(Route.Transactions, R.string.destination_transactions, R.drawable.receipt_48px, R.drawable.receipt_fill_48px),
    BUDGET(Route.Budget, R.string.destination_budget, R.drawable.pie_chart_48px, R.drawable.pie_chart_fill_48px),
    ACCOUNTS(Route.Accounts, R.string.destination_accounts, R.drawable.account_balance_wallet_48px, R.drawable.account_balance_wallet_fill_48px),
    CATEGORIES(Route.Categories, R.string.destination_categories, R.drawable.category_48px, R.drawable.category_fill_48px),
    TAGS(Route.Tags, R.string.destination_tags, R.drawable.sell_48px, R.drawable.sell_fill_48px),
    INVESTMENTS(Route.Investments, R.string.destination_investments, R.drawable.trending_up_48px, R.drawable.trending_up_48px),
    SUBSCRIPTIONS(Route.Subscriptions, R.string.destination_subscriptions, R.drawable.event_repeat_48px, R.drawable.event_repeat_fill_48px),
    SAVE_THE_CHANGE(Route.SaveTheChange, R.string.destination_save_the_change, R.drawable.savings_48px, R.drawable.savings_fill_48px),
    REWARDS(Route.Rewards, R.string.destination_rewards, R.drawable.paid_48px, R.drawable.paid_fill_48px),
    SETTINGS(Route.Settings, R.string.destination_settings, R.drawable.settings_48px, R.drawable.settings_fill_48px);

    /** Marked while this destination, or a detail screen opened from it, is on show. */
    fun isCurrent(currentRoute: NavKey?): Boolean = when (this) {
        INVESTMENTS -> currentRoute == Route.Investments || currentRoute is Route.Holding || currentRoute == Route.InvestmentActivity
        SETTINGS -> currentRoute == Route.Settings || currentRoute == Route.AccountTypes
        else -> currentRoute == route
    }
}

/** Daily destinations shown in the bottom navigation bar. */
val BOTTOM_BAR_DESTINATIONS = listOf(Destination.TRANSACTIONS, Destination.INVESTMENTS, Destination.ACCOUNTS)

/** All top-level routes tracked in navigation history. */
val TOP_LEVEL_ROUTES: Set<NavKey> = Destination.entries.map { it.route }.toSet()

/** A heading and the destinations under it in the navigation drawer. */
class NavGroup(@StringRes val labelRes: Int, val items: List<Destination>)

val DRAWER_GROUPS: List<NavGroup> = listOf(
    NavGroup(R.string.nav_group_insights, listOf(Destination.DASHBOARD, Destination.BUDGET)),
    NavGroup(R.string.nav_group_automations, listOf(Destination.SUBSCRIPTIONS, Destination.SAVE_THE_CHANGE, Destination.REWARDS)),
    NavGroup(R.string.nav_group_organize, listOf(Destination.CATEGORIES, Destination.TAGS)),
)
