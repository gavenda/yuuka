package dev.gavenda.yuuka.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExpandedFullScreenContainedSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarScrollBehavior
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY
import dev.gavenda.yuuka.domain.currencySymbol
import dev.gavenda.yuuka.domain.formatMonth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Shared shell state consumed by screen top bars (drawer, back, privacy toggle, sync banner). */
@Immutable
class AppBarShell(
    val amountsHidden: Boolean = false,
    val displayCurrency: String = DEFAULT_CURRENCY,
    val unsentChanges: Int = 0,
    val sending: Boolean = false,
    val onOpenNavigation: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onToggleAmounts: () -> Unit = {},
)

val LocalAppBarShell = compositionLocalOf { AppBarShell() }

fun Modifier.appBarScroll(scrollBehavior: TopAppBarScrollBehavior): Modifier =
    this.nestedScroll(scrollBehavior.nestedScrollConnection)

fun Modifier.appBarScroll(scrollBehavior: SearchBarScrollBehavior): Modifier =
    this.nestedScroll(scrollBehavior.nestedScrollConnection)

/** A screen's primary extended floating action button. */
@Composable
fun ScreenFab(label: String, @DrawableRes icon: Int, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(painterResource(icon), contentDescription = null) },
        text = { Text(label) },
    )
}

/** Top-level destination app bar: drawer button, centered title, hide-amounts toggle, and sync banner. */
@Composable
fun ScreenTopBar(
    title: String,
    navigationIcon: @Composable () -> Unit = { NavigationMenuButton() },
    actions: @Composable RowScope.() -> Unit = { AmountVisibilityAction() },
    scrollBehavior: TopAppBarScrollBehavior? = null,
) {
    val shell = LocalAppBarShell.current
    Column {
        CenterAlignedTopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = navigationIcon,
            actions = actions,
            colors = steadyTopAppBarColors(),
            scrollBehavior = scrollBehavior,
        )
        UnsentChangesBanner(count = shell.unsentChanges, sending = shell.sending)
    }
}

