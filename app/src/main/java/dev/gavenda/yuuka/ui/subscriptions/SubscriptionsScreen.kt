package dev.gavenda.yuuka.ui.subscriptions

import androidx.compose.foundation.background
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Account
import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.data.model.Payee
import dev.gavenda.yuuka.data.model.PayeeKind
import dev.gavenda.yuuka.data.model.Subscription
import dev.gavenda.yuuka.domain.*
import dev.gavenda.yuuka.ui.common.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.ui.tooling.preview.Preview

@Composable
fun SubscriptionsScreen(modifier: Modifier = Modifier, viewModel: SubscriptionsViewModel = org.koin.compose.viewmodel.koinViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SubscriptionsScreenContent(
        state = state,
        modifier = modifier,
        onSave = viewModel::save,
        onSetEnabled = viewModel::setEnabled,
        onDelete = viewModel::delete,
    )
}

/** The screen itself, drawn from the state it is handed — which is what lets a preview show it without a view model. */
@Composable
internal fun SubscriptionsScreenContent(
    state: SubscriptionsUiState,
    modifier: Modifier = Modifier,
    onSave: suspend (id: String?, SubscriptionSubmission) -> Unit = { _, _ -> },
    onSetEnabled: suspend (id: String, enabled: Boolean) -> Unit = { _, _ -> },
    onDelete: suspend (id: String) -> Unit = {},
) {
    val busy = rememberBusyState()
    val snackbarHostState = LocalSnackbarHostState.current

    var creating by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val editing = editingId?.let { id -> state.subscriptions.firstOrNull { it.id == id } }
    val pendingDelete = pendingDeleteId?.let { id -> state.subscriptions.firstOrNull { it.id == id } }
    LaunchedEffect(state.subscriptions) {
        if (editingId != null && state.subscriptions.none { it.id == editingId }) editingId = null
        if (pendingDeleteId != null && state.subscriptions.none { it.id == pendingDeleteId }) pendingDeleteId = null
    }

    val activeAccounts = remember(state.accounts) { state.accounts.filter { !it.archived } }
    val accountsById = remember(state.accounts) { state.accounts.associateBy { it.id } }

    val addedMessage = stringResource(R.string.subscription_added)
    val updatedMessage = stringResource(R.string.subscription_updated)
    val deletedMessage = stringResource(R.string.subscription_deleted)
    val pausedMessage = stringResource(R.string.subscription_paused)
    val resumedMessage = stringResource(R.string.subscription_resumed)
    val undoLabel = stringResource(R.string.action_undo)


    Scaffold(
        // The shell's own Scaffold already keeps the page clear of the system bars and the bottom bar.
        contentWindowInsets = WindowInsets(0),
        modifier = modifier,
        topBar = { ScreenTopBar(stringResource(R.string.destination_subscriptions)) },
        
        floatingActionButton = {
            // Nowhere to post to until there is an account.
            if (activeAccounts.isNotEmpty()) {
                ScreenFab(
                    label = stringResource(R.string.new_subscription),
                    icon = R.drawable.add_48px,
                    onClick = { editingId = null; creating = true },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxWidth(),
            contentPadding = PaddingValues(top = 12.dp, bottom = 96.dp),
        ) {
            if (state.subscriptions.isNotEmpty()) {
                item {
                    val pausedCount = state.subscriptions.count { !it.enabled }
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.subscriptions_total_per_month), style = MaterialTheme.typography.titleMedium)
                            MoneyText(
                                monthlyTotal(state.subscriptions),
                                currency = state.displayCurrency,
                                tone = MoneyTone.SIGNED_ALERT,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        if (pausedCount > 0) {
                            Text(
                                stringResource(R.string.subscriptions_total_paused, pausedCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (state.subscriptions.isEmpty()) {
                item {
                    EmptyState(
                        stringResource(R.string.subscriptions_empty_title),
                        YuukaMood.Gentle,
                        description = stringResource(
                            if (activeAccounts.isEmpty()) R.string.subscriptions_empty_no_accounts else R.string.subscriptions_empty_description,
                        ),
                        modifier = Modifier.fillParentMaxHeight().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            itemsIndexed(state.subscriptions, key = { _, subscription -> subscription.id }) { index, subscription ->
                val toggleKey = "toggle:${subscription.id}"
                SubscriptionRow(
                    subscription = subscription,
                    // One list rather than groups of a few, so the block runs the length of it.
                    position = positionInGroup(index, state.subscriptions.lastIndex),
                    currency = accountsById[subscription.accountId]?.currency ?: DEFAULT_CURRENCY,
                    toggling = busy.isBusy(toggleKey),
                    // The subscription whose form stands beside the list.
                    selected = subscription.id == editingId,
                    onEdit = { creating = false; editingId = subscription.id },
                    onToggle = {
                        val nextEnabled = !subscription.enabled
                        busy.run(
                            toggleKey,
                            snackbarHostState,
                            successMessage = if (subscription.enabled) pausedMessage else resumedMessage,
                            actionLabel = undoLabel,
                            onAction = {
                                busy.run(toggleKey, snackbarHostState) { onSetEnabled(subscription.id, !nextEnabled) }
                            },
                        ) { onSetEnabled(subscription.id, nextEnabled) }
                    },
                    onDelete = { pendingDeleteId = subscription.id },
                )
            }
        }
    }

    if (creating || editing != null) key(editing?.id) {
        val formKey = "subscription-form"
        val submitting = busy.isBusy(formKey)
        val target = editing
        val close = { creating = false; editingId = null }
        // Keep the subscription's own archived account pickable while editing so it doesn't deadlock on Save.
        val formAccounts = remember(state.accounts, target?.accountId) {
            state.accounts.filter { !it.archived || it.id == target?.accountId }
        }

        SubscriptionForm(
            editing = target,
            accounts = formAccounts,
            categories = state.categories,
            payees = state.payees,
            defaultAccountId = state.defaultAccountId,
            submitting = submitting,
            onCancel = { if (!submitting) close() },
            onSubmit = { submission ->
                busy.run(
                    formKey,
                    snackbarHostState,
                    successMessage = if (target != null) updatedMessage else addedMessage,
                    onSuccess = close,
                ) { onSave(target?.id, submission) }
            },
        )
    }

    pendingDelete?.let { subscription ->
        val deleteKey = "delete:${subscription.id}"
        val deleting = busy.isBusy(deleteKey)

        ConfirmDeleteDialog(
            title = stringResource(R.string.delete_subscription_confirm_title),
            body = stringResource(R.string.delete_subscription_body, subscription.payee),
            deleting = deleting,
            onConfirm = {
                busy.run(deleteKey, snackbarHostState, successMessage = deletedMessage, onSuccess = { pendingDeleteId = null }) {
                    onDelete(subscription.id)
                }
            },
            onDismiss = { pendingDeleteId = null },
        )
    }
}

@Composable
private fun SubscriptionRow(
    subscription: Subscription,
    position: ItemPosition,
    currency: String,
    toggling: Boolean,
    selected: Boolean,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    val subtitle = listOfNotNull(subscription.accountName, subscription.categoryName).joinToString(" · ")
    val schedule = stringResource(R.string.subscription_schedule, ordinal(subscription.dayOfMonth)) +
        if (subscription.enabled) " · " + stringResource(R.string.subscription_next, formatLongDate(subscription.nextRunOn)) else ""

    val toggleLabel = stringResource(if (subscription.enabled) R.string.cd_pause_item else R.string.cd_resume_item, subscription.payee)
    val deleteLabel = stringResource(R.string.cd_delete_item, subscription.payee)
    SwipeToRevealActions(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = SegmentedGap / 2),
        accessibilityActions = listOf(
            CustomAccessibilityAction(toggleLabel) { onToggle(); true },
            CustomAccessibilityAction(deleteLabel) { onDelete(); true },
        ),
        actions = {
            ActionIconButton(
                if (subscription.enabled) ActionIcon.PAUSE else ActionIcon.RESUME,
                toggleLabel,
                onToggle,
                loading = toggling,
            )
            ActionIconButton(ActionIcon.DELETE, deleteLabel, onDelete, danger = true)
        },
    ) {
        // One of the list's rows, drawn by hand: the surface takes the tap and the group's shape, and the
        // headline with what is under it and the amount at the end are a plain row.
        GroupedItem(position = position, modifier = Modifier.fillMaxWidth(), onClick = onEdit, selected = selected) {
            val secondaryTextColor = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (subscription.enabled) 1f else 0.72f)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val dot = harmonisedColorOrNull(subscription.categoryColor)
                        if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                        Text(subscription.payee, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                        if (!subscription.enabled) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Text(
                                    stringResource(R.string.subscription_paused_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = secondaryTextColor)
                    }
                    Text(schedule, style = MaterialTheme.typography.bodySmall, color = secondaryTextColor)
                }
                MoneyText(
                    subscription.amount,
                    tone = if (selected) MoneyTone.NEUTRAL else MoneyTone.SIGNED_ALERT,
                    currency = currency,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

private enum class Direction(@androidx.annotation.StringRes val labelRes: Int) {
    EXPENSE(R.string.category_kind_expense),
    INCOME(R.string.category_kind_income),
}

@Composable
private fun SubscriptionForm(
    editing: Subscription?,
    accounts: List<Account>,
    categories: List<Category>,
    payees: List<Payee>,
    defaultAccountId: String?,
    submitting: Boolean,
    onSubmit: (SubscriptionSubmission) -> Unit,
    onCancel: () -> Unit,
) {
    // The API measures "not in the past" against the UTC calendar, so the picker does too.
    val today = remember { utcToday() }
    // A paused subscription's next run may already be behind us; leaving it alone is fine, choosing a new one is not.
    val initialStartIso = rememberSaveable(editing?.id) {
        editing?.nextRunOn ?: today.plusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE)
    }
    val initialStart = LocalDate.parse(initialStartIso)

    var direction by rememberSaveable(editing?.id) { mutableStateOf(if (editing != null && editing.amount >= 0) Direction.INCOME else Direction.EXPENSE) }
    var payee by rememberSaveable(editing?.id) { mutableStateOf(editing?.payee ?: "") }
    var amount by rememberSaveable(editing?.id) { mutableStateOf(editing?.let { toDecimalString(kotlin.math.abs(it.amount)) } ?: "") }
    var accountId by rememberSaveable(editing?.id) {
        mutableStateOf(
            editing?.accountId
                ?: (accounts.firstOrNull { !it.archived && it.id == defaultAccountId } ?: accounts.firstOrNull { !it.archived })?.id
                ?: "",
        )
    }
    var categoryId by rememberSaveable(editing?.id) { mutableStateOf(editing?.categoryId ?: "") }
    var startOnIso by rememberSaveable(editing?.id) { mutableStateOf(initialStartIso) }
    val startOn = LocalDate.parse(startOnIso)
    var notes by rememberSaveable(editing?.id) { mutableStateOf(editing?.notes ?: "") }
    // What the form opened with, so that closing it can tell an entry from an untouched form.
    val opened = rememberSaveable(
        editing?.id,
        saver = listSaver<List<String>, String>(save = { it }, restore = { it }),
    ) { listOf(direction.name, payee, amount, accountId, categoryId, startOnIso, notes) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }

    val categoryGroups = remember(direction, categories) {
        groupForPicker(if (direction == Direction.INCOME) incomeCategories(categories) else expenseCategories(categories))
    }

    // Every field's problem is worked out from what it holds now, and shown once its field has been left or a save tried.
    val form = rememberFormValidation()
    val amountMinor = parseMoney(amount)
    val payeeField = form.field(
        "payee",
        when {
            payee.isBlank() -> stringResource(R.string.error_payee_required)
            payee.trim().length > PAYEE_MAX -> stringResource(R.string.error_too_long, PAYEE_MAX)
            else -> null
        },
    )
    val amountField = form.field(
        "amount",
        when {
            amount.isBlank() -> stringResource(R.string.error_amount_required)
            amountMinor == null -> stringResource(R.string.error_amount_number)
            amountMinor <= 0 -> stringResource(R.string.error_amount_greater_than_zero)
            else -> null
        },
    )
    val accountField = form.field("account", if (accounts.none { it.id == accountId }) stringResource(R.string.error_choose_account) else null)
    val startField = form.field(
        "start",
        if (startOn.isBefore(today) && (editing == null || startOn != initialStart)) stringResource(R.string.error_start_in_past) else null,
    )
    val notesField = form.field("notes", if (notes.trim().length > NOTES_MAX) stringResource(R.string.error_too_long, NOTES_MAX) else null)

    FullScreenDialog(
        title = stringResource(if (editing != null) R.string.edit_subscription else R.string.new_subscription),
        onDismiss = onCancel,
        onSave = submit@{
            if (!form.valid(payeeField, amountField, accountField, startField, notesField)) {
                form.touchAll(payeeField, amountField, accountField, startField, notesField)
                return@submit
            }
            val minor = amountMinor ?: return@submit

            onSubmit(
                SubscriptionSubmission(
                    accountId = accountId,
                    categoryId = categoryId.ifBlank { null },
                    amount = if (direction == Direction.EXPENSE) -minor else minor,
                    payee = payee.trim(),
                    notes = notes,
                    // Editing the date restarts the schedule from it; leaving it alone keeps the schedule as it is.
                    startOn = if (editing == null || startOn != initialStart) startOnIso else null,
                ),
            )
        },
        saveEnabled = true,
        submitting = submitting,
        dirty = listOf(direction.name, payee, amount, accountId, categoryId, startOnIso, notes) != opened,
    ) {
        ConnectedButtonGroup(
            options = Direction.entries,
            selected = direction,
            onSelect = {
                direction = it
                categoryId = ""
            },
            label = { stringResource(it.labelRes) },
        )

        PayeeField(
            value = payee,
            onValueChange = { payee = it },
            label = stringResource(R.string.label_payee),
            placeholder = stringResource(R.string.placeholder_subscription_payee),
            payees = payees,
            field = payeeField,
            onSelect = { entry ->
                // A transfer's history is not a subscription's to reuse.
                if (entry.kind == PayeeKind.transfer) {
                    payee = entry.payee
                    return@PayeeField
                }

                val wanted = if (entry.kind == PayeeKind.income) Direction.INCOME else Direction.EXPENSE
                val usable = groupForPicker(if (wanted == Direction.INCOME) incomeCategories(categories) else expenseCategories(categories))
                    .flatMap { listOf(it.parent) + it.children }

                payee = entry.payee
                direction = wanted
                entry.accountId?.takeIf { id -> accounts.any { !it.archived && it.id == id } }?.let { accountId = it }
                categoryId = entry.categoryId?.takeIf { id -> usable.any { it.id == id } } ?: ""
                if (notes.isBlank()) notes = entry.notes
            },
        )

        YuukaTextField(
            value = amount,
            onValueChange = { amount = it },
            label = stringResource(R.string.label_amount),
            placeholder = stringResource(R.string.placeholder_amount_decimal),
            singleLine = true,
            field = amountField,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            prefix = accounts.firstOrNull { it.id == accountId }?.let { currencySymbol(it.currency) } ?: "",
        )

        val archivedFormat = stringResource(R.string.name_archived, "%1\$s")
        val accountLabel = { acc: Account -> if (acc.archived) archivedFormat.format(acc.name) else acc.name }
        DropdownField(
            label = stringResource(R.string.label_account),
            value = accounts.firstOrNull { it.id == accountId }?.let(accountLabel) ?: "",
            options = accounts.map { SelectOption(it.id, accountLabel(it)) },
            onSelect = { accountId = it },
            field = accountField,
        )

        val frequentCategories = remember(payees, categoryGroups) { frequentCategoryIds(payees, categoryGroups) }
        CategoryPickerField(
            label = stringResource(R.string.label_category),
            selectedId = categoryId,
            groups = categoryGroups,
            allCategories = categories,
            frequentIds = frequentCategories,
            onSelect = { categoryId = it },
        )

        PickerField(
            value = formatLongDate(startOnIso),
            label = stringResource(if (editing != null) R.string.label_next_posts_on else R.string.label_starts_on),
            supportingText = stringResource(R.string.subscription_start_hint) +
                if (editing != null) " " + stringResource(R.string.subscription_restart_hint) else "",
            onClick = { pickingDate = true },
            modifier = Modifier.fillMaxWidth(),
        )
        FieldError(startField.error)

        if (pickingDate) {
            YuukaDatePickerDialog(
                initial = if (startOn.isBefore(today)) today else startOn,
                earliest = today,
                onDismiss = { pickingDate = false },
                onPicked = {
                    startField.touch()
                    startOnIso = it.format(DateTimeFormatter.ISO_LOCAL_DATE)
                    pickingDate = false
                },
            )
        }

        YuukaTextField(
            value = notes,
            onValueChange = { notes = it },
            label = stringResource(R.string.label_notes),
            placeholder = stringResource(R.string.placeholder_optional),
            field = notesField,
        )


        // Only a new one: Yuuka at the foot of the form.
        if (editing == null) {
            YuukaSays(YuukaMood.Stern, stringResource(R.string.subscriptions_form_line), Modifier.padding(top = 8.dp))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SubscriptionsScreenPreview() {
    ScreenPreview {
        SubscriptionsScreenContent(
            SubscriptionsUiState(subscriptions = PreviewData.subscriptions, accounts = PreviewData.accounts, categories = PreviewData.categories),
        )
    }
}
