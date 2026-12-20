package dev.gavenda.yuuka.ui.budget

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.CategoryBreakdown
import dev.gavenda.yuuka.data.model.IncomePlanMode
import dev.gavenda.yuuka.domain.*
import dev.gavenda.yuuka.ui.common.*
import dev.gavenda.yuuka.ui.common.SettingsGroupHeader
import kotlin.math.roundToInt
import org.koin.compose.viewmodel.koinViewModel
import androidx.compose.ui.graphics.Color
import dev.gavenda.yuuka.data.model.CategoryKind
import androidx.compose.ui.tooling.preview.Preview

@Composable
fun BudgetScreen(
    modifier: Modifier = Modifier,
    initialMonth: String? = null,
    onConsumedInitialMonth: () -> Unit = {},
    viewModel: BudgetViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(initialMonth) {
        if (initialMonth != null) {
            viewModel.setMonth(initialMonth)
            onConsumedInitialMonth()
        }
    }
    BudgetScreenContent(
        state = state,
        modifier = modifier,
        onMonthChange = viewModel::setMonth,
        onSetIncomePlan = viewModel::setIncomePlan,
        onSetBudgetAmount = viewModel::setBudgetAmount,
        onSetBudgetPercent = viewModel::setBudgetPercent,
    )
}

