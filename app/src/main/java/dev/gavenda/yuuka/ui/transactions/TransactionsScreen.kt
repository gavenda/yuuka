package dev.gavenda.yuuka.ui.transactions

import androidx.compose.ui.res.painterResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.annotation.DrawableRes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Trade
import dev.gavenda.yuuka.data.remote.dto.ExchangeRate
import dev.gavenda.yuuka.data.model.Transaction
import dev.gavenda.yuuka.data.model.TransactionTag
import dev.gavenda.yuuka.data.model.UNCATEGORIZED_FILTER_ID
import dev.gavenda.yuuka.domain.AmountVisibility
import dev.gavenda.yuuka.domain.TransactionRow
import dev.gavenda.yuuka.domain.formatLongDate
import dev.gavenda.yuuka.domain.formatTime
import dev.gavenda.yuuka.domain.groupForPicker
import dev.gavenda.yuuka.ui.common.rememberFormSwitch
import dev.gavenda.yuuka.ui.investments.InvestmentsViewModel
import dev.gavenda.yuuka.ui.investments.TradeForm
import dev.gavenda.yuuka.ui.common.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import androidx.compose.ui.graphics.Color
import dev.gavenda.yuuka.data.remote.ApiError
import androidx.compose.ui.tooling.preview.Preview

/** How many items short of a list's end its next page is asked for, so it is usually there before the end is. */
private const val LOAD_AHEAD = 10

private const val FORM_KEY = "form"

/** How many screens down the list has to be before scrolling back up offers the way to the top. */
private const val BACK_TO_TOP_SCREENS = 2

/** How near the top it goes off again: lower than where it comes on, so it cannot flicker at the edge. */
private const val BACK_TO_TOP_OFF_SCREENS = 1

/**
 * Whether the screen's button should take the list back to the top: it comes on while the list is scrolled up
 * from more than [BACK_TO_TOP_SCREENS] screens down, and goes off on scrolling down or within
 * [BACK_TO_TOP_OFF_SCREENS] of the top. Once pressed it holds until the list has got there, since the trip
 * itself would otherwise turn it off and on again on the way.
 */
@Stable
private class BackToTopState(private val listState: LazyListState) {
    private var shown by mutableStateOf(false)
    private var returning by mutableStateOf(false)

    val active: Boolean get() = shown || returning

    suspend fun follow() {
        snapshotFlow {
            Triple(listState.lastScrolledBackward, listState.firstVisibleItemIndex, listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1))
        }.collect { (backward, index, screen) ->
            if (returning) return@collect
            shown = when {
                !backward || index <= screen * BACK_TO_TOP_OFF_SCREENS -> false
                index > screen * BACK_TO_TOP_SCREENS -> true
                else -> shown
            }
        }
    }

    /** A drag cancels the scroll, and with it the hold. */
    suspend fun scrollToTop() {
        returning = true
        try {
            listState.animateScrollToItem(0)
        } finally {
            returning = false
            shown = false
        }
    }
}

@Composable
private fun rememberBackToTop(listState: LazyListState): BackToTopState {
    val state = remember(listState) { BackToTopState(listState) }
    LaunchedEffect(state) { state.follow() }
    return state
}

/** What the form was opened on: the row being edited (and a transfer's inflow leg), or nothing for a new one. */
private class FormTarget(val editing: Transaction?, val transferInflow: Transaction?)

@Composable
fun TransactionsScreen(
    modifier: Modifier = Modifier,
    viewModel: TransactionsViewModel = koinViewModel(),
    investments: InvestmentsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val investmentState by investments.uiState.collectAsStateWithLifecycle()
    val tradesByLeg = remember(investmentState.trades) { investmentState.trades.associateBy { it.transactionId } }
    TransactionsScreenContent(
        tradeFor = { tradesByLeg[it] },
        tradeForm = { trade, onDismiss ->
            TradeForm(
                state = investmentState,
                searchEtfs = investments::searchEtfs,
                addSecurity = investments::addSecurity,
                onSave = { investments.updateTrade(trade.id, it) },
                onDismiss = onDismiss,
                editing = trade,
            )
        },
        state = state,
        modifier = modifier,
        onSearchTextChange = viewModel::setSearchText,
        onAccountFilterChange = viewModel::setAccountFilter,
        onCategoryFilterChange = viewModel::setCategoryFilter,
        onTagFilterChange = viewModel::setTagFilter,
        onLoadMore = viewModel::loadMore,
        onRefreshPayees = viewModel::refreshPayees,
        onSave = viewModel::save,
        onDelete = viewModel::delete,
        onLoadTransferFee = viewModel::transferFee,
        onLoadTransfer = viewModel::transfer,
        onLookUpRate = viewModel::exchangeRate,
    )
}

