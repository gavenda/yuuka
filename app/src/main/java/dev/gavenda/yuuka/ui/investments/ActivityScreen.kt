package dev.gavenda.yuuka.ui.investments

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Trade
import dev.gavenda.yuuka.domain.formatLongDate
import dev.gavenda.yuuka.ui.common.*
import org.koin.compose.viewmodel.koinViewModel

/** Every trade, newest first, under the day it was made. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActivityScreen(modifier: Modifier = Modifier, viewModel: InvestmentsViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var trading by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = editingId?.let { id -> state.trades.firstOrNull { it.id == id } }
    val pendingDelete = pendingDeleteId?.let { id -> state.trades.firstOrNull { it.id == id } }
    LaunchedEffect(state.trades, state.loaded) {
        if (!state.loaded) return@LaunchedEffect
        if (editingId != null && state.trades.none { it.id == editingId }) {
            editingId = null
            trading = false
        }
        if (pendingDeleteId != null && state.trades.none { it.id == pendingDeleteId }) pendingDeleteId = null
    }

    val dayTotals = remember(state.trades, state.securities) {
        state.trades.groupBy { it.occurredOn.take(10) }.mapValues { (_, rows) ->
            rows.groupBy { state.currencyOf(it.symbol) }.mapValues { (_, inCurrency) -> inCurrency.sumOf { it.amount } }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        modifier = modifier,
        topBar = {
            DetailTopBar(
                title = stringResource(R.string.investments_activity),
                actions = { AmountVisibilityAction() },
            )
        },
    ) { padding ->
        if (!state.loaded) {
            Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularWavyProgressIndicator()
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
        ) {
            if (state.trades.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        stringResource(R.string.investments_empty_title),
                        YuukaMood.Attentive,
                        modifier = Modifier.fillParentMaxHeight(),
                        description = stringResource(R.string.investments_empty_description),
                    )
                }
                return@LazyColumn
            }
            activityList(
                state.trades,
                dayTotals,
                state::currencyOf,
                selectedId = editingId?.takeIf { trading },
                onEdit = { trade -> editingId = trade.id; trading = true },
                onDelete = { pendingDeleteId = it.id },
            )
            item(key = "end") { ListEnd() }
        }
    }

    if (trading && (editingId == null || editing != null)) key(editing?.id) {
        val target = editing
        TradeForm(
            state = state,
            searchEtfs = viewModel::searchEtfs,
            addSecurity = viewModel::addSecurity,
            onSave = { if (target != null) viewModel.updateTrade(target.id, it) else viewModel.createTrade(it) },
            onDismiss = { trading = false; editingId = null },
            onDelete = target?.let { t -> { pendingDeleteId = t.id } },
            editing = target,
        )
    }
    pendingDelete?.let { DeleteTradeDialog(it, viewModel, onDone = { pendingDeleteId = null }) }
}

/**
 * The trades, newest first, under the day they were made, as Transactions lists its rows: the date as the day's
 * heading with the cash the day's trades moved at its end, inset past the rows it names.
 */
private fun LazyListScope.activityList(
    trades: List<Trade>,
    dayTotals: Map<String, Map<String, Long>>,
    currencyOf: (String) -> String,
    selectedId: String?,
    onEdit: (Trade) -> Unit,
    onDelete: (Trade) -> Unit,
) {
    trades.groupBy { it.occurredOn.take(10) }.forEach { (day, rows) ->
        item(key = "day:$day") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    formatLongDate(day),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    dayTotals[day].orEmpty().forEach { (currency, total) ->
                        MoneyText(total, currency = currency, tone = MoneyTone.SIGNED, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        itemsIndexed(rows, key = { _, trade -> "trade:${trade.id}" }) { index, trade ->
            TradeRow(
                trade,
                positionInGroup(index, rows.lastIndex),
                currency = currencyOf(trade.symbol),
                selected = trade.id == selectedId,
                onClick = { onEdit(trade) },
                onDelete = { onDelete(trade) },
            )
        }
    }
}
