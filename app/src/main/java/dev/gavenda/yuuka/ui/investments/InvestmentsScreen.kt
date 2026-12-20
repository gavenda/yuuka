package dev.gavenda.yuuka.ui.investments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Security
import dev.gavenda.yuuka.data.model.Trade
import dev.gavenda.yuuka.domain.Holding
import dev.gavenda.yuuka.domain.MASK
import dev.gavenda.yuuka.domain.PALETTE
import dev.gavenda.yuuka.domain.TradeKinds
import dev.gavenda.yuuka.domain.formatLocalTime
import dev.gavenda.yuuka.domain.formatLongDate
import dev.gavenda.yuuka.domain.formatPrice
import dev.gavenda.yuuka.domain.formatUnits
import dev.gavenda.yuuka.domain.isFund
import dev.gavenda.yuuka.domain.securityLabel
import dev.gavenda.yuuka.domain.tickerOf
import dev.gavenda.yuuka.domain.percentChange
import dev.gavenda.yuuka.ui.common.*
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** How many of the latest trades Investments shows; the rest are a "See all" away, on [ActivityScreen]. */
private const val RECENT_TRADES = 5

/**
 * Every PSE holding across the broker accounts: what it is worth at the last close, how far that is from what it
 * cost, what it is made of, and the latest trades behind it.
 */