/** The screen itself, drawn from the state it is handed — which is what lets a preview show it without a view model. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BudgetScreenContent(
    state: BudgetUiState,
    modifier: Modifier = Modifier,
    onMonthChange: (String) -> Unit = {},
    onSetIncomePlan: suspend (Long, IncomePlanMode, Long?) -> Unit = { _, _, _ -> },
    onSetBudgetAmount: suspend (String, Long) -> Unit = { _, _ -> },
    onSetBudgetPercent: suspend (String, Double) -> Unit = { _, _ -> },
) {
    val busy = rememberBusyState()
    val snackbarHostState = LocalSnackbarHostState.current
    val isPhp = state.currency == "PHP"
    val plannedIncomeSavedMessage = stringResource(R.string.budget_income_saved)

    var incomeEditing by rememberSaveable { mutableStateOf(false) }
    var incomeMode by rememberSaveable { mutableStateOf(state.plannedIncomeMode) }
    var incomeDraft by rememberSaveable { mutableStateOf("") }
    var syncedIncomeKey by rememberSaveable { mutableStateOf<String?>(null) }

    /** What the closed field should read for [mode], from what is saved. */
    fun savedDraftFor(mode: IncomePlanMode): String =
        if (isPhp && mode == IncomePlanMode.gross) {
            state.plannedIncomeGrossAmount?.let { toDecimalString(it) } ?: ""
        } else {
            if (state.plannedIncome > 0) toDecimalString(state.plannedIncome) else ""
        }

    val currentIncomeKey = state.summary?.let { "${state.plannedIncomeMode}:${state.plannedIncome}:${state.plannedIncomeGrossAmount}:$isPhp" }
    LaunchedEffect(currentIncomeKey) {
        if (currentIncomeKey != null && currentIncomeKey != syncedIncomeKey) {
            incomeMode = state.plannedIncomeMode
            incomeDraft = savedDraftFor(state.plannedIncomeMode)
            syncedIncomeKey = currentIncomeKey
        }
    }

    val usingGross = isPhp && incomeMode == IncomePlanMode.gross
    val grossDraft = if (incomeDraft.isBlank()) 0L else (parseMoney(incomeDraft) ?: 0L).coerceAtLeast(0)
    val netPayBreakdown = if (usingGross && grossDraft > 0L) computeNetPay(grossDraft) else null

    // Scrolling down gives the page the bar's height back; the first scroll up returns it.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())

    Scaffold(
        // The shell's own Scaffold already keeps the page clear of the system bars and the bottom bar.
        contentWindowInsets = WindowInsets(0),
        modifier = modifier.appBarScroll(scrollBehavior),
        topBar = { MonthTopBar(
                month = state.month,
                onMonthChange = onMonthChange,
                scrollBehavior = scrollBehavior,
                title = stringResource(R.string.destination_budget),
            ) },
    ) { padding ->
        if (state.summary == null) {
            Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularWavyProgressIndicator()
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            // Nothing stands between the bar and the first card, so the list pads its own top.
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(R.string.planned_income_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        TextButton(
                            onClick = { incomeEditing = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            ) {
                                Text(
                                    if (usingGross) {
                                        if (grossDraft > 0) displayMoney(grossDraft, "PHP") else stringResource(R.string.set_gross_income)
                                    } else {
                                        if (state.plannedIncome > 0) displayMoney(state.plannedIncome, state.currency) else stringResource(R.string.set_income)
                                    },
                                    style = MaterialTheme.typography.headlineMediumEmphasized.copy(fontFeatureSettings = "tnum"),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                                Icon(
                                    painterResource(R.drawable.edit_48px),
                                    contentDescription = stringResource(R.string.cd_edit_planned_income),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }


                        if (isPhp) {
                            ConnectedButtonGroup(
                                options = IncomePlanMode.entries,
                                selected = incomeMode,
                                enabled = !busy.isBusy(INCOME_KEY),
                                // A switch is written as it is made. The figure on show stays and only its meaning
                                // changes — gross pay to take home from, or the amount budgeted — so switching back
                                // and forth loses nothing.
                                onSelect = { mode ->
                                    if (mode != incomeMode) {
                                        val prevMode = incomeMode
                                        val prevDraft = incomeDraft
                                        val figure = if (usingGross) grossDraft else state.plannedIncome
                                        incomeMode = mode
                                        incomeDraft = if (figure > 0) toDecimalString(figure) else ""
                                        incomeEditing = false
                                        busy.run(
                                            INCOME_KEY,
                                            snackbarHostState,
                                            successMessage = plannedIncomeSavedMessage,
                                            onError = {
                                                incomeMode = prevMode
                                                incomeDraft = prevDraft
                                            },
                                        ) {
                                            if (mode == IncomePlanMode.gross) {
                                                onSetIncomePlan(if (figure > 0) computeNetPay(figure).netPay else 0, mode, figure)
                                            } else {
                                                onSetIncomePlan(figure, mode, null)
                                            }
                                        }
                                    }
                                },
                                label = { if (it == IncomePlanMode.gross) stringResource(R.string.income_mode_gross) else stringResource(R.string.label_fixed) },
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }

                        Text(
                            if (usingGross) stringResource(R.string.gross_income_hint) else stringResource(R.string.net_income_hint),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(top = 4.dp),
                        )

                        if (netPayBreakdown != null) {
                            Text(
                                stringResource(R.string.monthly_contributions),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).semantics { heading() },
                            )
                            Column(modifier = Modifier.padding(top = 4.dp)) {
                                netPayBreakdown.contributions.forEach { contribution ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            contribution.label,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        MoneyText(contribution.amount, currency = "PHP", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }

                        if (state.incomeBreakdown.isNotEmpty()) {
                            Text(
                                stringResource(R.string.category_kind_income),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).semantics { heading() },
                            )
                            Column(modifier = Modifier.padding(top = 4.dp)) {
                                state.incomeBreakdown.forEach { entry ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            entry.name,
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        MoneyText(entry.actual, currency = state.currency, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                StatCarousel(
                    buildList {
                        add(StatItem(stringResource(R.string.label_planned), state.totalPlanned, state.currency, caption = stringResource(R.string.across_expense_categories), watermark = true))
                        add(
                            StatItem(
                                stringResource(R.string.label_spent),
                                state.totalActual,
                                state.currency,
                                caption = if (state.totalPlanned > 0) stringResource(R.string.percent_of_plan, percentOf(state.totalActual, state.totalPlanned)) else stringResource(R.string.no_plan_set),
                            ),
                        )
                        if (netPayBreakdown != null) {
                            add(
                                StatItem(
                                    stringResource(R.string.net_pay),
                                    netPayBreakdown.netPay,
                                    "PHP",
                                    caption = stringResource(R.string.used_as_planned_income),
                                ),
                            )
                        }
                        if (state.plannedIncome > 0) {
                            add(
                                StatItem(
                                    stringResource(R.string.allocated),
                                    state.totalAllocated,
                                    state.currency,
                                    caption = stringResource(R.string.planned_across_categories),
                                ),
                            )
                            add(
                                StatItem(
                                    stringResource(R.string.unallocated),
                                    state.unallocatedIncome,
                                    state.currency,
                                    // Unclamped, unlike percentOf: over-allocating reads as a negative share.
                                    caption = stringResource(
                                        R.string.percent_of_income_unallocated,
                                        (state.unallocatedIncome.toDouble() / state.plannedIncome.toDouble() * 100).roundToInt(),
                                    ),
                                    signed = true,
                                ),
                            )
                        }
                    },
                    tone = StatTone.Tertiary,
                )
            }

            if (!state.hasAnyCategories) {
                item { EmptyState(stringResource(R.string.budget_empty_title), YuukaMood.Stern, description = stringResource(R.string.budget_empty_description)) }
            }

            if (state.expenseBreakdown.isNotEmpty()) {
                item(key = "expense") {
                    BudgetSection(
                        title = stringResource(R.string.category_kind_expense),
                        entries = state.expenseBreakdown,
                        currency = state.currency,
                        plannedIncome = state.plannedIncome,
                        busy = busy,
                        onSetAmount = onSetBudgetAmount,
                        onSetPercent = onSetBudgetPercent,
                    )
                }
            }

            if (state.cashflowBreakdown.isNotEmpty()) {
                item(key = "cashflow") {
                    BudgetSection(
                        title = stringResource(R.string.category_kind_cashflow),
                        entries = state.cashflowBreakdown,
                        currency = state.currency,
                        plannedIncome = state.plannedIncome,
                        busy = busy,
                        onSetAmount = onSetBudgetAmount,
                        onSetPercent = onSetBudgetPercent,
                    )
                }
            }
        }
    }

    if (incomeEditing) {
        PlannedIncomeDialog(
            initial = incomeDraft,
            currency = if (usingGross) "PHP" else state.currency,
            usingGross = usingGross,
            saving = busy.isBusy(INCOME_KEY),
            onSave = { draft, amount ->
                val toSave = if (usingGross && amount > 0) computeNetPay(amount).netPay else amount
                busy.run(
                    INCOME_KEY,
                    snackbarHostState,
                    successMessage = plannedIncomeSavedMessage,
                    onSuccess = {
                        incomeDraft = draft
                        incomeEditing = false
                    },
                ) {
                    onSetIncomePlan(toSave, if (usingGross) IncomePlanMode.gross else IncomePlanMode.fixed, if (usingGross) amount else null)
                }
            },
            onDismiss = { incomeEditing = false },
        )
    }
}

/** The busy key of a planned-income save, beside the category ids that key a plan's. */
private const val INCOME_KEY = "income"

/** Planned income in a basic dialog of its one field; it stays open, spinning, until the save finishes. */
@Composable
private fun PlannedIncomeDialog(
    initial: String,
    currency: String,
    usingGross: Boolean,
    saving: Boolean,
    onSave: (String, Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    val form = rememberFormValidation()
    val amount = if (draft.isBlank()) 0L else parseMoney(draft)
    val amountField = form.field(
        "income",
        when {
            draft.isBlank() -> null
            amount == null -> stringResource(R.string.error_amount_number)
            amount < 0 -> stringResource(R.string.error_budget_negative)
            else -> null
        },
    )

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.planned_income_label)) },
        text = {
            YuukaTextField(
                value = draft,
                onValueChange = { draft = it },
                label = stringResource(R.string.label_amount),
                singleLine = true,
                placeholder = if (usingGross) stringResource(R.string.placeholder_gross_income) else stringResource(R.string.placeholder_amount_decimal),
                prefix = currencySymbol(currency),
                enabled = !saving,
                field = amountField,
                onClear = { draft = "" },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = {
            TextButton(
                enabled = !saving && form.valid(amountField),
                onClick = { amount?.let { onSave(draft, it) } },
            ) {
                if (saving) MutationLoadingIndicator() else Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private fun formatPercentLabel(percent: Double): String =
    if (percent % 1.0 == 0.0) percent.toLong().toString() else percent.toString()

/** A kind's categories as one segmented list under its heading, the way Categories draws its sections. */
@Composable
private fun BudgetSection(
    title: String,
    entries: List<CategoryBreakdown>,
    currency: String,
    plannedIncome: Long,
    busy: BusyState,
    onSetAmount: suspend (String, Long) -> Unit,
    onSetPercent: suspend (String, Double) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroupHeader(title = title)
        Column(verticalArrangement = Arrangement.spacedBy(SegmentedGap)) {
            entries.forEachIndexed { index, entry ->
                key(entry.categoryId) {
                    BudgetRow(
                        entry = entry,
                        position = positionInGroup(index, entries.lastIndex),
                        currency = currency,
                        plannedIncome = plannedIncome,
                        busy = busy,
                        onSetAmount = onSetAmount,
                        onSetPercent = onSetPercent,
                    )
                }
            }
        }
    }
}

/**
 * One category's plan as a segmented list item: its name, what has been spent against
 * the plan and what is left, and the share used as a ring at the end. Pressing it opens the plan's dialog.
 */
@Composable
private fun BudgetRow(
    entry: CategoryBreakdown,
    position: ItemPosition,
    currency: String,
    plannedIncome: Long,
    busy: BusyState,
    onSetAmount: suspend (String, Long) -> Unit,
    onSetPercent: suspend (String, Double) -> Unit,
) {
    val snackbarHostState = LocalSnackbarHostState.current
    val health = budgetStatus(entry.actual, entry.planned)
    val percent = percentOf(entry.actual, entry.planned)
    val over = entry.planned > 0 && entry.remaining < 0

    var editing by rememberSaveable { mutableStateOf(false) }

    ListItem(
        onClick = { editing = true },
        modifier = Modifier.fillMaxWidth(),
        shapes = groupedListItemShapes(position),
        colors = groupedListItemColors(),
        supportingContent = {
            Column {
                Text(
                    when {
                        entry.planned > 0 -> displayMoney(entry.actual, currency) + " / " +
                            displayMoney(entry.planned, currency) +
                            (entry.plannedPercent?.let { " · ${formatPercentLabel(it)}%" } ?: "")
                        entry.actual > 0 -> displayMoney(entry.actual, currency)
                        else -> stringResource(R.string.set_a_budget)
                    },
                )
                Text(
                    when {
                        entry.planned <= 0 -> if (entry.actual > 0) stringResource(R.string.unbudgeted) else stringResource(R.string.no_budget_set)
                        over -> stringResource(R.string.amount_over, displayMoney(-entry.remaining, currency))
                        health == BudgetHealth.WARNING -> stringResource(R.string.amount_left, displayMoney(entry.remaining, currency)) +
                            " · " + stringResource(R.string.budget_near_limit)
                        else -> stringResource(R.string.amount_left, displayMoney(entry.remaining, currency))
                    },
                    color = when {
                        over -> MaterialTheme.colorScheme.error
                        health == BudgetHealth.WARNING -> MaterialTheme.colorScheme.tertiary
                        else -> Color.Unspecified
                    },
                )
            }
        },
        trailingContent = { BudgetProgressRing(percent = percent, color = statusColor(health)) },
        content = { Text(entry.name) },
    )

    if (editing) {
        val budgetSavedMessage = stringResource(R.string.budget_saved)
        val budgetClearedMessage = stringResource(R.string.budget_cleared)
        BudgetDialog(
            entry = entry,
            currency = currency,
            plannedIncome = plannedIncome,
            saving = busy.isBusy(entry.categoryId),
            onSave = { cleared, save ->
                busy.run(
                    entry.categoryId,
                    snackbarHostState,
                    successMessage = if (cleared) budgetClearedMessage else budgetSavedMessage,
                    onSuccess = { editing = false },
                    action = save,
                )
            },
            onSetAmount = onSetAmount,
            onSetPercent = onSetPercent,
            onDismiss = { editing = false },
        )
    }
}

/** A category's plan in a basic dialog: the amount-or-share switch over its one field. */
@Composable
private fun BudgetDialog(
    entry: CategoryBreakdown,
    currency: String,
    plannedIncome: Long,
    saving: Boolean,
    /** Runs the save, closing the dialog once it has gone through; it stays open, spinning, until then. */
    onSave: (cleared: Boolean, suspend () -> Unit) -> Unit,
    onSetAmount: suspend (String, Long) -> Unit,
    onSetPercent: suspend (String, Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(if (entry.plannedPercent != null) "percent" else "amount") }
    var draft by rememberSaveable {
        mutableStateOf(if (entry.plannedPercent != null) formatPercentLabel(entry.plannedPercent) else if (entry.planned > 0) toDecimalString(entry.planned) else "")
    }
    val form = remember { FormValidation() }

    // Empty clears the plan, which is a change like any other; anything else has to be a share, or an amount that is not negative.
    val plannedAmount = if (mode == "amount") parseMoney(draft) else null
    val parsedPercent = if (mode == "percent") parsePercent(draft) else null
    val plannedProblem = when {
        draft.isBlank() -> null
        mode == "percent" && plannedIncome <= 0 -> stringResource(R.string.budget_percent_needs_income)
        mode == "percent" -> if (parsedPercent == null) stringResource(R.string.percent_range_hint) else null
        plannedAmount == null -> stringResource(R.string.error_budget_number)
        plannedAmount < 0 -> stringResource(R.string.error_budget_negative)
        else -> null
    }
    val plannedField = form.field("planned", plannedProblem)
    val percentHint = when {
        mode != "percent" -> null
        plannedIncome <= 0 -> stringResource(R.string.budget_percent_needs_income)
        parsedPercent != null && draft.isNotBlank() -> stringResource(
            R.string.budget_percent_preview,
            formatPercentLabel(parsedPercent),
            displayMoney(Math.round(plannedIncome * parsedPercent / 100.0), currency),
        )
        else -> null
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(entry.name) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val modes = listOf("amount" to currency, "percent" to "%")
                ConnectedButtonGroup(
                    options = modes,
                    selected = modes.first { it.first == mode },
                    onSelect = { (value, _) -> if (mode != value) { mode = value; draft = "" } },
                    label = { it.second },
                    enabled = !saving,
                )
                YuukaTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = stringResource(R.string.label_budget),
                    singleLine = true,
                    placeholder = if (mode == "percent") stringResource(R.string.placeholder_percent_zero) else stringResource(R.string.placeholder_amount_decimal),
                    // An empty string rather than null keeps the prefix slot always present, so
                    // M3's focus/empty-driven fade animation doesn't get stuck after the slot is
                    // added and removed across mode switches (it should only ever be added once).
                    prefix = if (mode == "amount") currencySymbol(currency) else "",
                    hint = percentHint,
                    enabled = !saving,
                    field = plannedField,
                    onClear = { draft = "" },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Text(
                    stringResource(R.string.budget_fixed_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && form.valid(plannedField),
                onClick = {
                    val percent = parsedPercent
                    val amount = if (draft.isBlank()) 0L else plannedAmount
                    val clearing = draft.isBlank() || (mode == "amount" && amount == 0L) || (mode == "percent" && percent == 0.0)
                    onSave(clearing) {
                        when {
                            percent != null && draft.isNotBlank() -> onSetPercent(entry.categoryId, percent)
                            amount != null -> onSetAmount(entry.categoryId, amount)
                        }
                    }
                },
            ) {
                if (saving) MutationLoadingIndicator() else Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun BudgetProgressRing(percent: Int, color: Color, modifier: Modifier = Modifier) {
    val progress = (percent / 100f).coerceIn(0f, 1f)
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
    val ringSize = (52 * fontScale).dp
    Box(
        modifier = modifier
            .sizeIn(minWidth = ringSize, minHeight = ringSize)
            .semantics(mergeDescendants = false) { contentDescription = "$percent%" },
        contentAlignment = Alignment.Center,
    ) {
        CircularWavyProgressIndicator(
            progress = { progress },
            color = color,
            modifier = Modifier.size(ringSize).clearAndSetSemantics {},
            amplitude = { p ->
                // Sets the amplitude 0 when completed.
                if (p >= 1f) 0f else 1f
            },
        )
        Text(
            "$percent%",
            style = MaterialTheme.typography.labelSmall.copy(
                fontFeatureSettings = "tnum",
                fontSize = if (percent >= 100) 10.sp else MaterialTheme.typography.labelSmall.fontSize,
            ),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun BudgetScreenPreview() {
    ScreenPreview {
        val categories = PreviewData.summary.categories
        BudgetScreenContent(
            BudgetUiState(
                month = PreviewData.MONTH,
                summary = PreviewData.summary,
                expenseBreakdown = categories.filter { it.kind == CategoryKind.expense },
                incomeBreakdown = categories.filter { it.kind == CategoryKind.income },
                cashflowBreakdown = categories.filter { it.kind == CategoryKind.transfer },
                plannedIncome = PreviewData.summary.plannedIncome,
            ),
        )
    }
}