/** The screen itself, drawn from the state it is handed — which is what lets a preview show it without a view model. */
@Composable
internal fun TransactionsScreenContent(
    state: TransactionsUiState,
    modifier: Modifier = Modifier,
    onSearchTextChange: (String) -> Unit = {},
    onAccountFilterChange: (Set<String>) -> Unit = {},
    onCategoryFilterChange: (Set<String>) -> Unit = {},
    onTagFilterChange: (Set<String>) -> Unit = {},
    onLoadMore: () -> Unit = {},
    onRefreshPayees: () -> Unit = {},
    onSave: suspend (editing: Transaction?, TransactionSubmission) -> String = { _, _ -> "" },
    onDelete: suspend (Transaction) -> Unit = {},
    /** The fee a transfer already cost, for its edit form. */
    onLoadTransferFee: suspend (transferId: String) -> Transaction? = { null },
    /** A transfer whole — outflow, inflow, then its fee — or null when it cannot be had. */
    onLoadTransfer: suspend (transferId: String) -> List<Transaction>? = { null },
    /** The rate a transfer's form suggests, or null when none can be had. */
    onLookUpRate: suspend (from: String, to: String, date: String) -> ExchangeRate? = { _, _, _ -> null },
    /** The trade a row is the cash of, if it is one. */
    tradeFor: (transactionId: String) -> Trade? = { null },
    /** A trade's own form: its cash is not edited as a transaction, but the trade is, from here as from Investments. */
    tradeForm: @Composable (Trade, onDismiss: () -> Unit) -> Unit = { _, _ -> },
) {
    val busy = rememberBusyState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val genericErrorMessage = stringResource(R.string.error_generic)
    val transactionDeletedMessage = stringResource(R.string.transaction_deleted)
    val transferDeletedMessage = stringResource(R.string.transfer_deleted)
    val transferUnavailableMessage = stringResource(R.string.transfer_unavailable)

    var form by remember { mutableStateOf<FormTarget?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Transaction?>(null) }
    var tradeEditing by remember { mutableStateOf<Trade?>(null) }

    // Beside a supporting pane the list stays usable, so opening another form asks first if this one has changes.
    val switchForm = rememberFormSwitch()
    val openForm = { editing: Transaction?, transferInflow: Transaction? ->
        switchForm {
            onRefreshPayees()
            formError = null
            tradeEditing = null
            form = FormTarget(editing, transferInflow)
        }
    }
    // A trade's cash row opens the trade, whose form works its cash out again; the server refuses an edit of the row itself.
    val openTrade = { trade: Trade -> switchForm { form = null; tradeEditing = trade } }

    val uncategorizedLabel = stringResource(R.string.category_uncategorized)
    val accountOptions = remember(state.accounts) { state.accounts.map { FilterOption(it.id, it.name) } }
    val categoryOptions = remember(state.categories, uncategorizedLabel) {
        listOf(FilterOption(UNCATEGORIZED_FILTER_ID, uncategorizedLabel)) +
            groupForPicker(state.categories).flatMap { group ->
                listOf(FilterOption(group.parent.id, group.parent.name)) +
                    group.children.map { child -> FilterOption(child.id, "${group.parent.name} › ${child.name}") }
            }
    }
    val tagOptions = remember(state.tags) { state.tags.map { FilterOption(it.id, it.name) } }
    // Each filter button opens its options as a row of chips under the bar; pressing it again puts the row away.
    var openFilter by remember { mutableStateOf<FilterKind?>(null) }
    val toggleFilter = { kind: FilterKind -> openFilter = if (openFilter == kind) null else kind }
    val openChips = when (openFilter) {
        FilterKind.ACCOUNTS -> FilterChips(FilterKind.ACCOUNTS, accountOptions, state.accountFilter, stringResource(R.string.no_accounts_yet), onAccountFilterChange)
        FilterKind.CATEGORIES -> FilterChips(FilterKind.CATEGORIES, categoryOptions, state.categoryFilter, stringResource(R.string.no_categories_yet), onCategoryFilterChange)
        FilterKind.TAGS -> FilterChips(FilterKind.TAGS, tagOptions, state.tagFilter, stringResource(R.string.no_tags_yet), onTagFilterChange)
        null -> null
    }

    // The field owns the text; what is typed is handed to the view model, which does the filtering.
    val searchFieldState = rememberTextFieldState(state.searchText)
    LaunchedEffect(searchFieldState) {
        snapshotFlow { searchFieldState.text.toString() }.collectLatest { onSearchTextChange(it) }
    }

    // Scrolling down gives the list the bar's height back; the first scroll up returns it.
    val scrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()

    val listState = rememberLazyListState()
    val backToTopState = rememberBackToTop(listState)
    val backToTop = backToTopState.active

    val openEdit: (TransactionRow) -> Unit = { row ->
        when (row) {
            is TransactionRow.Transfer -> openForm(row.leg, row.inflow)
            is TransactionRow.Single -> {
                val transferId = row.transaction.transferId
                val trade = tradeFor(row.transaction.id)
                when {
                    trade != null -> openTrade(trade)
                    transferId == null -> openForm(row.transaction, null)
                    // A transfer's leg listed alone — under a filter to one of its accounts — opens the transfer
                    // whole, from its outflow, so it is never edited back to front (`openRow` on the web).
                    else -> {
                        scope.launch {
                            val legs = onLoadTransfer(transferId)?.filter { it.transferId == transferId }
                            if (legs?.size == 2) openForm(legs[0], legs[1]) else snackbarHostState.showSnackbar(transferUnavailableMessage)
                        }
                    }
                }
            }
        }
    }
    val askDelete = { row: TransactionRow ->
        pendingDelete = row.transaction
    }

    val hasActiveFilters = state.accountFilter.isNotEmpty() || state.categoryFilter.isNotEmpty() || state.tagFilter.isNotEmpty() || state.searchText.isNotBlank()
    val clearAllFilters: () -> Unit = {
        if (state.accountFilter.isNotEmpty()) onAccountFilterChange(emptySet())
        if (state.categoryFilter.isNotEmpty()) onCategoryFilterChange(emptySet())
        if (state.tagFilter.isNotEmpty()) onTagFilterChange(emptySet())
        if (searchFieldState.text.isNotEmpty()) searchFieldState.clearText()
        openFilter = null
    }

    Scaffold(
        // The shell's own Scaffold already keeps the page clear of the system bars and the bottom bar.
        contentWindowInsets = WindowInsets(0),
        modifier = modifier.appBarScroll(scrollBehavior),
        topBar = {
            MonthSearchTopBar(
                search = searchFieldState,
                searchHint = stringResource(R.string.search_payee_notes),
                scrollBehavior = scrollBehavior,
            ) {
                // With a snackbar host of its own, since the view is a window over the one the shell's is in.
                WithSnackbarOverlay {
                    TransactionResults(state = state, onOpen = openEdit, onLoadMore = onLoadMore, modifier = Modifier.fillMaxSize())
                }
            }
        },
        floatingActionButton = {
            // Scrolling back up from deep in the list turns the button into a way straight to the top.
            // One button whose action changes, so the rail keeps its slot rather than folding it away and back.
            ScreenFab(
                label = stringResource(if (backToTop) R.string.back_to_top else R.string.new_transaction),
                icon = if (backToTop) R.drawable.arrow_upward_48px else R.drawable.add_48px,
                onClick = { if (backToTop) scope.launch { backToTopState.scrollToTop() } else openForm(null, null) },
            )
        },
    ) { padding ->
        TransactionList(
            state = state,
            listState = listState,
            // Room for the last row to clear the button that floats over the list.
            contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
            openId = form?.editing?.id ?: tradeEditing?.transactionId,
            onClearFilters = if (hasActiveFilters) clearAllFilters else null,
            onOpen = openEdit,
            onDelete = askDelete,
            onLoadMore = onLoadMore,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            // The filters lead the list and scroll away with it, so the page is one list rather than a list under a header.
            Column(modifier = Modifier.padding(bottom = 8.dp)) {
                // Under the bar and in line with it: the account button's icon stands under the drawer button's, and
                // the tag and category icons under the bar's two actions.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = barAlignedEdgePadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The button is only as wide as its label; the box takes the rest of the row, which pushes the icons to the end.
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        AccountFilterButton(
                            open = openFilter == FilterKind.ACCOUNTS,
                            options = accountOptions,
                            selected = state.accountFilter,
                            allLabel = stringResource(R.string.all_accounts),
                            onClick = { toggleFilter(FilterKind.ACCOUNTS) },
                        )
                    }
                    FilterIconButton(
                        icon = if (openFilter == FilterKind.TAGS) R.drawable.sell_fill_48px else R.drawable.sell_48px,
                        description = stringResource(R.string.filter_by_tag),
                        count = state.tagFilter.size,
                        onClick = { toggleFilter(FilterKind.TAGS) },
                    )
                    FilterIconButton(
                        icon = if (openFilter == FilterKind.CATEGORIES) R.drawable.filter_list_fill_48px else R.drawable.filter_list_48px,
                        description = stringResource(R.string.filter_by_category),
                        count = state.categoryFilter.size,
                        onClick = { toggleFilter(FilterKind.CATEGORIES) },
                    )
                }
                FilterChipRow(openChips)
            }
        }
    }

    form?.let { target -> key(target.editing?.id) {
        TransactionForm(
            editing = target.editing,
            transferInflow = target.transferInflow,
            loadTransferFee = onLoadTransferFee,
            lookUpRate = onLookUpRate,
            accounts = state.accounts.filter { !it.archived },
            categories = state.categories,
            tags = state.tags,
            payees = state.payees,
            defaultAccountId = state.defaultAccountId,
            submitting = busy.isBusy(FORM_KEY),
            error = formError,
            onSubmit = { submission ->
                formError = null
                // A failure is the form's to say, so it stays open with the reason in it rather than a snackbar.
                busy.launch(FORM_KEY) {
                    try {
                        val message = onSave(target.editing, submission)
                        form = null
                        // Not waited on: showSnackbar suspends while the message shows, and the busy key
                        // would keep the next form's Save spinning all that while.
                        scope.launch { snackbarHostState.showSnackbar(message) }
                    } catch (e: ApiError) {
                        formError = e.message ?: genericErrorMessage
                    }
                }
            },
            onCancel = { form = null },
        )
    } }

    tradeEditing?.let { trade -> key(trade.id) { tradeForm(trade) { tradeEditing = null } } }

    val toDelete = pendingDelete
    if (toDelete != null) {
        val deleteKey = "delete:${toDelete.id}"
        val deleting = busy.isBusy(deleteKey)

        val isTransfer = toDelete.transferId != null
        ConfirmDeleteDialog(
            title = stringResource(if (isTransfer) R.string.delete_transfer_confirm_title else R.string.delete_transaction_confirm_title),
            body = stringResource(if (isTransfer) R.string.delete_transfer_body else R.string.delete_transaction_body),
            deleting = deleting,
            onConfirm = {
                busy.run(
                    deleteKey,
                    snackbarHostState,
                    successMessage = if (isTransfer) transferDeletedMessage else transactionDeletedMessage,
                    onSuccess = {
                        pendingDelete = null
                        // A form standing beside the list closes with what it was editing — either side of a transfer.
                        val open = form?.editing
                        if (open != null && (open.id == toDelete.id || (isTransfer && open.transferId == toDelete.transferId))) form = null
                        if (tradeEditing?.transactionId == toDelete.id) tradeEditing = null
                    },
                ) { onDelete(toDelete) }
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

/**
 * The page's list: the transactions on show under their days, with what stands in for them when there are
 * none and what follows the last.
 */
@Composable
private fun TransactionList(
    state: TransactionsUiState,
    listState: LazyListState,
    contentPadding: PaddingValues,
    /** The transaction whose form stands beside the list, which its row is marked as. */
    openId: String?,
    onClearFilters: (() -> Unit)?,
    onOpen: (TransactionRow) -> Unit,
    onDelete: (TransactionRow) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
) {
    val error = (state.status as? ScreenStatus.Error)?.message
    val grouped = remember(state.rows) { groupByDate(state.rows) }
    val currenciesByAccount = remember(state.accounts) { state.accounts.associate { it.id to it.currency } }
    val currencyOf: (String) -> String = { accountId -> currenciesByAccount[accountId] ?: state.currency }
    LoadMoreAtEnd(listState, state, onLoadMore)

    LazyColumn(modifier = modifier, state = listState, contentPadding = contentPadding) {
        item(key = "header", contentType = "header") { header() }

        if (error != null) {
            item { Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        }

        if (state.rows.isEmpty() && state.status == ScreenStatus.Loading) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularWavyProgressIndicator()
                }
            }
        } else if (state.rows.isEmpty()) {
            item {
                EmptyState(
                    stringResource(R.string.transactions_empty_title),
                    YuukaMood.Uneasy,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp),
                    description = stringResource(R.string.transactions_empty_description),
                    action = onClearFilters?.let { clear ->
                        {
                            FilledTonalButton(onClick = clear) {
                                Text(stringResource(R.string.action_clear_filters))
                            }
                        }
                    },
                )
            }
        } else {
            grouped.forEach { (date, rows) ->
                item(key = "day:$date", contentType = "day") {
                    val dayCurrencies = rows.filterIsInstance<TransactionRow.Single>().map { currencyOf(it.transaction.accountId) }.toSet()
                    val dayCurrency = if (dayCurrencies.size == 1) dayCurrencies.first() else state.currency
                    // A day's heading, drawn like the account groups': the date in primary, its
                    // net at the end, inset past the rows it names.
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            formatLongDate(date),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        MoneyText(dailyAccrued(rows), tone = MoneyTone.SIGNED, currency = dayCurrency, style = MaterialTheme.typography.titleMedium)
                    }
                }
                itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                    TransactionRowItem(
                        row = row,
                        position = positionInGroup(index, rows.lastIndex),
                        currencyOf = currencyOf,
                        selected = openId != null && row.transaction.id == openId,
                        onClick = { onOpen(row) },
                        onDelete = { onDelete(row) },
                    )
                }
            }

            if (state.hasMore) {
                item { NextPageFooter(state.moreError, onRetry = onLoadMore) }
            } else {
                item { ListEnd() }
            }
        }
    }
}