@Composable
fun InvestmentsScreen(onOpenHolding: (String) -> Unit, onOpenActivity: () -> Unit, modifier: Modifier = Modifier, viewModel: InvestmentsViewModel = koinViewModel()) {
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
    val held = state.held

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        modifier = modifier,
        topBar = { ScreenTopBar(title = stringResource(R.string.destination_investments)) },
        floatingActionButton = {
            ScreenFab(
                label = stringResource(R.string.investments_new_trade),
                icon = R.drawable.add_48px,
                onClick = { editingId = null; trading = true },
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
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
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

            // There is no rate between currencies, so an ETF in dollars is added up beside the pesos, never into them.
            val totals = state.totals
            val lead = totals.first()

            item(key = "value") {
                StatCard(
                    label = stringResource(R.string.investments_market_value),
                    amount = lead.marketValue,
                    currency = lead.currency,
                    hero = true,
                    watermark = true,
                    caption = state.pricesAsOf?.let { asOf ->
                        stringResource(
                            R.string.investments_as_of,
                            displayMoney(lead.costBasis, lead.currency),
                            LocalDate.parse(asOf).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                        )
                    },
                )
            }
            totals.drop(1).forEach { total ->
                item(key = "value:${total.currency}") {
                    StatCard(
                        label = stringResource(R.string.investments_market_value_in, total.currency),
                        amount = total.marketValue,
                        currency = total.currency,
                        modifier = Modifier.padding(top = 8.dp),
                        caption = stringResource(R.string.investments_cost_of, displayMoney(total.costBasis, total.currency)),
                    )
                }
            }
            item(key = "gains") {
                Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GainCard(
                            stringResource(R.string.investments_unrealised),
                            totals.map { Triple(it.currency, it.unrealised, percentChange(it.unrealised, it.costBasis)) },
                            Modifier.weight(1f).fillMaxHeight(),
                        )
                        GainCard(
                            stringResource(R.string.investments_today),
                            totals.map { Triple(it.currency, it.dayChange, percentChange(it.dayChange, it.marketValue - it.dayChange)) },
                            Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                    Row(modifier = Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GainCard(
                            stringResource(R.string.investments_realised),
                            state.realisedThisYear.map { (currency, amount) -> Triple(currency, amount, null) },
                            Modifier.weight(1f).fillMaxHeight(),
                        )
                        GainCard(
                            stringResource(R.string.investments_dividends),
                            state.dividendsThisYear.map { (currency, amount) -> Triple(currency, amount, null) },
                            Modifier.weight(1f).fillMaxHeight(),
                            tone = MoneyTone.SIGNED,
                        )
                    }
                }
            }
            if (held.isNotEmpty()) item(key = "allocation") { AllocationCard(held, totals.map { it.currency }, Modifier.padding(top = 8.dp)) }
            holdingsList(held, state.securitiesBySymbol, onOpenHolding)
            item(key = "activity-header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.investments_activity),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    TextButton(onClick = onOpenActivity) { Text(stringResource(R.string.investments_see_all)) }
                }
            }
            val recent = state.trades.take(RECENT_TRADES)
            itemsIndexed(recent, key = { _, trade -> "trade:${trade.id}" }) { index, trade ->
                TradeRow(
                    trade,
                    positionInGroup(index, recent.lastIndex),
                    currency = state.currencyOf(trade.symbol),
                    onClick = { editingId = trade.id; trading = true },
                    onDelete = { pendingDeleteId = trade.id },
                    selected = trading && trade.id == editingId,
                    showDate = true,
                )
            }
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

/** The holdings under the broker account that holds them, each account with what it comes to. Its cash is on Accounts. */
private fun LazyListScope.holdingsList(holdings: List<Holding>, securities: Map<String, Security>, onOpen: (String) -> Unit) {
    holdings.groupBy { it.position.accountId }.forEach { (accountId, rows) ->
        val first = rows.first()
        item(key = "account:$accountId") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(first.accountName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                MoneyText(rows.sumOf { it.marketValue }, currency = first.currency, style = MaterialTheme.typography.titleMedium)
            }
        }
        itemsIndexed(rows, key = { _, holding -> "holding:$accountId:${holding.symbol}" }) { index, holding ->
            HoldingRow(
                holding,
                securities[holding.symbol]?.provider,
                positionInGroup(index, rows.lastIndex),
                onClick = { onOpen(holding.symbol) },
            )
        }
    }
}

/** A gain a currency at a time: each figure in its currency, with the share it is where there is one. */
@Composable
private fun GainCard(
    label: String,
    figures: List<Triple<String, Long, String?>>,
    modifier: Modifier = Modifier,
    tone: MoneyTone = MoneyTone.SIGNED_ALERT,
) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelSmall)
            figures.forEach { (currency, amount, percent) ->
                MoneyText(
                    amount,
                    currency = currency,
                    tone = tone,
                    explicit = amount != 0L && tone == MoneyTone.SIGNED_ALERT,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (percent != null) Text(percent, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** The colours allocation slices take in turn: the brand's three, their containers, then the CVD-safe palette. */
@Composable
private fun sliceColors(): List<Color> {
    val scheme = MaterialTheme.colorScheme
    val brand = listOf(scheme.primary, scheme.secondary, scheme.tertiary, scheme.primaryContainer, scheme.secondaryContainer, scheme.tertiaryContainer)
    return brand + PALETTE.map { harmonisedColor(it.light, scheme.primary) }
}

/**
 * A bar a currency split by what each stock, fund or ETF is worth, largest first, and a legend of the shares it is:
 * a share of pesos and dollars together means nothing.
 */
@Composable
private fun AllocationCard(holdings: List<Holding>, currencies: List<String>, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.investments_allocation), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            currencies.forEach { currency ->
                if (currencies.size > 1) {
                    Text(currency, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AllocationBar(holdings.filter { it.currency == currency })
            }
        }
    }
}

@Composable
private fun AllocationBar(holdings: List<Holding>) {
    val bySymbol = holdings.groupBy { it.symbol }.mapValues { (_, rows) -> rows.sumOf { it.marketValue } }.entries.sortedByDescending { it.value }
    val total = bySymbol.sumOf { it.value }.coerceAtLeast(1)
    val colors = sliceColors()
    run {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(16.dp).clip(CircleShape).clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                bySymbol.forEachIndexed { index, (_, value) ->
                    if (value > 0) Box(Modifier.weight(value.toFloat() / total).fillMaxHeight().background(colors[index % colors.size]))
                }
            }
            bySymbol.chunked(2).forEachIndexed { row, pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    pair.forEachIndexed { column, (symbol, value) ->
                        val index = row * 2 + column
                        val name = holdings.first { it.symbol == symbol }.name
                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(10.dp).background(colors[index % colors.size], CircleShape))
                            Text(
                                securityLabel(symbol, name),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text("%.1f%%".format(value * 100.0 / total), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** A count of shares or units, masked with the amounts: how many someone holds gives the magnitude away as well. */
@Composable
internal fun unitsText(units: Long): String {
    val hidden = LocalAmountsHidden.current
    return if (hidden) MASK else formatUnits(units)
}

/** How many at what: `100 sh · ₱118.00`, a fund's `5.1483 units · ₱1,942.3725`, a dividend's or a distribution's a share or a unit. */
@Composable
internal fun quantityLine(symbol: String, kind: String, units: Long, priceE4: Long, currency: String = "PHP"): String {
    val fund = isFund(symbol)
    val line = when {
        kind == TradeKinds.DIVIDEND && fund -> R.string.investments_distribution_line
        kind == TradeKinds.DIVIDEND -> R.string.investments_dividend_line
        fund -> R.string.investments_units_at
        else -> R.string.investments_shares_at
    }
    return stringResource(line, unitsText(units), formatPrice(priceE4, currency))
}

/** A stock's or an ETF's row leads with its ticker over its name; a fund's with its name over the trust entity that runs it. */
@Composable
private fun HoldingRow(holding: Holding, provider: String?, position: ItemPosition, onClick: () -> Unit) {
    GroupedItem(position = position, modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (holding.fund) holding.name else tickerOf(holding.symbol),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (holding.fund) provider.orEmpty() else holding.name,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    quantityLine(holding.symbol, TradeKinds.BUY, holding.units, holding.priceE4, holding.currency),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MoneyText(holding.marketValue, currency = holding.currency, style = MaterialTheme.typography.titleMedium)
                MoneyText(holding.unrealised, currency = holding.currency, tone = MoneyTone.SIGNED_ALERT, explicit = true, style = MaterialTheme.typography.bodySmall)
                Text(percentChange(holding.unrealised, holding.costBasis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * The company's logo as PSE Edge shows it, or [SymbolBadge] without one or while it cannot be loaded. The
 * logos are mostly JPEGs on white, so each stands on a white card of its own rather than on the theme's
 * surface, where a dark one would read as a white box. Mirrors `StockLogo.vue`.
 */
@Composable
internal fun StockLogo(symbol: String, name: String, logoUrl: String?) {
    var failed by remember(logoUrl) { mutableStateOf(false) }
    if (logoUrl == null || failed) {
        SymbolBadge(securityLabel(symbol, name), size = 56)
        return
    }
    Box(
        modifier = Modifier.clip(MaterialTheme.shapes.large).background(Color.White).padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(logoUrl).crossfade(true).build(),
            contentDescription = stringResource(R.string.investments_logo, name),
            modifier = Modifier.heightIn(max = 64.dp).widthIn(max = 220.dp),
            contentScale = ContentScale.Fit,
            onError = { failed = true },
        )
    }
}

/** The ticker's (or a fund's name's) first letters on a tonal circle, standing in for a logo the PSE does not hand out. */
@Composable
internal fun SymbolBadge(symbol: String, size: Int = 40) {
    Box(
        modifier = Modifier.size(size.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(
            symbol.take(2),
            style = if (size >= 48) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            textAlign = TextAlign.Center,
        )
    }
}

/** The word for a trade: a fund's are a subscription, a redemption and a distribution. */
@Composable
internal fun tradeKindLabel(kind: String, symbol: String): String = stringResource(
    when {
        isFund(symbol) && kind == TradeKinds.BUY -> R.string.investments_trade_subscribe
        isFund(symbol) && kind == TradeKinds.SELL -> R.string.investments_trade_redeem
        isFund(symbol) -> R.string.investments_trade_distribution
        kind == TradeKinds.BUY -> R.string.investments_trade_buy
        kind == TradeKinds.SELL -> R.string.investments_trade_sell
        else -> R.string.investments_trade_dividend
    },
)

/**
 * A trade's own row, laid out as a transaction's: what it was as the headline, the account and the time under it, and
 * at the end the cash it moved over how many shares at what. Under a day's heading the day goes without saying; where the rows
 * stand under no day (a stock's own screen, [showDate]), it leads the time. Pressing it edits it.
 */
@Composable
internal fun TradeRow(
    trade: Trade,
    position: ItemPosition,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    /** What the trade's cash and price are in: its security's currency. */
    currency: String = "PHP",
    selected: Boolean = false,
    showSymbol: Boolean = true,
    showDate: Boolean = false,
) {
    val use24Hour = rememberUse24Hour()
    val time = timeOf(trade.occurredOn)?.let { formatLocalTime(it, use24Hour) }
    val whenMade = if (showDate) {
        formatLongDate(trade.occurredOn) + (time?.let { ", $it" } ?: "")
    } else {
        time
    }
    val deleteLabel = stringResource(R.string.cd_delete_item, "${securityLabel(trade.symbol, trade.name)} ${tradeKindLabel(trade.kind, trade.symbol)}")
    SwipeToRevealActions(
        modifier = Modifier.fillMaxWidth(),
        accessibilityActions = listOf(CustomAccessibilityAction(deleteLabel) { onDelete(); true }),
        actions = {
            ActionIconButton(ActionIcon.DELETE, deleteLabel, onDelete, danger = true)
        },
    ) {
        GroupedItem(position = position, modifier = Modifier.fillMaxWidth(), onClick = onClick, selected = selected) {
            val secondaryColor = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val kind = tradeKindLabel(trade.kind, trade.symbol)
                    Text(
                        if (showSymbol) "$kind · ${securityLabel(trade.symbol, trade.name)}" else kind,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(trade.accountName.orEmpty(), style = MaterialTheme.typography.bodySmall, color = secondaryColor)
                    whenMade?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = secondaryColor) }
                }
                // The cash at the end with how many at what under it, where a transaction keeps its running balance.
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // A buy or sell only turns cash into shares or units and back; a dividend is income.
                    MoneyText(
                        trade.amount,
                        currency = currency,
                        tone = when {
                            selected -> MoneyTone.NEUTRAL
                            trade.kind == TradeKinds.DIVIDEND -> MoneyTone.SIGNED
                            else -> MoneyTone.TRANSFER
                        },
                        explicit = true,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        quantityLine(trade.symbol, trade.kind, trade.units, trade.price, currency),
                        style = MaterialTheme.typography.bodySmall,
                        color = secondaryColor,
                    )
                }
            }
        }
    }
}

/**
 * Asks before deleting a trade, which takes its cash with it; a buy a later sell depends on cannot go, and the
 * dialog says so instead of offering to.
 */
@Composable
internal fun DeleteTradeDialog(trade: Trade, viewModel: InvestmentsViewModel, onDone: () -> Unit) {
    val busy = rememberBusyState()
    val snackbarHostState = LocalSnackbarHostState.current
    val deletedMessage = stringResource(R.string.investments_trade_deleted)
    if (!viewModel.canDelete(trade.id)) {
        AlertDialog(
            onDismissRequest = onDone,
            icon = { Icon(androidx.compose.ui.res.painterResource(R.drawable.block_48px), contentDescription = null) },
            title = { Text(stringResource(R.string.investments_delete_trade_blocked_title)) },
            text = {
                Text(
                    stringResource(
                        if (isFund(trade.symbol)) R.string.investments_delete_trade_blocked_fund_body else R.string.investments_delete_trade_blocked_body,
                        securityLabel(trade.symbol, trade.name),
                    ),
                )
            },
            confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.action_ok)) } },
        )
        return
    }
    ConfirmDeleteDialog(
        title = stringResource(
            R.string.investments_delete_trade_title,
            tradeKindLabel(trade.kind, trade.symbol).lowercase(),
            securityLabel(trade.symbol, trade.name),
        ),
        body = stringResource(R.string.investments_delete_trade_body, trade.accountName.orEmpty()),
        deleting = busy.isBusy("delete"),
        onConfirm = { busy.run("delete", snackbarHostState, successMessage = deletedMessage, onSuccess = onDone) { viewModel.deleteTrade(trade.id) } },
        onDismiss = onDone,
    )
}
