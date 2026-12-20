package dev.gavenda.yuuka.ui.transactions

import androidx.compose.ui.res.painterResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.annotation.DrawableRes
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Trade
import dev.gavenda.yuuka.data.remote.ExchangeRate
import dev.gavenda.yuuka.data.model.Transaction
import dev.gavenda.yuuka.data.model.TransactionTag
import dev.gavenda.yuuka.data.model.UNCATEGORIZED_FILTER_ID
import dev.gavenda.yuuka.domain.AppPreferences
import dev.gavenda.yuuka.domain.TransactionRow
import dev.gavenda.yuuka.domain.formatLongDate
import dev.gavenda.yuuka.domain.formatTime
import dev.gavenda.yuuka.domain.groupForPicker
import dev.gavenda.yuuka.ui.investments.DeleteTradeDialog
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

private const val FORM_KEY = "form"

/** What the form was opened on: the row being edited (and a transfer's inflow leg), or nothing for a new one. */
private class FormTarget(val editing: Transaction?, val transferInflow: Transaction?)

@Composable
fun TransactionsScreen(
    modifier: Modifier = Modifier,
    scrollToTopTrigger: Int = 0,
    viewModel: TransactionsViewModel = koinViewModel(),
    investments: InvestmentsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val investmentState by investments.uiState.collectAsStateWithLifecycle()
    val tradesByLeg = remember(investmentState.trades) { investmentState.trades.associateBy { it.transactionId } }
    TransactionsScreenContent(
        tradeFor = { tradesByLeg[it] },
        tradeForm = { trade, onDismiss, onDelete ->
            TradeForm(
                state = investmentState,
                searchEtfs = investments::searchEtfs,
                addSecurity = investments::addSecurity,
                onSave = { investments.updateTrade(trade.id, it) },
                onDismiss = onDismiss,
                onDelete = onDelete,
                editing = trade,
            )
        },
        deleteTradeDialog = { trade, onDone ->
            DeleteTradeDialog(trade = trade, viewModel = investments, onDone = onDone)
        },
        state = state,
        modifier = modifier,
        scrollToTopTrigger = scrollToTopTrigger,
        onSearchTextChange = viewModel::setSearchText,
        onAccountFilterChange = viewModel::setAccountFilter,
        onCategoryFilterChange = viewModel::setCategoryFilter,
        onTagFilterChange = viewModel::setTagFilter,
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
    scrollToTopTrigger: Int = 0,
    onSearchTextChange: (String) -> Unit = {},
    onAccountFilterChange: (Set<String>) -> Unit = {},
    onCategoryFilterChange: (Set<String>) -> Unit = {},
    onTagFilterChange: (Set<String>) -> Unit = {},
    onSave: suspend (editing: Transaction?, TransactionSubmission) -> TransactionSaveResult = { _, _ ->
        TransactionSaveResult(SaveResultKind.TRANSACTION_ADDED)
    },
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
    tradeForm: @Composable (Trade, onDismiss: () -> Unit, onDelete: () -> Unit) -> Unit = { _, _, _ -> },
    /** Confirmation dialog for deleting a trade via its cash leg or edit form. */
    deleteTradeDialog: @Composable (Trade, onDone: () -> Unit) -> Unit = { _, _ -> },
) {
    val busy = rememberBusyState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val preferences = koinInject<AppPreferences>()
    val genericErrorMessage = stringResource(R.string.error_generic)
    val transactionAddedMessage = stringResource(R.string.transaction_added)
    val transactionUpdatedMessage = stringResource(R.string.transaction_updated)
    val transferAddedMessage = stringResource(R.string.transfer_added)
    val transferUpdatedMessage = stringResource(R.string.transfer_updated)
    val roundUpSuffixTemplate = stringResource(R.string.round_up_saved_suffix)
    val cashbackSuffixTemplate = stringResource(R.string.cashback_earned_suffix)
    val transactionDeletedMessage = stringResource(R.string.transaction_deleted)
    val transferDeletedMessage = stringResource(R.string.transfer_deleted)
    val transferUnavailableMessage = stringResource(R.string.transfer_unavailable)

    var creatingForm by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingTransferId by rememberSaveable { mutableStateOf<String?>(null) }
    var loadedTransfer by remember { mutableStateOf<Pair<Transaction, Transaction>?>(null) }
    var formError by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteTradeLegId by rememberSaveable { mutableStateOf<String?>(null) }
    var tradeEditingId by rememberSaveable { mutableStateOf<String?>(null) }

    // Resolve open transaction/transfer/delete/trade targets from current rows so rotation preserves open dialogs.
    val rowFormTarget: FormTarget? = remember(state.rows, editingId, loadedTransfer) {
        val id = editingId ?: return@remember null
        loadedTransfer?.takeIf { it.first.id == id }?.let { return@remember FormTarget(it.first, it.second) }
        for (row in state.rows) {
            when (row) {
                is TransactionRow.Transfer -> if (row.leg.id == id || row.inflow.id == id) return@remember FormTarget(row.leg, row.inflow)
                is TransactionRow.Single -> if (row.transaction.id == id) return@remember FormTarget(row.transaction, null)
            }
        }
        null
    }
    LaunchedEffect(editingTransferId, rowFormTarget) {
        val tid = editingTransferId ?: return@LaunchedEffect
        if (rowFormTarget?.transferInflow != null) return@LaunchedEffect
        val legs = onLoadTransfer(tid)?.filter { it.transferId == tid }
        if (legs?.size == 2) loadedTransfer = legs[0] to legs[1]
    }
    val form: FormTarget? = when {
        creatingForm -> FormTarget(null, null)
        editingId != null -> rowFormTarget
        else -> null
    }
    val pendingDelete: Transaction? = remember(state.rows, pendingDeleteId) {
        val id = pendingDeleteId ?: return@remember null
        state.rows.firstNotNullOfOrNull { row ->
            when (row) {
                is TransactionRow.Transfer -> row.leg.takeIf { it.id == id } ?: row.inflow.takeIf { it.id == id }
                is TransactionRow.Single -> row.transaction.takeIf { it.id == id }
            }
        }
    }
    val tradeEditing: Trade? = tradeEditingId?.let { legId -> tradeFor(legId) }
    val pendingDeleteTrade: Trade? = pendingDeleteTradeLegId?.let { legId -> tradeFor(legId) }

    val closeForm = {
        creatingForm = false
        editingId = null
        editingTransferId = null
        loadedTransfer = null
    }

    val openForm = { editing: Transaction?, transferInflow: Transaction? ->
        formError = null
        tradeEditingId = null
        if (editing == null) {
            creatingForm = true
            editingId = null
            editingTransferId = null
            loadedTransfer = null
        } else {
            creatingForm = false
            editingId = editing.id
            editingTransferId = editing.transferId
            loadedTransfer = if (transferInflow != null) editing to transferInflow else null
        }
    }
    // A trade's cash row opens the trade, whose form works its cash out again; the server refuses an edit of the row itself.
    val openTrade = { trade: Trade -> closeForm(); tradeEditingId = trade.transactionId }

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
    var openFilter by rememberSaveable { mutableStateOf<FilterKind?>(null) }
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
    val showBackToTop by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 15 } }
    val scrollToTop: () -> Unit = {
        scope.launch {
            scrollBehavior.scrollState.scrollOffset = 0f
            listState.animateScrollToItem(0)
        }
    }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            scrollBehavior.scrollState.scrollOffset = 0f
            listState.animateScrollToItem(0)
        }
    }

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
        val trade = tradeFor(row.transaction.id)
        if (trade != null) {
            pendingDeleteTradeLegId = trade.transactionId
        } else {
            pendingDeleteId = row.transaction.id
        }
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
            SearchTopBar(
                search = searchFieldState,
                searchHint = stringResource(R.string.search_payee_notes),
                scrollBehavior = scrollBehavior,
            ) { collapseSearch ->
                // With a snackbar host of its own, since the view is a window over the one the shell's is in.
                WithSnackbarOverlay {
                    TransactionResults(
                        state = state,
                        onOpen = { row ->
                            collapseSearch()
                            openEdit(row)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        },
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AnimatedVisibility(
                    visible = showBackToTop,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                ) {
                    SmallFloatingActionButton(
                        onClick = scrollToTop,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Icon(
                            painterResource(R.drawable.arrow_upward_48px),
                            contentDescription = stringResource(R.string.back_to_top),
                        )
                    }
                }
                ScreenFab(
                    label = stringResource(R.string.new_transaction),
                    icon = R.drawable.add_48px,
                    onClick = { openForm(null, null) },
                )
            }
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
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            // The filters lead the list and scroll away with it, so the page is one list rather than a list under a header.
            Column(modifier = Modifier.padding(bottom = 8.dp)) {
                // Under the bar and in line with it: the account button's icon stands under the drawer button's, and
                // the tag and category icons under the bar's two actions.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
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
                        icon = R.drawable.filter_list_48px,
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
        // Keep accounts referenced by an edited transaction/transfer pickable even if archived.
        val formAccounts = remember(state.accounts, target.editing?.accountId, target.transferInflow?.accountId) {
            state.accounts.filter {
                !it.archived || it.id == target.editing?.accountId || it.id == target.transferInflow?.accountId
            }
        }
        TransactionForm(
            editing = target.editing,
            transferInflow = target.transferInflow,
            loadTransferFee = onLoadTransferFee,
            lookUpRate = onLookUpRate,
            accounts = formAccounts,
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
                        val result = onSave(target.editing, submission)
                        val base = when (result.kind) {
                            SaveResultKind.TRANSACTION_ADDED -> transactionAddedMessage
                            SaveResultKind.TRANSACTION_UPDATED -> transactionUpdatedMessage
                            SaveResultKind.TRANSFER_ADDED -> transferAddedMessage
                            SaveResultKind.TRANSFER_UPDATED -> transferUpdatedMessage
                        }
                        var message = result.roundUp?.let { r ->
                            roundUpSuffixTemplate.format(base, preferences.formatMoney(r.amount, r.currency), r.accountName)
                        } ?: base
                        result.cashback?.let { cb ->
                            message = cashbackSuffixTemplate.format(message, preferences.formatMoney(cb.amount, cb.currency))
                        }
                        closeForm()
                        // Not waited on: showSnackbar suspends while the message shows, and the busy key
                        // would keep the next form's Save spinning all that while.
                        scope.launch { snackbarHostState.showSnackbar(message) }
                    } catch (e: ApiError) {
                        formError = e.message ?: genericErrorMessage
                    }
                }
            },
            onCancel = closeForm,
            onDelete = target.editing?.let { editing -> { pendingDeleteId = editing.id } },
        )
    } }

    tradeEditing?.let { trade ->
        key(trade.id) {
            tradeForm(
                trade,
                { tradeEditingId = null },
                { pendingDeleteTradeLegId = trade.transactionId },
            )
        }
    }

    pendingDeleteTrade?.let { trade ->
        deleteTradeDialog(trade) {
            pendingDeleteTradeLegId = null
        }
    }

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
                        pendingDeleteId = null
                        // A form standing beside the list closes with what it was editing — either side of a transfer.
                        val open = form?.editing
                        if (open != null && (open.id == toDelete.id || (isTransfer && open.transferId == toDelete.transferId))) closeForm()
                        if (tradeEditing?.transactionId == toDelete.id) tradeEditingId = null
                    },
                ) { onDelete(toDelete) }
            },
            onDismiss = { pendingDeleteId = null },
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
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
) {
    val grouped = remember(state.rows) { groupByDate(state.rows) }
    val currenciesByAccount = remember(state.accounts) { state.accounts.associate { it.id to it.currency } }
    val currencyOf: (String) -> String = { accountId -> currenciesByAccount[accountId] ?: state.currency }

    LazyColumn(modifier = modifier, state = listState, contentPadding = contentPadding) {
        item(key = "header", contentType = "header") { header() }

        if (!state.loaded) {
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
                    val dayTotals = rows
                        .filterIsInstance<TransactionRow.Single>()
                        .groupBy { currencyOf(it.transaction.accountId) }
                        .map { (currency, list) -> currency to list.sumOf { it.transaction.amount } }
                        .sortedWith(compareByDescending<Pair<String, Long>> { it.first == state.currency }.thenBy { it.first })
                    // A day's heading, drawn like the account groups': the date at the start, its
                    // net per currency at the end (never summing unlike currencies), inset past the rows it names.
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            formatLongDate(date),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        if (dayTotals.isNotEmpty()) {
                            Column(horizontalAlignment = Alignment.End) {
                                dayTotals.forEach { (currency, total) ->
                                    MoneyText(total, tone = MoneyTone.SIGNED, currency = currency, style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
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

            item { ListEnd() }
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
    modifier: Modifier = Modifier,
) {
    val currenciesByAccount = remember(state.accounts) { state.accounts.associate { it.id to it.currency } }
    val currencyOf: (String) -> String = { accountId -> currenciesByAccount[accountId] ?: state.currency }

    LazyColumn(modifier = modifier) {
        if (state.loaded && state.rows.isEmpty()) {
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
        }
    }
}

/** One transaction as Material's own list item, on the search view's colour rather than a container of its own. */
@Composable
private fun TransactionResultItem(row: TransactionRow, currencyOf: (String) -> String, onClick: () -> Unit) {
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
                                "→ ${displayMoney(row.inflow.amount, toCurrency)}",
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

private fun groupByDate(rows: List<TransactionRow>): List<Pair<String, List<TransactionRow>>> {
    val groups = LinkedHashMap<String, MutableList<TransactionRow>>()
    for (row in rows) {
        val date = row.transaction.occurredOn.take(10)
        groups.getOrPut(date) { mutableListOf() }.add(row)
    }
    return groups.entries.map { it.key to it.value }
}

@Composable
private fun TransactionRowItem(
    row: TransactionRow,
    position: ItemPosition,
    currencyOf: (String) -> String,
    selected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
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
          val use24Hour = rememberUse24Hour()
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
                                formatTime(row.leg.occurredOn, use24Hour)?.let { time ->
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
                                        "→ ${displayMoney(row.inflow.amount, toCurrency)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (selected) secondaryColor else MaterialTheme.colorScheme.secondary,
                                    )
                                }
                                Text(
                                    displayMoney(row.leg.runningBalance, fromCurrency),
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
                                val sourceBadgeRes = when (transaction.source) {
                                    "subscription" -> R.string.automated_badge
                                    "interest" -> R.string.interest_badge
                                    "cashback" -> R.string.cashback_badge
                                    else -> if (transaction.automated) R.string.automated_badge else null
                                }
                                if (sourceBadgeRes != null) {
                                    Text(
                                        stringResource(sourceBadgeRes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                                formatTime(transaction.occurredOn, use24Hour)?.let { time ->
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
                                    displayMoney(transaction.runningBalance, rowCurrency),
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
    val accessibleDescription = if (count > 0) stringResource(R.string.cd_filter_active_count, description, count) else description
    IconButton(onClick = onClick) {
        // A count of active filters is not an alert, so it leaves the badge's default error colour.
        BadgedBox(badge = { if (count > 0) Badge(containerColor = MaterialTheme.colorScheme.tertiary) { Text(count.toString()) } }) {
            Icon(
                painterResource(icon),
                contentDescription = accessibleDescription,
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
                                    { Icon(painterResource(R.drawable.check_48px), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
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
                loaded = true,
            ),
        )
    }
}