/**
 * What the search view lists under its field: the transactions on show as Material's plain list items — the
 * day over what it was, where it was and what is noted on it beneath, the amount at the end — with none of the
 * page's days, grouped shapes or swipes. Pressing one opens it. The view is a dialog, so Yuuka is not drawn in
 * it: nothing matching is said in plain text, and the last item is simply the last.
 */
@Composable
private fun TransactionResults(
    state: TransactionsUiState,
    onOpen: (TransactionRow) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val error = (state.status as? ScreenStatus.Error)?.message
    val currenciesByAccount = remember(state.accounts) { state.accounts.associate { it.id to it.currency } }
    val currencyOf: (String) -> String = { accountId -> currenciesByAccount[accountId] ?: state.currency }
    val listState = rememberLazyListState()
    LoadMoreAtEnd(listState, state, onLoadMore)

    LazyColumn(modifier = modifier, state = listState) {
        if (error != null) {
            item { Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        }

        if (state.rows.isEmpty() && state.status != ScreenStatus.Loading) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(stringResource(R.string.transactions_empty_title), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.transactions_empty_description), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
            }
        } else {
            items(state.rows, key = { it.key }) { row ->
                TransactionResultItem(row = row, currencyOf = currencyOf, onClick = { onOpen(row) })
            }

            if (state.hasMore) {
                item { NextPageFooter(state.moreError, onRetry = onLoadMore) }
            }
        }
    }
}