/** Month-scoped destination app bar (Dashboard, Budget) with month picker button. */
@Composable
fun MonthTopBar(month: String, onMonthChange: (String) -> Unit, scrollBehavior: TopAppBarScrollBehavior, title: String? = null) {
    val shell = LocalAppBarShell.current
    var pickingMonth by rememberSaveable { mutableStateOf(false) }

    if (pickingMonth) {
        MonthPickerDialog(
            month = month,
            onDismiss = { pickingMonth = false },
            onPicked = {
                pickingMonth = false
                onMonthChange(it)
            },
        )
    }

    Column {
        CenterAlignedTopAppBar(
            title = { if (title != null) Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { NavigationMenuButton() },
            actions = {
                AmountVisibilityAction()
                IconButton(onClick = { pickingMonth = true }) {
                    Icon(
                        painterResource(R.drawable.calendar_month_48px),
                        contentDescription = stringResource(R.string.cd_pick_month, formatMonth(month)),
                    )
                }
            },
            colors = steadyTopAppBarColors(),
            scrollBehavior = scrollBehavior,
        )
        UnsentChangesBanner(count = shell.unsentChanges, sending = shell.sending)
    }
}

/** Top bar with embedded Material 3 search bar expanding into a full-screen search view. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchTopBar(
    search: TextFieldState,
    searchHint: String,
    scrollBehavior: SearchBarScrollBehavior,
    results: @Composable ColumnScope.(collapse: () -> Unit) -> Unit,
) {
    val shell = LocalAppBarShell.current
    val searchBarState = rememberSearchBarState()
    val scope = rememberCoroutineScope()
    val expanded = searchBarState.targetValue == SearchBarValue.Expanded
    val collapse: () -> Unit = { scope.launch { searchBarState.animateToCollapsed() } }
    val hasText = search.text.isNotEmpty()

    val inputField: @Composable () -> Unit = {
        SearchBarDefaults.InputField(
            textFieldState = search,
            searchBarState = searchBarState,
            colors = SearchBarDefaults.containedColors(searchBarState).inputFieldColors,
            onSearch = { collapse() },
            placeholder = { Text(searchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = {
                if (expanded) {
                    IconButton(onClick = collapse) {
                        Icon(painterResource(R.drawable.keyboard_arrow_left_48px), contentDescription = stringResource(R.string.cd_back))
                    }
                } else {
                    Icon(painterResource(R.drawable.search_48px), contentDescription = null)
                }
            },
            trailingIcon = if (hasText || expanded) {
                {
                    IconButton(onClick = { search.clearText() }) {
                        Icon(painterResource(R.drawable.close_48px), contentDescription = stringResource(R.string.cd_clear))
                    }
                }
            } else {
                null
            },
        )
    }

    Column {
        Box(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
                .clipToBounds(),
        ) {
            AppBarWithSearch(
                state = searchBarState,
                windowInsets = WindowInsets(0),
                inputField = inputField,
                navigationIcon = { NavigationMenuButton() },
                actions = { AmountVisibilityAction() },
                colors = SearchBarDefaults.appBarWithSearchColors(
                    scrolledSearchBarContainerColor = Color.Unspecified,
                    scrolledAppBarContainerColor = Color.Unspecified,
                ),
                scrollBehavior = scrollBehavior,
            )
        }
        UnsentChangesBanner(count = shell.unsentChanges, sending = shell.sending)
        ExpandedFullScreenContainedSearchBar(
            state = searchBarState,
            inputField = inputField,
            colors = SearchBarDefaults.containedColors(state = searchBarState),
            content = { results(collapse) },
        )
    }
}

/** App bar for detail screens (Settings, Account types, Holding, Investment activity). */
@Composable
fun DetailTopBar(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    ScreenTopBar(title = title, navigationIcon = { BackButton() }, actions = actions)
}

@Composable
private fun steadyTopAppBarColors(): TopAppBarColors =
    TopAppBarDefaults.topAppBarColors().let { it.copy(scrolledContainerColor = it.containerColor) }

@Composable
private fun NavigationMenuButton() {
    val shell = LocalAppBarShell.current
    IconButton(onClick = shell.onOpenNavigation) {
        Icon(painterResource(R.drawable.menu_48px), contentDescription = stringResource(R.string.cd_menu))
    }
}

@Composable
private fun BackButton() {
    val shell = LocalAppBarShell.current
    IconButton(onClick = shell.onBack) {
        Icon(painterResource(R.drawable.keyboard_arrow_left_48px), contentDescription = stringResource(R.string.cd_back))
    }
}

/** Masks or reveals every monetary amount on screen at once, showing the user's display currency symbol. */
@Composable
fun AmountVisibilityAction() {
    val shell = LocalAppBarShell.current
    val symbol = remember(shell.displayCurrency) { currencySymbol(shell.displayCurrency) }
    val description = stringResource(
        if (shell.amountsHidden) R.string.cd_show_amounts else R.string.cd_hide_amounts,
    )
    val contentColor = LocalContentColor.current
    val slashProgress by animateFloatAsState(
        targetValue = if (shell.amountsHidden) 1f else 0f,
        label = "amountVisibilitySlash",
    )
    val fontSizeSp = with(LocalDensity.current) {
        when {
            symbol.length <= 1 -> 20.dp
            symbol.length == 2 -> 14.dp
            symbol.length == 3 -> 10.5.dp
            else -> 9.dp
        }.toSp()
    }

    IconButton(onClick = shell.onToggleAmounts) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clearAndSetSemantics { contentDescription = description }
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    if (slashProgress > 0.01f) {
                        val start = Offset(size.width * 0.12f, size.height * 0.14f)
                        val end = Offset(
                            x = start.x + (size.width * 0.88f - start.x) * slashProgress,
                            y = start.y + (size.height * 0.88f - start.y) * slashProgress,
                        )
                        // Cut a crisp transparent gap through the glyph so the slash reads cleanly on any surface.
                        drawLine(
                            color = Color.Black,
                            start = start,
                            end = end,
                            strokeWidth = 4.2.dp.toPx(),
                            cap = StrokeCap.Butt,
                            blendMode = BlendMode.Clear,
                        )
                        drawLine(
                            color = contentColor,
                            start = start,
                            end = end,
                            strokeWidth = 1.6.dp.toPx(),
                            cap = StrokeCap.Butt,
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = symbol,
                color = contentColor,
                fontSize = fontSizeSp,
                lineHeight = fontSizeSp,
                fontWeight = if (symbol.length <= 1) FontWeight.Normal else FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UnsentChangesBanner(count: Int, sending: Boolean) {
    var shown by remember { mutableStateOf(count > 0) }
    var last by remember { mutableStateOf(count to sending) }
    if (count > 0) last = count to sending
    LaunchedEffect(count > 0) {
        if (count > 0) {
            shown = true
        } else {
            delay(BANNER_LINGER_MS)
            shown = false
        }
    }
    AnimatedVisibility(
        visible = shown,
        enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec(), expandFrom = Alignment.Top) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
        exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec(), shrinkTowards = Alignment.Top) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.tertiaryContainer,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(CatIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(
                    text = if (count > 0) {
                        pluralStringResource(
                            if (last.second) R.plurals.sync_sending else R.plurals.sync_unsent,
                            last.first,
                            last.first,
                        )
                    } else {
                        stringResource(R.string.sync_all_sent)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private const val BANNER_LINGER_MS = 2500L
