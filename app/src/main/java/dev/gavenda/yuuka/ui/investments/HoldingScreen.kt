package dev.gavenda.yuuka.ui.investments

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.PricePoint
import dev.gavenda.yuuka.data.model.Trade
import dev.gavenda.yuuka.domain.Holding
import dev.gavenda.yuuka.domain.Position
import dev.gavenda.yuuka.domain.formatLongDate
import dev.gavenda.yuuka.domain.formatPrice
import dev.gavenda.yuuka.domain.securityLabel
import dev.gavenda.yuuka.domain.percentChange
import dev.gavenda.yuuka.ui.common.*
import org.koin.compose.viewmodel.koinViewModel
import java.time.LocalDate

/** How far back the price chart looks. */
private enum class PriceRange(val months: Long, val label: Int) {
    MONTH(1, R.string.investments_price_range_1m),
    QUARTER(3, R.string.investments_price_range_3m),
    YEAR(12, R.string.investments_price_range_1y),
}

/**
 * One stock, across every broker account that holds it: its last close and the day's move, its closes over a
 * month, a quarter or a year, the position in it and the trades that built it. Opened from Investments, beside
 * it where the page has room.
 */
@Composable
fun HoldingScreen(symbol: String, modifier: Modifier = Modifier, viewModel: InvestmentsViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prices by remember(symbol) { viewModel.prices(symbol) }.collectAsStateWithLifecycle(emptyList())
    LaunchedEffect(symbol) { viewModel.refreshPrices(symbol) }

    var range by rememberSaveable { mutableStateOf(PriceRange.QUARTER) }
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

    val holding = remember(state, symbol) { combined(symbol, state.holdings) }
    val trades = state.trades.filter { it.symbol == symbol }
    val title = securityLabel(symbol, holding?.name ?: state.securitiesBySymbol[symbol]?.name ?: "")

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        modifier = modifier,
        topBar = { DetailTopBar(title = title, actions = { AmountVisibilityAction() }) },
        floatingActionButton = {
            if (holding != null) {
                ScreenFab(
                    label = stringResource(R.string.investments_new_trade),
                    icon = R.drawable.add_48px,
                    onClick = { editingId = null; trading = true },
                )
            }
        },
    ) { padding ->
        if (holding == null) {
            Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (!state.loaded) {
                    CircularWavyProgressIndicator()
                } else {
                    Text(
                        stringResource(R.string.investments_holding_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Scaffold
        }
        val dayMove = holding.priceE4 - holding.previousCloseE4
        // The latest close joins the history when the history has not caught up with it yet.
        val closes = remember(prices, holding.priceE4, holding.asOf) {
            val asOf = holding.asOf
            if (asOf != null && prices.none { it.day >= asOf }) prices + PricePoint(asOf, holding.priceE4) else prices
        }
        val from = LocalDate.now().minusMonths(range.months).toString()

        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
        ) {
            item(key = "header") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    StockLogo(holding.symbol, holding.name, state.securitiesBySymbol[holding.symbol]?.logoUrl)
                    Text(
                        holding.name,
                        modifier = Modifier.padding(top = 16.dp),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                    )
                    // Who runs a fund and what it invests in, under its name.
                    state.securitiesBySymbol[holding.symbol]?.takeIf { holding.fund }?.let { fund ->
                        val line = listOfNotNull(fund.provider, fund.classification).joinToString(" · ")
                        if (line.isNotEmpty()) {
                            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                    }
                    Text(formatPrice(holding.priceE4, holding.currency), style = MaterialTheme.typography.headlineMediumEmphasized)
                    if (holding.changeBp != null) {
                        val movePrefix = when {
                            dayMove > 0 -> "+"
                            dayMove < 0 -> "−"
                            else -> ""
                        }
                        Text(
                            stringResource(
                                R.string.investments_today_change,
                                movePrefix + formatPrice(kotlin.math.abs(dayMove), holding.currency),
                                "%+.2f%%".format(holding.changeBp / 100.0),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = when {
                                dayMove > 0 -> MaterialTheme.colorScheme.primary
                                dayMove < 0 -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
            item(key = "chart") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        val shown = closes.filter { it.day >= from }
                        if (shown.size >= 2) {
                            PriceChart(securityLabel(symbol, holding.name), shown, holding.currency)
                        } else {
                            Text(
                                stringResource(R.string.investments_prices_gathering),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp),
                            )
                        }
                        ConnectedButtonGroup(
                            options = PriceRange.entries,
                            selected = range,
                            onSelect = { range = it },
                            label = { stringResource(it.label) },
                        )
                    }
                }
            }
            item(key = "position") { PositionCard(holding) }
            item(key = "trades-header") {
                Text(
                    stringResource(R.string.investments_trades),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
                )
            }
            itemsIndexed(trades, key = { _, trade -> trade.id }) { index, trade ->
                TradeRow(
                    trade,
                    positionInGroup(index, trades.lastIndex),
                    currency = state.currencyOf(trade.symbol),
                    onClick = { editingId = trade.id; trading = true },
                    onDelete = { pendingDeleteId = trade.id },
                    selected = trading && trade.id == editingId,
                    showSymbol = false,
                    showDate = true,
                )
            }
        }
    }

    if (trading && (editingId == null || editing != null)) key(editing?.id) {
        val target = editing
        val account = holding?.let { state.held.firstOrNull { it.symbol == symbol }?.position?.accountId }
        TradeForm(
            state = state,
            searchEtfs = viewModel::searchEtfs,
            addSecurity = viewModel::addSecurity,
            onSave = { if (target != null) viewModel.updateTrade(target.id, it) else viewModel.createTrade(it) },
            onDismiss = { trading = false; editingId = null },
            onDelete = target?.let { t -> { pendingDeleteId = t.id } },
            editing = target,
            initialSymbol = symbol,
            initialAccount = account,
        )
    }
    pendingDelete?.let { DeleteTradeDialog(it, viewModel, onDone = { pendingDeleteId = null }) }
}

/** The security's positions in every account, added together. */
private fun combined(symbol: String, holdings: List<Holding>): Holding? {
    val rows = holdings.filter { it.symbol == symbol }
    val first = rows.firstOrNull() ?: return null
    return first.copy(
        position = Position(
            accountId = "",
            symbol = symbol,
            units = rows.sumOf { it.units },
            costBasis = rows.sumOf { it.costBasis },
            realised = rows.sumOf { it.position.realised },
            dividends = rows.sumOf { it.position.dividends },
        ),
        accountName = rows.joinToString { it.accountName },
    )
}

/** The position as figures, one a row: what is held, what it cost and what it has made. */
@Composable
private fun PositionCard(holding: Holding) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(R.string.investments_position),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 4.dp).semantics { heading() },
            )
            FigureRow(stringResource(if (holding.fund) R.string.investments_units else R.string.investments_shares)) {
                Text(unitsText(holding.units), style = MaterialTheme.typography.bodyLarge)
            }
            if (holding.units > 0) {
                FigureRow(stringResource(R.string.investments_average_cost)) { Text(formatPrice(holding.avgCostE4, holding.currency), style = MaterialTheme.typography.bodyLarge) }
            }
            FigureRow(stringResource(R.string.investments_cost_basis)) { MoneyText(holding.costBasis, currency = holding.currency, style = MaterialTheme.typography.bodyLarge) }
            FigureRow(stringResource(R.string.investments_market_value)) { MoneyText(holding.marketValue, currency = holding.currency, style = MaterialTheme.typography.bodyLarge) }
            HorizontalDivider()
            FigureRow(stringResource(R.string.investments_unrealised_gain), percentChange(holding.unrealised, holding.costBasis)) {
                MoneyText(holding.unrealised, currency = holding.currency, tone = MoneyTone.SIGNED_ALERT, explicit = holding.unrealised != 0L, style = MaterialTheme.typography.bodyLarge)
            }
            FigureRow(stringResource(R.string.investments_realised_gain)) {
                MoneyText(holding.position.realised, currency = holding.currency, tone = MoneyTone.SIGNED_ALERT, explicit = holding.position.realised != 0L, style = MaterialTheme.typography.bodyLarge)
            }
            FigureRow(stringResource(if (holding.fund) R.string.investments_distributions_received else R.string.investments_dividends_received)) {
                MoneyText(holding.position.dividends, currency = holding.currency, tone = MoneyTone.SIGNED, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun FigureRow(label: String, caption: String? = null, value: @Composable () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (caption != null) Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        value()
    }
}

/**
 * Closing prices as one 2dp line with a soft fill beneath, primary when the range ends higher than it began and
 * error when lower, and the range's high and low named at the side. Prices are public, so nothing is masked.
 */
@Composable
private fun PriceChart(symbol: String, points: List<PricePoint>, currency: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val closes = remember(points) { points.map { it.close } }
    val delta = closes.last() - closes.first()
    val line = when {
        delta > 0 -> scheme.primary
        delta < 0 -> scheme.error
        else -> scheme.onSurfaceVariant
    }
    val high = closes.max()
    val low = closes.min()
    val span = (high - low).coerceAtLeast(1).toFloat()
    val pct = percentChange(delta, closes.first())
    val highLabel = stringResource(R.string.investments_chart_high, formatPrice(high, currency))
    val lowLabel = stringResource(R.string.investments_chart_low, formatPrice(low, currency))
    val baseDescription = stringResource(R.string.investments_price_chart, symbol)
    val description = "$baseDescription, $pct, $highLabel, $lowLabel"
    val prevDayLabel = stringResource(R.string.cd_previous_day)
    val nextDayLabel = stringResource(R.string.cd_next_day)
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val activePoint = selected?.let { points.getOrNull(it) }
    val selectedState = activePoint?.let { "${formatLongDate(it.day)}, ${formatPrice(it.close, currency)}" }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (activePoint != null) {
                Text(
                    "${formatLongDate(activePoint.day)} · ${formatPrice(activePoint.close, currency)}",
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    color = line,
                )
            } else {
                Text(
                    pct,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    color = line,
                )
            }
            Text(highLabel, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = scheme.onSurfaceVariant)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .semantics {
                    contentDescription = description
                    if (selectedState != null) stateDescription = selectedState
                    if (points.size >= 2) {
                        customActions = buildList {
                            val idx = selected ?: points.lastIndex
                            if (selected == null || idx > 0) {
                                add(CustomAccessibilityAction(prevDayLabel) {
                                    selected = if (selected == null) idx else (idx - 1).coerceAtLeast(0)
                                    true
                                })
                            }
                            if (selected == null || idx < points.lastIndex) {
                                add(CustomAccessibilityAction(nextDayLabel) {
                                    selected = if (selected == null) idx else (idx + 1).coerceAtMost(points.lastIndex)
                                    true
                                })
                            }
                        }
                    }
                }
                .pointerInput(points) {
                    detectTapGestures { offset ->
                        if (size.width <= 0 || points.size < 2) return@detectTapGestures
                        val index = ((offset.x / size.width) * (points.size - 1) + 0.5f).toInt().coerceIn(0, points.lastIndex)
                        selected = if (selected == index) null else index
                    }
                }
                .pointerInput(points) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (size.width > 0 && points.size >= 2) {
                                selected = ((offset.x / size.width) * (points.size - 1) + 0.5f).toInt().coerceIn(0, points.lastIndex)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            if (size.width > 0 && points.size >= 2) {
                                selected = ((change.position.x / size.width) * (points.size - 1) + 0.5f).toInt().coerceIn(0, points.lastIndex)
                            }
                        },
                    )
                },
        ) {
            val step = if (closes.size > 1) size.width / (closes.size - 1) else 0f
            fun yOf(value: Long) = size.height * (1f - (value - low) / span)
            val path = Path()
            closes.forEachIndexed { index, close ->
                if (index == 0) path.moveTo(0f, yOf(close)) else path.lineTo(index * step, yOf(close))
            }
            val fill = Path().apply {
                addPath(path)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.24f), line.copy(alpha = 0f))))
            drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            val markerIndex = selected ?: closes.lastIndex
            val markerX = markerIndex * step
            val markerY = yOf(closes[markerIndex])
            if (selected != null) {
                drawLine(scheme.onSurfaceVariant.copy(alpha = 0.5f), Offset(markerX, 0f), Offset(markerX, size.height), strokeWidth = 1.dp.toPx())
            }
            drawCircle(line, if (selected != null) 5.dp.toPx() else 4.dp.toPx(), Offset(markerX, markerY))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatLongDate(points.first().day), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            Text(lowLabel, style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = scheme.onSurfaceVariant)
        }
    }
}