/** One transaction as Material's own list item, on the search view's colour rather than a container of its own. */
@Composable
private fun TransactionResultItem(row: TransactionRow, currencyOf: (String) -> String, onClick: () -> Unit) {
    val visibility = koinInject<AmountVisibility>()
    val transaction = row.transaction
    val where = when (row) {
        is TransactionRow.Transfer -> stringResource(R.string.transfer_account_flow, row.fromAccountName.orEmpty(), row.toAccountName.orEmpty())
        is TransactionRow.Single -> transaction.accountName.orEmpty()
    }
    val notes = when (row) {
        is TransactionRow.Transfer -> row.notes
        is TransactionRow.Single -> transaction.notes
    }.trim()
    val tags = when (row) {
        is TransactionRow.Transfer -> row.tags
        is TransactionRow.Single -> transaction.tags
    }
    // A search also matches notes and tag names, so both are on the item for a match to be seen in.
    val supporting = listOf(where, notes, tags.joinToString { it.name }).filter { it.isNotEmpty() }.joinToString(" · ")

    ListItem(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        overlineContent = { Text(formatLongDate(transaction.occurredOn)) },
        supportingContent = if (supporting.isNotEmpty()) ({ Text(supporting) }) else null,
        trailingContent = {
            when (row) {
                is TransactionRow.Transfer -> {
                    val fromCurrency = currencyOf(row.leg.accountId)
                    val toCurrency = currencyOf(row.inflow.accountId)
                    Column(horizontalAlignment = Alignment.End) {
                        MoneyText(row.amount, tone = MoneyTone.TRANSFER, currency = fromCurrency, style = MaterialTheme.typography.bodyLarge)
                        if (fromCurrency != toCurrency) {
                            Text(
                                "→ ${visibility.displayMoney(row.inflow.amount, toCurrency)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
                is TransactionRow.Single -> MoneyText(transaction.amount, tone = MoneyTone.SIGNED_ALERT, currency = currencyOf(transaction.accountId), style = MaterialTheme.typography.bodyLarge)
            }
        },
        content = { Text(rowTitle(row)) },
    )
}

/** What names a row in either list: its payee, or failing that what it was filed under. */
@Composable
private fun rowTitle(row: TransactionRow): String = when (row) {
    is TransactionRow.Transfer -> {
        val accountFlow = stringResource(R.string.transfer_account_flow, row.fromAccountName.orEmpty(), row.toAccountName.orEmpty())
        if (row.payee.isBlank() || row.payee == accountFlow) stringResource(R.string.category_kind_transfer) else row.payee
    }

    is TransactionRow.Single -> row.transaction.payee.ifBlank { row.transaction.categoryName ?: stringResource(R.string.category_uncategorized) }
}

private val TransactionRow.key: String
    get() = when (this) {
        is TransactionRow.Transfer -> id
        is TransactionRow.Single -> transaction.id
    }

/**
 * Makes either list an endless one: the next page is asked for as the end comes within [LOAD_AHEAD] items of
 * showing, so there is nothing to press for it. It is asked for again when a page lands with the end still in
 * reach, and once a load that was in the way has finished. A page that could not be had is not asked for again
 * from here, which would only repeat the failure for as long as the end stayed in reach — the foot of the list
 * says so and offers to ([NextPageFooter]).
 */
@Composable
private fun LoadMoreAtEnd(listState: LazyListState, state: TransactionsUiState, onLoadMore: () -> Unit) {
    val endInReach by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastShown = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastShown >= layout.totalItemsCount - 1 - LOAD_AHEAD
        }
    }

    LaunchedEffect(endInReach, state.hasMore, state.loadedCount, state.status, state.moreError) {
        if (endInReach && state.hasMore && state.moreError == null) onLoadMore()
    }
}

private fun groupByDate(rows: List<TransactionRow>): List<Pair<String, List<TransactionRow>>> {
    val groups = LinkedHashMap<String, MutableList<TransactionRow>>()
    for (row in rows) {
        val date = row.transaction.occurredOn.take(10)
        groups.getOrPut(date) { mutableListOf() }.add(row)
    }
    return groups.entries.map { it.key to it.value }
}

/** Net change to your accounts' balances for the day — transfers move money between your own accounts, so they don't count, mirroring why `AccountGroup.total` sums balances rather than raw amounts. */
private fun dailyAccrued(rows: List<TransactionRow>): Long =
    rows.filterIsInstance<TransactionRow.Single>().sumOf { it.transaction.amount }

@Composable
private fun TransactionRowItem(
    row: TransactionRow,
    position: ItemPosition,
    currencyOf: (String) -> String,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val visibility = koinInject<AmountVisibility>()
    val notes = when (row) {
        is TransactionRow.Transfer -> row.notes
        is TransactionRow.Single -> row.transaction.notes
    }.trim()
    val tags = when (row) {
        is TransactionRow.Transfer -> row.tags
        is TransactionRow.Single -> row.transaction.tags
    }

    val deleteLabel = stringResource(R.string.action_delete)
    SwipeToRevealActions(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = SegmentedGap / 2),
        accessibilityActions = listOf(CustomAccessibilityAction(deleteLabel) { onDelete(); true }),
        actions = { ActionIconButton(ActionIcon.DELETE, deleteLabel, onDelete, danger = true) },
    ) {
        // One of the day's rows rather than a card of its own: round where the day starts and ends,
        // near-square where it meets the row beside it, as the account groups are drawn.
        GroupedItem(position = position, modifier = Modifier.fillMaxWidth(), onClick = onClick, selected = selected) {
          val secondaryColor = if (selected) {
              MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
          } else {
              MaterialTheme.colorScheme.onSurfaceVariant
          }
          Column {
            // The headline, what is under it and the figures at the end sit in a plain row of two columns;
            // the card, the tap target and the notes row below stay outside it.
            when (row) {
                is TransactionRow.Transfer -> {
                    val fromCurrency = currencyOf(row.leg.accountId)
                    val toCurrency = currencyOf(row.inflow.accountId)
                    TransactionSummary(
                        title = { Text(rowTitle(row), style = MaterialTheme.typography.titleMedium) },
                        supporting = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                AccountFlow(row.fromAccountName.orEmpty(), row.toAccountName.orEmpty())
                                formatTime(row.leg.occurredOn)?.let { time ->
                                    Text(time, style = MaterialTheme.typography.bodySmall, color = secondaryColor)
                                }
                            }
                        },
                        trailing = {
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                MoneyText(
                                    row.amount,
                                    tone = if (selected) MoneyTone.NEUTRAL else MoneyTone.TRANSFER,
                                    currency = fromCurrency,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (fromCurrency != toCurrency) {
                                    Text(
                                        "→ ${visibility.displayMoney(row.inflow.amount, toCurrency)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (selected) secondaryColor else MaterialTheme.colorScheme.secondary,
                                    )
                                }
                                Text(
                                    visibility.displayMoney(row.leg.runningBalance, fromCurrency),
                                    style = MaterialTheme.typography.bodySmall,
                                    // An overdrawn account reads in the error colour, as its balance does on the Accounts screen.
                                    color = if (!selected && row.leg.runningBalance < 0) MaterialTheme.colorScheme.error else secondaryColor,
                                )
                                row.categoryName?.let { name -> CategoryLabel(name, row.categoryColor) }
                            }
                        },
                    )
                }

                is TransactionRow.Single -> {
                    val transaction = row.transaction
                    val rowCurrency = currencyOf(transaction.accountId)
                    TransactionSummary(
                        title = { Text(rowTitle(row), style = MaterialTheme.typography.titleMedium) },
                        supporting = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    transaction.accountName.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryColor,
                                )
                                if (transaction.automated) {
                                    Text(
                                        stringResource(R.string.automated_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                                formatTime(transaction.occurredOn)?.let { time ->
                                    Text(time, style = MaterialTheme.typography.bodySmall, color = secondaryColor)
                                }
                            }
                        },
                        trailing = {
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                MoneyText(
                                    transaction.amount,
                                    tone = if (selected) MoneyTone.NEUTRAL else MoneyTone.SIGNED_ALERT,
                                    currency = rowCurrency,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    visibility.displayMoney(transaction.runningBalance, rowCurrency),
                                    style = MaterialTheme.typography.bodySmall,
                                    // An overdrawn account reads in the error colour, as its balance does on the Accounts screen.
                                    color = if (!selected && transaction.runningBalance < 0) MaterialTheme.colorScheme.error else secondaryColor,
                                )
                                transaction.categoryName?.let { name -> CategoryLabel(name, transaction.categoryColor) }
                            }
                        },
                    )
                }
            }

            // Notes on the left, tags as chips at the right end of the same row, centred on each other.
            // The icon stays with the note's first line.
            if (notes.isNotEmpty() || tags.isNotEmpty()) {
                BoxWithConstraints {
                    val maxChipsWidth = maxWidth * 0.6f
                    Row(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (notes.isNotEmpty()) {
                                Icon(
                                    painterResource(R.drawable.edit_note_48px),
                                    contentDescription = null,
                                    tint = secondaryColor,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryColor,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        // Sized to what they hold, but never past 60% of the row, so a long tag list wraps rather than crowding the notes out.
                        if (tags.isNotEmpty()) TagChips(tags, selected = selected, modifier = Modifier.widthIn(max = maxChipsWidth))
                    }
                }
            }
          }
        }
    }
}

