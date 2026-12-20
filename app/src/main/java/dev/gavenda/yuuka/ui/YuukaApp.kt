package dev.gavenda.yuuka.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.NavMetadataKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.get
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.auth.AuthManager
import dev.gavenda.yuuka.auth.AuthState
import dev.gavenda.yuuka.auth.IdTokenClaims
import dev.gavenda.yuuka.data.remote.ApiError
import dev.gavenda.yuuka.data.remote.FirestoreStore
import dev.gavenda.yuuka.domain.AppPreferences
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY
import dev.gavenda.yuuka.repository.LedgerRepository
import dev.gavenda.yuuka.repository.SyncRepository
import dev.gavenda.yuuka.ui.accounts.AccountsScreen
import dev.gavenda.yuuka.ui.accounttypes.AccountTypesScreen
import dev.gavenda.yuuka.ui.budget.BudgetScreen
import dev.gavenda.yuuka.ui.categories.CategoriesScreen
import dev.gavenda.yuuka.ui.common.AppBarShell
import dev.gavenda.yuuka.ui.common.CatFade
import dev.gavenda.yuuka.ui.common.CatIcon
import dev.gavenda.yuuka.ui.common.CatPrint
import dev.gavenda.yuuka.ui.common.FullScreenDialogHost
import dev.gavenda.yuuka.ui.common.FullScreenDialogHostState
import dev.gavenda.yuuka.ui.common.LocalAmountsHidden
import dev.gavenda.yuuka.ui.common.LocalAppBarShell
import dev.gavenda.yuuka.ui.common.LocalFullScreenDialogHost
import dev.gavenda.yuuka.ui.common.LocalSnackbarHostState
import dev.gavenda.yuuka.ui.common.LocalSnackbarOverlays
import dev.gavenda.yuuka.ui.common.UserAvatar
import dev.gavenda.yuuka.ui.common.YuukaMood
import dev.gavenda.yuuka.ui.common.YuukaPortrait
import dev.gavenda.yuuka.ui.common.catPattern
import dev.gavenda.yuuka.ui.dashboard.DashboardScreen
import dev.gavenda.yuuka.ui.investments.ActivityScreen
import dev.gavenda.yuuka.ui.investments.HoldingScreen
import dev.gavenda.yuuka.ui.investments.InvestmentsScreen
import dev.gavenda.yuuka.ui.rewards.RewardsScreen
import dev.gavenda.yuuka.ui.savethechange.SaveTheChangeScreen
import dev.gavenda.yuuka.ui.settings.SettingsScreen
import dev.gavenda.yuuka.ui.subscriptions.SubscriptionsScreen
import dev.gavenda.yuuka.ui.tags.TagsScreen
import dev.gavenda.yuuka.ui.transactions.TransactionsScreen
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Signed-in phone app shell: bottom navigation bar for daily destinations (Transactions,
 * Investments, Accounts), modal navigation drawer for everything else, pull-to-refresh sync,
 * and shared snackbar / full-screen dialog hosting.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YuukaApp(onSignOut: () -> Unit, modifier: Modifier = Modifier) {
    val backStack = rememberNavBackStack(Route.Transactions)
    val navigator = remember(backStack) { Navigator(backStack, startRoute = Route.Transactions) }
    val currentRoute: NavKey? = navigator.currentRoute

    val preferences = koinInject<AppPreferences>()
    val hidden by preferences.amountsHidden.collectAsStateWithLifecycle()

    val syncRepository = koinInject<SyncRepository>()
    val ledgerRepository = koinInject<LedgerRepository>()
    val settings by ledgerRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val displayCurrency = settings?.displayCurrency ?: DEFAULT_CURRENCY
    LaunchedEffect(Unit) { runCatching { ledgerRepository.refreshAll() } }

    val syncErrorMessage = stringResource(R.string.error_generic)
    var isSyncing by remember { mutableStateOf(false) }
    val pullToRefreshState = rememberPullToRefreshState()

    val authManager = koinInject<AuthManager>()
    val authState by authManager.authState.collectAsStateWithLifecycle()
    val claims = (authState as? AuthState.Authenticated)?.claims

    // Top-level drawer destinations keep the bottom bar and drawer swipe gesture;
    // detail screens (Settings, Account Types, Holding, Activity) use a Back button instead.
    val isTopLevelDrawerScreen = currentRoute in TOP_LEVEL_ROUTES && currentRoute != Route.Settings
    val brandName = stringResource(R.string.brand_name)
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val dialogHost = remember { FullScreenDialogHostState() }

    var confirmingSignOut by remember { mutableStateOf(false) }
    var pendingBudgetMonth by rememberSaveable { mutableStateOf<String?>(null) }
    var scrollTransactionsToTop by remember { mutableIntStateOf(0) }

    val firestore = koinInject<FirestoreStore>()
    val unsentChanges by firestore.pendingWrites.collectAsStateWithLifecycle(initialValue = 0)
    val isSending by firestore.syncing.collectAsStateWithLifecycle()

    LaunchedEffect(firestore) {
        firestore.rejections.collect { message -> snackbarHostState.showSnackbar(message) }
    }

    val entryProvider = entryProvider<NavKey> {
        entry<Route.Dashboard> {
            DashboardScreen(
                onOpenInvestments = { navigator.navigate(Route.Investments) },
                onOpenAccounts = { navigator.navigate(Route.Accounts) },
                onOpenBudget = { month ->
                    pendingBudgetMonth = month
                    navigator.navigate(Route.Budget)
                },
                onOpenSubscriptions = { navigator.navigate(Route.Subscriptions) },
            )
        }
        entry<Route.Transactions>(metadata = tabOrder(Route.Transactions)) {
            TransactionsScreen(scrollToTopTrigger = scrollTransactionsToTop)
        }
        entry<Route.Budget> {
            BudgetScreen(
                initialMonth = pendingBudgetMonth,
                onConsumedInitialMonth = { pendingBudgetMonth = null },
            )
        }
        entry<Route.Accounts>(metadata = tabOrder(Route.Accounts)) { AccountsScreen() }
        entry<Route.Categories> { CategoriesScreen() }
        entry<Route.Tags> { TagsScreen() }
        entry<Route.Subscriptions> { SubscriptionsScreen() }
        entry<Route.Investments>(metadata = tabOrder(Route.Investments)) {
            InvestmentsScreen(
                onOpenHolding = { navigator.navigate(Route.Holding(it)) },
                onOpenActivity = { navigator.navigate(Route.InvestmentActivity) },
            )
        }
        entry<Route.Holding> { HoldingScreen(it.symbol) }
        entry<Route.InvestmentActivity> { ActivityScreen() }
        entry<Route.Settings> { SettingsScreen(onOpenAccountTypes = { navigator.navigate(Route.AccountTypes) }) }
        entry<Route.AccountTypes> { AccountTypesScreen() }
        entry<Route.SaveTheChange> { SaveTheChangeScreen() }
        entry<Route.Rewards> { RewardsScreen() }
    }

    val appBarShell = remember(hidden, displayCurrency, unsentChanges, isSending, navigator) {
        AppBarShell(
            amountsHidden = hidden,
            displayCurrency = displayCurrency,
            unsentChanges = unsentChanges,
            sending = isSending,
            onOpenNavigation = { scope.launch { drawerState.open() } },
            onBack = navigator::goBack,
            onToggleAmounts = preferences::toggleAmountsHidden,
        )
    }

    CompositionLocalProvider(
        LocalAmountsHidden provides hidden,
        LocalSnackbarHostState provides snackbarHostState,
        LocalAppBarShell provides appBarShell,
        LocalFullScreenDialogHost provides dialogHost,
    ) {
        ModalNavigationDrawer(
            modifier = modifier,
            drawerState = drawerState,
            gesturesEnabled = isTopLevelDrawerScreen,
            drawerContent = {
                ModalDrawerSheet {
                    Spacer(
                        Modifier
                            .fillMaxWidth()
                            .height(DRAWER_PRINT_HEIGHT)
                            .catPattern(CatPrint.Small, CatFade.Trailing) {
                                Rect(0f, -DRAWER_PRINT_RISE.toPx(), size.width, size.height)
                            },
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                    ) {
                        AccountSummary(
                            claims = claims,
                            fallbackName = brandName,
                            modifier = Modifier
                                .fillMaxWidth()
                                .catPattern(CatPrint.Small, CatFade.None)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        DRAWER_GROUPS.forEach { group ->
                            Text(
                                stringResource(group.labelRes),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 8.dp),
                            )
                            group.items.forEach { item ->
                                DrawerDestinationItem(item, currentRoute) {
                                    navigator.navigate(item.route)
                                    scope.launch { drawerState.close() }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        DrawerDestinationItem(Destination.SETTINGS, currentRoute) {
                            navigator.navigate(Destination.SETTINGS.route)
                            scope.launch { drawerState.close() }
                        }
                        NavigationDrawerItem(
                            label = { Text(stringResource(R.string.action_sign_out)) },
                            icon = { Icon(painterResource(R.drawable.logout_48px), contentDescription = null) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                confirmingSignOut = true
                            },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                }
            },
        ) {
            PullToRefreshBox(
                isRefreshing = isSyncing,
                onRefresh = {
                    scope.launch {
                        isSyncing = true
                        val failure = try {
                            syncRepository.fullSync()
                            null
                        } catch (e: ApiError) {
                            e
                        } finally {
                            isSyncing = false
                        }
                        failure?.let { snackbarHostState.showSnackbar(it.message ?: syncErrorMessage) }
                    }
                },
                state = pullToRefreshState,
                indicator = {
                    val fraction = pullToRefreshState.distanceFraction
                    if (fraction > 0f || isSyncing) {
                        val rotation = if (isSyncing) {
                            val turn by rememberInfiniteTransition(label = "refresh").animateFloat(
                                initialValue = 0f,
                                targetValue = 360f,
                                animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing)),
                                label = "turn",
                            )
                            turn
                        } else {
                            fraction * 180f
                        }
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .graphicsLayer {
                                    val shown = if (isSyncing) 1f else fraction.coerceIn(0f, 1f)
                                    translationY = shown * 72.dp.toPx() - size.height
                                    alpha = shown
                                },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shadowElevation = 6.dp,
                        ) {
                            Icon(
                                CatIcon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(28.dp)
                                    .graphicsLayer { rotationZ = rotation },
                            )
                        }
                    }
                },
            ) {
                Scaffold(
                    snackbarHost = { if (LocalSnackbarOverlays.current.none) SnackbarHost(snackbarHostState) },
                    contentWindowInsets = ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    bottomBar = {
                        if (isTopLevelDrawerScreen) {
                            ShortNavigationBar {
                                BOTTOM_BAR_DESTINATIONS.forEach { destination ->
                                    val selected = destination.isCurrent(currentRoute)
                                    ShortNavigationBarItem(
                                        label = { Text(stringResource(destination.labelRes)) },
                                        icon = {
                                            Icon(
                                                painterResource(if (selected) destination.iconSelected else destination.icon),
                                                contentDescription = null,
                                            )
                                        },
                                        selected = selected,
                                        onClick = {
                                            if (selected && destination.route == Route.Transactions) {
                                                scrollTransactionsToTop++
                                            } else {
                                                navigator.navigate(destination.route)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    },
                ) { padding ->
                    val slideSpec = MaterialTheme.motionScheme.defaultEffectsSpec<IntOffset>()
                    Box(modifier = Modifier.padding(padding)) {
                        NavDisplay(
                            backStack = backStack,
                            onBack = navigator::goBack,
                            entryDecorators = listOf(
                                rememberSaveableStateHolderNavEntryDecorator(),
                                rememberViewModelStoreNavEntryDecorator(),
                            ),
                            entryProvider = entryProvider,
                            transitionSpec = { tabSlide(fallback = 1, spec = slideSpec) },
                            popTransitionSpec = { slideBack(spec = slideSpec) },
                            predictivePopTransitionSpec = { slideBack(spec = slideSpec) },
                        )
                    }
                }
            }
        }

        if (drawerState.isOpen) {
            BackHandler { scope.launch { drawerState.close() } }
        }

        FullScreenDialogHost(dialogHost)

        if (confirmingSignOut) {
            val losesWork = unsentChanges > 0
            AlertDialog(
                onDismissRequest = { confirmingSignOut = false },
                icon = { YuukaPortrait(YuukaMood.Uneasy, width = 144.dp) },
                title = { Text(stringResource(R.string.sign_out_confirm_title)) },
                text = {
                    Text(
                        if (losesWork) {
                            pluralStringResource(R.plurals.sign_out_unsent_body, unsentChanges, unsentChanges)
                        } else {
                            stringResource(R.string.sign_out_body)
                        },
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { confirmingSignOut = false; onSignOut() },
                        colors = if (losesWork) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                    ) { Text(stringResource(R.string.action_yes_sign_out)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmingSignOut = false }) { Text(stringResource(R.string.action_no_stay_signed_in)) }
                },
            )
        }

        UpdateDialog()
    }
}

@Composable
private fun DrawerDestinationItem(destination: Destination, currentRoute: NavKey?, onClick: () -> Unit) {
    val selected = destination.isCurrent(currentRoute)
    NavigationDrawerItem(
        label = { Text(stringResource(destination.labelRes)) },
        icon = { Icon(painterResource(if (selected) destination.iconSelected else destination.icon), contentDescription = null) },
        selected = selected,
        onClick = onClick,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
    )
}

@Composable
private fun AccountSummary(claims: IdTokenClaims?, fallbackName: String, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier,
    ) {
        UserAvatar(name = claims?.name ?: claims?.email, pictureUrl = claims?.picture, size = 40)
        Column {
            Text(
                claims?.name ?: claims?.email ?: fallbackName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (claims?.name != null && claims.email != null) {
                Text(
                    claims.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private data object TabOrder : NavMetadataKey<Int>

private fun tabOrder(route: Route): Map<String, Any> =
    metadata { put(TabOrder, BOTTOM_BAR_DESTINATIONS.indexOfFirst { it.route == route }) }

private fun AnimatedContentTransitionScope<Scene<NavKey>>.tabSlideDirection(): Int? {
    val fromIndex = initialState.metadata[TabOrder] ?: return null
    val toIndex = targetState.metadata[TabOrder] ?: return null
    return if (toIndex >= fromIndex) 1 else -1
}

private fun AnimatedContentTransitionScope<Scene<NavKey>>.tabSlide(
    fallback: Int,
    spec: FiniteAnimationSpec<IntOffset>,
): ContentTransform {
    val direction = tabSlideDirection() ?: fallback
    return slideInHorizontally(animationSpec = spec) { fullWidth -> direction * fullWidth } togetherWith
        slideOutHorizontally(animationSpec = spec) { fullWidth -> -direction * fullWidth }
}

private fun slideBack(spec: FiniteAnimationSpec<IntOffset>): ContentTransform =
    slideInHorizontally(animationSpec = spec) { fullWidth -> -fullWidth } togetherWith
        slideOutHorizontally(animationSpec = spec) { fullWidth -> fullWidth }

private val DRAWER_PRINT_RISE = 64.dp
private val DRAWER_PRINT_HEIGHT = 56.dp
