package dev.gavenda.yuuka.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Account
import dev.gavenda.yuuka.data.model.CategoryBreakdown
import dev.gavenda.yuuka.data.model.PayeeSpend
import dev.gavenda.yuuka.data.model.Subscription
import dev.gavenda.yuuka.domain.AmountVisibility
import dev.gavenda.yuuka.domain.BudgetHealth
import dev.gavenda.yuuka.domain.BudgetPace
import dev.gavenda.yuuka.domain.InvestmentSummary
import dev.gavenda.yuuka.domain.percentChange
import dev.gavenda.yuuka.domain.isFund
import dev.gavenda.yuuka.domain.securityLabel
import dev.gavenda.yuuka.domain.formatLongDate
import dev.gavenda.yuuka.domain.statusColor
import dev.gavenda.yuuka.ui.common.MoneyText
import dev.gavenda.yuuka.ui.common.MoneyTone
import dev.gavenda.yuuka.ui.common.harmonisedColor
import org.koin.compose.koinInject
import kotlin.math.roundToInt

/**
 * The categories behind the "Over budget" figure, the furthest over first. Each bar is what was spent: the
 * category's colour as far as the plan reached, then the overrun in the error colour, the words beside it
 * saying the same so the colour is never alone. Mirrors `OverBudgetCard.vue`.
 */