/** A transaction's tags as small chips, wrapping onto further lines and packed toward the end of the row. */
@Composable
private fun TagChips(tags: List<TransactionTag>, selected: Boolean = false, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tags.forEach { tag -> TagChip(tag.name, tag.color, selected = selected) }
    }
}

/** Read-only on a card: it is a label, and a tap on the card still opens the transaction. */
@Composable
private fun TagChip(name: String, colorHex: String, selected: Boolean = false) {
    val labelColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val borderColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = MaterialTheme.shapes.small,
        color = Color.Transparent,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 24.dp).padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(painterResource(R.drawable.label_fill_48px), contentDescription = null, modifier = Modifier.size(14.dp), tint = harmonisedColor(colorHex, labelColor))
            Text(name, style = MaterialTheme.typography.labelSmall, color = labelColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A transaction's headline and what is under it at the start, its figures at the end, top-aligned with each other. */
@Composable
private fun TransactionSummary(
    title: @Composable () -> Unit,
    supporting: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            title()
            supporting()
        }
        trailing()
    }
}

@Composable
private fun CategoryLabel(name: String, colorHex: String?) {
    val color = harmonisedColorOrNull(colorHex)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(name, style = MaterialTheme.typography.bodySmall)
        if (color != null) Icon(painterResource(R.drawable.label_fill_48px), contentDescription = null, modifier = Modifier.size(14.dp), tint = color)
    }
}

@Composable
private fun AccountFilterButton(
    open: Boolean,
    options: List<FilterOption>,
    selected: Set<String>,
    allLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // In the order they were picked; anything no longer in the list is not counted.
    val labels = selected.mapNotNull { id -> options.firstOrNull { it.id == id }?.label }
    val text = when (labels.size) {
        0 -> allLabel
        1 -> labels.first()
        else -> stringResource(R.string.filter_and_more, labels.first())
    }
    TextButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(if (open) R.drawable.account_balance_wallet_fill_48px else R.drawable.account_balance_wallet_48px),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(painterResource(R.drawable.arrow_drop_down_48px), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        }
    }
}

@Composable
private fun FilterIconButton(@DrawableRes icon: Int, description: String, count: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        // A count of active filters is not an alert, so it leaves the badge's default error colour.
        BadgedBox(badge = { if (count > 0) Badge(containerColor = MaterialTheme.colorScheme.tertiary) { Text(count.toString()) } }) {
            Icon(
                painterResource(icon),
                contentDescription = description,
            )
        }
    }
}

/**
 * The open filter's options as one row of chips that slides down under the filter bar and scrolls sideways;
 * a change applies at once, so the list below updates as chips are picked. Clear stays at the end of the row
 * rather than in it, so it appearing never moves a chip from under a finger.
 */