@Composable
private fun CardTitleRow(title: String, clickable: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (clickable) {
            Icon(
                painterResource(R.drawable.keyboard_arrow_right_48px),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun OverBudgetCard(
    entries: List<CategoryBreakdown>,
    currency: String,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    val visibility = koinInject<AmountVisibility>()
    val body: @Composable ColumnScope.() -> Unit = {
        Column(modifier = Modifier.padding(20.dp)) {
            CardTitleRow(stringResource(R.string.dashboard_over_budget), clickable = onOpen != null)

            Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                entries.forEach { entry ->
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                entry.name,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(R.string.amount_over, visibility.displayMoney(-entry.remaining, currency)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        OverrunBar(entry, modifier = Modifier.padding(top = 4.dp))
                        Text(
                            stringResource(
                                R.string.dashboard_spent_of_planned,
                                visibility.displayMoney(entry.actual, currency),
                                visibility.displayMoney(entry.planned, currency),
                            ),
                            modifier = Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    if (onOpen != null) {
        Card(onClick = onOpen, modifier = modifier.fillMaxWidth(), content = body)
    } else {
        Card(modifier = modifier.fillMaxWidth(), content = body)
    }
}

/** The plan and the overrun as two lengths of one 8dp bar, 4dp apart — Material's linear indicator's gap. */
@Composable
private fun OverrunBar(entry: CategoryBreakdown, modifier: Modifier = Modifier) {
    val overrun = entry.actual - entry.planned
    Row(modifier = modifier.fillMaxWidth().height(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.weight(entry.planned.toFloat()).fillMaxHeight()
                .background(harmonisedColor(entry.color, MaterialTheme.colorScheme.primary), CircleShape),
        )
        Box(Modifier.weight(overrun.toFloat()).widthIn(min = 8.dp).fillMaxHeight().background(MaterialTheme.colorScheme.error, CircleShape))
    }
}

/**
 * How the month stands against its plans: the expense budget used, with a mark where the month has got to
 * while it runs, and the income received against what was planned. Each is left out without a plan to be
 * measured against, and the card with them. Mirrors `PlanCard.vue`.
 */
@Composable
internal fun PlanCard(
    pace: BudgetPace?,
    income: Long,
    plannedIncome: Long,
    incomePercent: Int?,
    currency: String,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    val visibility = koinInject<AmountVisibility>()
    val body: @Composable ColumnScope.() -> Unit = {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            CardTitleRow(stringResource(R.string.dashboard_against_plan), clickable = onOpen != null)

            if (pace != null) {
                PlanMeter(
                    label = stringResource(R.string.dashboard_budget_used),
                    percent = pace.percent,
                    color = statusColor(pace.health),
                    marker = pace.day?.let { it.toFloat() / pace.days },
                    lines = listOf(
                        stringResource(R.string.dashboard_spent_of_planned, visibility.displayMoney(pace.spent, currency), visibility.displayMoney(pace.planned, currency)),
                        when {
                            pace.health == BudgetHealth.CRITICAL -> stringResource(R.string.dashboard_pace_past)
                            pace.day == null -> stringResource(R.string.dashboard_pace_within)
                            pace.health == BudgetHealth.WARNING -> stringResource(R.string.dashboard_pace_ahead, pace.day, pace.days)
                            else -> stringResource(R.string.dashboard_pace_keeping, pace.day, pace.days)
                        },
                    ),
                )
            }

            if (incomePercent != null) {
                PlanMeter(
                    label = stringResource(R.string.dashboard_income_received),
                    percent = incomePercent,
                    color = MaterialTheme.colorScheme.primary,
                    lines = listOf(stringResource(R.string.dashboard_spent_of_planned, visibility.displayMoney(income, currency), visibility.displayMoney(plannedIncome, currency))),
                )
            }
        }
    }
    if (onOpen != null) {
        Card(onClick = onOpen, modifier = modifier.fillMaxWidth(), content = body)
    } else {
        Card(modifier = modifier.fillMaxWidth(), content = body)
    }
}

/**
 * One figure against its plan: the label and the share, Material's linear indicator filled as far as the share
 * (full past 100), an optional [marker] standing across it at a fraction of the way, and the [lines] under it.
 */
@Composable
private fun PlanMeter(label: String, percent: Int, color: Color, lines: List<String>, marker: Float? = null) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("$percent%", style = MaterialTheme.typography.bodyMedium)
        }
        BoxWithConstraints(modifier = Modifier.padding(top = 6.dp).fillMaxWidth().height(16.dp), contentAlignment = Alignment.CenterStart) {
            LinearProgressIndicator(
                progress = { (percent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = color,
                drawStopIndicator = {},
            )
            if (marker != null) {
                Box(
                    Modifier.offset(x = (maxWidth - 2.dp) * marker.coerceIn(0f, 1f)).width(2.dp).fillMaxHeight()
                        .background(MaterialTheme.colorScheme.onSurface, CircleShape),
                )
            }
        }
        lines.forEach { line ->
            Text(line, modifier = Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Every account in use with its balance, under its type, each in the currency it holds. Net worth adds them
 * as they stand, so when they hold more than one currency the card says so rather than let the total pass for
 * one currency's figure. Mirrors `AccountsCard.vue`.
 */
@Composable
internal fun AccountsCard(
    groups: List<Pair<String, List<Account>>>,
    mixed: Boolean,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    val body: @Composable ColumnScope.() -> Unit = {
        Column(modifier = Modifier.padding(20.dp)) {
            CardTitleRow(stringResource(R.string.dashboard_accounts), clickable = onOpen != null)

            groups.forEach { (type, accounts) ->
                if (type.isNotEmpty()) {
                    Text(
                        type,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                accounts.forEach { account ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            account.name,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        MoneyText(account.balance, currency = account.currency, tone = MoneyTone.SIGNED_ALERT, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (mixed) {
                Text(
                    stringResource(R.string.dashboard_mixed_currencies),
                    modifier = Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (onOpen != null) {
        Card(onClick = onOpen, modifier = modifier.fillMaxWidth(), content = body)
    } else {
        Card(modifier = modifier.fillMaxWidth(), content = body)
    }
}

/**
 * The subscriptions still to post this month, the soonest first, and what they come to — signed like the
 * amounts, in the display currency, added up as they stand like the Subscriptions screen's monthly total.
 * Mirrors `StillToPostCard.vue`.
 */
@Composable
internal fun StillToPostCard(
    subscriptions: List<Subscription>,
    currency: String,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    val visibility = koinInject<AmountVisibility>()
    val total = subscriptions.sumOf { it.amount }
    val scheme = MaterialTheme.colorScheme
    val colors = CardDefaults.cardColors(containerColor = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer)
    val body: @Composable ColumnScope.() -> Unit = {
        Column(modifier = Modifier.padding(20.dp)) {
            CardTitleRow(stringResource(R.string.dashboard_still_to_post), clickable = onOpen != null)
            Text(
                pluralStringResource(R.plurals.dashboard_still_to_post_summary, subscriptions.size, visibility.displayMoney(total, currency), subscriptions.size),
                style = MaterialTheme.typography.bodySmall,
            )

            Column(modifier = Modifier.padding(top = 8.dp)) {
                subscriptions.forEach { subscription ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                subscription.payee,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                formatLongDate(subscription.nextRunOn),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onTertiaryContainer.copy(alpha = 0.72f),
                            )
                        }
                        MoneyText(subscription.amount, currency = currency, tone = MoneyTone.NEUTRAL, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
    if (onOpen != null) {
        Card(onClick = onOpen, modifier = modifier.fillMaxWidth(), colors = colors, content = body)
    } else {
        Card(modifier = modifier.fillMaxWidth(), colors = colors, content = body)
    }
}

/**
 * Who the month's spending went to, the most first: one series, so every bar is the primary colour and the
 * title names it. Each says its amount and how many times in words. Mirrors `TopPayeesCard.vue`.
 */
@Composable
internal fun TopPayeesCard(payees: List<PayeeSpend>, currency: String, modifier: Modifier = Modifier) {
    val visibility = koinInject<AmountVisibility>()
    val largest = payees.maxOfOrNull { it.amount } ?: 0L

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(stringResource(R.string.dashboard_top_payees), style = MaterialTheme.typography.titleLarge)

            Column(modifier = Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                payees.forEach { payee ->
                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                payee.payee,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                pluralStringResource(R.plurals.dashboard_payee_times, payee.count, visibility.displayMoney(payee.amount, currency), payee.count),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { if (largest > 0) (payee.amount.toFloat() / largest).coerceIn(0f, 1f) else 0f },
                            modifier = Modifier.padding(top = 4.dp).fillMaxWidth().height(8.dp),
                            drawStopIndicator = {},
                        )
                    }
                }
            }
        }
    }
}

/**
 * The planned categories still within their plan but spending it faster than the month is passing: each one's
 * share used, with the mark where the month has got to, so the bar running past the mark is the warning.
 * Mirrors `AheadOfPaceCard.vue`.
 */
@Composable
internal fun AheadOfPaceCard(
    entries: List<CategoryBreakdown>,
    day: Int,
    days: Int,
    currency: String,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    val visibility = koinInject<AmountVisibility>()
    val body: @Composable ColumnScope.() -> Unit = {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column {
                CardTitleRow(stringResource(R.string.dashboard_ahead_of_pace), clickable = onOpen != null)
                Text(
                    stringResource(R.string.dashboard_day_of, day, days),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            entries.forEach { entry ->
                PlanMeter(
                    label = entry.name,
                    percent = (entry.actual.toDouble() / entry.planned * 100).roundToInt(),
                    color = statusColor(BudgetHealth.WARNING),
                    marker = day.toFloat() / days,
                    lines = listOf(
                        stringResource(R.string.dashboard_spent_of_planned, visibility.displayMoney(entry.actual, currency), visibility.displayMoney(entry.planned, currency)),
                    ),
                )
            }
        }
    }
    if (onOpen != null) {
        Card(onClick = onOpen, modifier = modifier.fillMaxWidth(), content = body)
    } else {
        Card(modifier = modifier.fillMaxWidth(), content = body)
    }
}

/**
 * The holdings at their latest close: what they are worth, what they have gained since bought and on the day,
 * and the largest stocks. What is held in another currency than the display currency is said under it, a line a
 * currency, never added in. Pressing it opens Investments. Mirrors `InvestmentsCard.vue`.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun InvestmentsCard(summary: InvestmentSummary, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme

    Card(onClick = onOpen, modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp)) {
            CardTitleRow(stringResource(R.string.destination_investments), clickable = true)
            summary.asOf?.let {
                Text(
                    stringResource(R.string.dashboard_prices_as_of, formatLongDate(it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            MoneyText(
                summary.marketValue,
                modifier = Modifier.padding(top = 12.dp),
                currency = summary.currency,
                style = MaterialTheme.typography.headlineMediumEmphasized,
            )
            summary.others.forEach { other ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MoneyText(other.marketValue, currency = other.currency, style = MaterialTheme.typography.titleMedium)
                    Text("·", style = MaterialTheme.typography.bodyMedium)
                    MoneyText(
                        other.unrealised,
                        currency = other.currency,
                        tone = MoneyTone.SIGNED_ALERT,
                        explicit = other.unrealised != 0L,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(percentChange(other.unrealised, other.costBasis), style = MaterialTheme.typography.bodyMedium)
                }
            }

            Row(modifier = Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Gain(
                    stringResource(R.string.investments_unrealised),
                    summary.unrealised,
                    percentChange(summary.unrealised, summary.costBasis),
                    summary.currency,
                    Modifier.weight(1f),
                )
                Gain(
                    stringResource(R.string.investments_today),
                    summary.dayChange,
                    percentChange(summary.dayChange, summary.marketValue - summary.dayChange),
                    summary.currency,
                    Modifier.weight(1f),
                )
            }

            Text(
                stringResource(R.string.dashboard_largest_holdings),
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
            summary.largest.forEach { stock ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // A fund is its name alone: its symbol means nothing to anyone.
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            securityLabel(stock.symbol, stock.name),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!isFund(stock.symbol)) {
                            Text(
                                stock.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    MoneyText(stock.marketValue, currency = stock.currency, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** A gain's label, its signed amount, and the share it is of what it was measured from. */
@Composable
private fun Gain(label: String, amount: Long, percent: String, currency: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MoneyText(amount, currency = currency, tone = MoneyTone.SIGNED_ALERT, explicit = amount != 0L, style = MaterialTheme.typography.titleMedium)
        Text(percent, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