@Composable
private fun FilterChipRow(chips: FilterChips?) {
    // What was last open stays drawn while the row slides shut.
    var last by remember { mutableStateOf(chips) }
    if (chips != null) SideEffect { last = chips }

    AnimatedVisibility(
        visible = chips != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        val shown = chips ?: last ?: return@AnimatedVisibility
        Row(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            if (shown.options.isEmpty()) {
                Text(shown.emptyText, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 24.dp))
            } else {
                // Keyed by the filter, so switching from one to another starts its row from the beginning.
                key(shown.kind) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(shown.options, key = { it.id }) { option ->
                            val active = option.id in shown.selected
                            FilterChip(
                                selected = active,
                                onClick = { shown.onChange(if (active) shown.selected - option.id else shown.selected + option.id) },
                                label = { Text(option.label) },
                                leadingIcon = if (active) {
                                    { Icon(painterResource(R.drawable.done_48px), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
                if (shown.selected.isNotEmpty()) {
                    TextButton(onClick = { shown.onChange(emptySet()) }, modifier = Modifier.padding(end = 8.dp)) {
                        Text(stringResource(R.string.action_clear))
                    }
                }
            }
        }
    }
}

private enum class FilterKind { ACCOUNTS, CATEGORIES, TAGS }

private data class FilterOption(val id: String, val label: String)

/** One filter as [FilterChipRow] draws it: what can be chosen, what is, and where a change goes. */
private class FilterChips(
    val kind: FilterKind,
    val options: List<FilterOption>,
    val selected: Set<String>,
    val emptyText: String,
    val onChange: (Set<String>) -> Unit,
)

@Preview(showBackground = true)
@Composable
private fun TransactionsScreenPreview() {
    ScreenPreview {
        TransactionsScreenContent(
            TransactionsUiState(
                accounts = PreviewData.accounts,
                categories = PreviewData.categories,
                tags = PreviewData.tags,
                rows = PreviewData.rows,
                total = PreviewData.rows.size,
                loadedCount = PreviewData.rows.size,
            ),
        )
    }
}
