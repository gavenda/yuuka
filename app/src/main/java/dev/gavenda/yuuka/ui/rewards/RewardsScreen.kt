package dev.gavenda.yuuka.ui.rewards

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Account
import dev.gavenda.yuuka.data.model.CashbackRule
import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.data.model.InterestFrequency
import dev.gavenda.yuuka.data.model.InterestRule
import dev.gavenda.yuuka.data.model.Payee
import dev.gavenda.yuuka.domain.*
import dev.gavenda.yuuka.ui.common.*
import org.koin.compose.viewmodel.koinViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val REWARDS_SECTION_GAP = 18.dp

private enum class RewardKind(@StringRes val labelRes: Int) {
    INTEREST(R.string.rewards_kind_interest),
    CASHBACK(R.string.rewards_kind_cashback),
}

@Composable
fun RewardsScreen(
    modifier: Modifier = Modifier,
    viewModel: RewardsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    RewardsScreenContent(
        state = state,
        modifier = modifier,
        onSaveInterest = viewModel::saveInterestRule,
        onSetInterestEnabled = viewModel::setInterestEnabled,
        onDeleteInterest = viewModel::deleteInterestRule,
        onSaveCashback = viewModel::saveCashbackRule,
        onSetCashbackEnabled = viewModel::setCashbackEnabled,
        onDeleteCashback = viewModel::deleteCashbackRule,
    )
}

/** The screen itself, drawn from the state it is handed — which is what lets a preview show it without a view model. */
@Composable
internal fun RewardsScreenContent(
    state: RewardsUiState,
    modifier: Modifier = Modifier,
    onSaveInterest: suspend (id: String?, InterestRuleSubmission) -> Unit = { _, _ -> },
    onSetInterestEnabled: suspend (id: String, enabled: Boolean) -> Unit = { _, _ -> },
    onDeleteInterest: suspend (id: String) -> Unit = {},
    onSaveCashback: suspend (id: String?, CashbackRuleSubmission) -> Unit = { _, _ -> },
    onSetCashbackEnabled: suspend (id: String, enabled: Boolean) -> Unit = { _, _ -> },
    onDeleteCashback: suspend (id: String) -> Unit = {},
) {
    val busy = rememberBusyState()
    val snackbarHostState = LocalSnackbarHostState.current

    var creating by rememberSaveable { mutableStateOf(false) }
    var editingInterestId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingCashbackId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteInterestId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDeleteCashbackId by rememberSaveable { mutableStateOf<String?>(null) }

    val editingInterest = editingInterestId?.let { id -> state.interestRules.firstOrNull { it.id == id } }
    val editingCashback = editingCashbackId?.let { id -> state.cashbackRules.firstOrNull { it.id == id } }
    val pendingDeleteInterest = pendingDeleteInterestId?.let { id -> state.interestRules.firstOrNull { it.id == id } }
    val pendingDeleteCashback = pendingDeleteCashbackId?.let { id -> state.cashbackRules.firstOrNull { it.id == id } }

    LaunchedEffect(state.interestRules) {
        if (editingInterestId != null && state.interestRules.none { it.id == editingInterestId }) editingInterestId = null
        if (pendingDeleteInterestId != null && state.interestRules.none { it.id == pendingDeleteInterestId }) pendingDeleteInterestId = null
    }
    LaunchedEffect(state.cashbackRules) {
        if (editingCashbackId != null && state.cashbackRules.none { it.id == editingCashbackId }) editingCashbackId = null
        if (pendingDeleteCashbackId != null && state.cashbackRules.none { it.id == pendingDeleteCashbackId }) pendingDeleteCashbackId = null
    }

    val activeAccounts = remember(state.accounts) { state.accounts.filter { !it.archived } }
    val interestAccountIds = remember(state.interestRules) { state.interestRules.mapTo(hashSetOf()) { it.accountId } }
    val cashbackAccountIds = remember(state.cashbackRules) { state.cashbackRules.mapTo(hashSetOf()) { it.accountId } }
    val canCreateAny = activeAccounts.any { it.id !in interestAccountIds || it.id !in cashbackAccountIds }

    val interestAddedMessage = stringResource(R.string.rewards_interest_added)
    val interestUpdatedMessage = stringResource(R.string.rewards_interest_updated)
    val interestDeletedMessage = stringResource(R.string.rewards_interest_deleted)
    val interestPausedMessage = stringResource(R.string.rewards_interest_paused)
    val interestResumedMessage = stringResource(R.string.rewards_interest_resumed)
    val cashbackAddedMessage = stringResource(R.string.rewards_cashback_added)
    val cashbackUpdatedMessage = stringResource(R.string.rewards_cashback_updated)
    val cashbackDeletedMessage = stringResource(R.string.rewards_cashback_deleted)
    val cashbackPausedMessage = stringResource(R.string.rewards_cashback_paused)
    val cashbackResumedMessage = stringResource(R.string.rewards_cashback_resumed)
    val undoLabel = stringResource(R.string.action_undo)

    val allEmpty = state.interestRules.isEmpty() && state.cashbackRules.isEmpty()

    Scaffold(
        // The shell's own Scaffold already keeps the page clear of the system bars and the bottom bar.
        contentWindowInsets = WindowInsets(0),
        modifier = modifier,
        topBar = { ScreenTopBar(stringResource(R.string.destination_rewards)) },
        floatingActionButton = {
            if (canCreateAny) {
                ScreenFab(
                    label = stringResource(R.string.rewards_new_rule),
                    icon = R.drawable.add_48px,
                    onClick = {
                        editingInterestId = null
                        editingCashbackId = null
                        creating = true
                    },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
        ) {
            if (allEmpty) {
                item {
                    EmptyState(
                        stringResource(R.string.rewards_empty_title),
                        YuukaMood.Pleased,
                        description = stringResource(
                            if (activeAccounts.isEmpty()) R.string.rewards_empty_no_accounts else R.string.rewards_empty_description,
                        ),
                        modifier = Modifier.fillParentMaxHeight(),
                    )
                }
                return@LazyColumn
            }

            // Section 1: Interest
            item(key = "section:interest") {
                Column(
                    modifier = Modifier.animateItem().padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SettingsGroupHeader(
                        title = "${stringResource(R.string.rewards_section_interest)} (${state.interestRules.size})",
                    )
                    Text(
                        stringResource(R.string.rewards_section_interest_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            if (state.interestRules.isEmpty()) {
                item(key = "empty:interest") {
                    GroupedItem(position = ItemPosition.Single, modifier = Modifier.animateItem().fillMaxWidth()) {
                        Text(
                            stringResource(R.string.rewards_no_interest_yet),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
            } else {
                itemsIndexed(state.interestRules, key = { _, rule -> "interest:${rule.id}" }) { index, rule ->
                    val toggleKey = "toggle:interest:${rule.id}"
                    InterestRuleRow(
                        rule = rule,
                        position = positionInGroup(index, state.interestRules.lastIndex),
                        toggling = busy.isBusy(toggleKey),
                        selected = rule.id == editingInterestId,
                        modifier = Modifier.animateItem(),
                        onEdit = {
                            creating = false
                            editingCashbackId = null
                            editingInterestId = rule.id
                        },
                        onToggle = {
                            val nextEnabled = !rule.enabled
                            busy.run(
                                toggleKey,
                                snackbarHostState,
                                successMessage = if (rule.enabled) interestPausedMessage else interestResumedMessage,
                                actionLabel = undoLabel,
                                onAction = {
                                    busy.run(toggleKey, snackbarHostState) { onSetInterestEnabled(rule.id, !nextEnabled) }
                                },
                            ) { onSetInterestEnabled(rule.id, nextEnabled) }
                        },
                        onDelete = { pendingDeleteInterestId = rule.id },
                    )
                }
            }

            // Section 2: Cashback
            item(key = "section:cashback") {
                Column(
                    modifier = Modifier.animateItem().padding(top = REWARDS_SECTION_GAP, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SettingsGroupHeader(
                        title = "${stringResource(R.string.rewards_section_cashback)} (${state.cashbackRules.size})",
                    )
                    Text(
                        stringResource(R.string.rewards_section_cashback_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }

            if (state.cashbackRules.isEmpty()) {
                item(key = "empty:cashback") {
                    GroupedItem(position = ItemPosition.Single, modifier = Modifier.animateItem().fillMaxWidth()) {
                        Text(
                            stringResource(R.string.rewards_no_cashback_yet),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
            } else {
                itemsIndexed(state.cashbackRules, key = { _, rule -> "cashback:${rule.id}" }) { index, rule ->
                    val toggleKey = "toggle:cashback:${rule.id}"
                    CashbackRuleRow(
                        rule = rule,
                        position = positionInGroup(index, state.cashbackRules.lastIndex),
                        toggling = busy.isBusy(toggleKey),
                        selected = rule.id == editingCashbackId,
                        modifier = Modifier.animateItem(),
                        onEdit = {
                            creating = false
                            editingInterestId = null
                            editingCashbackId = rule.id
                        },
                        onToggle = {
                            val nextEnabled = !rule.enabled
                            busy.run(
                                toggleKey,
                                snackbarHostState,
                                successMessage = if (rule.enabled) cashbackPausedMessage else cashbackResumedMessage,
                                actionLabel = undoLabel,
                                onAction = {
                                    busy.run(toggleKey, snackbarHostState) { onSetCashbackEnabled(rule.id, !nextEnabled) }
                                },
                            ) { onSetCashbackEnabled(rule.id, nextEnabled) }
                        },
                        onDelete = { pendingDeleteCashbackId = rule.id },
                    )
                }
            }
        }
    }

    if (creating || editingInterest != null || editingCashback != null) {
        val formKey = when {
            editingInterest != null -> "interest:${editingInterest.id}"
            editingCashback != null -> "cashback:${editingCashback.id}"
            else -> "new"
        }
        key(formKey) {
            val busyKey = "reward-form"
            val submitting = busy.isBusy(busyKey)
            val close = {
                creating = false
                editingInterestId = null
                editingCashbackId = null
            }
            val initialKind = when {
                editingInterest != null -> RewardKind.INTEREST
                editingCashback != null -> RewardKind.CASHBACK
                activeAccounts.any { it.id !in interestAccountIds } -> RewardKind.INTEREST
                else -> RewardKind.CASHBACK
            }

            RewardRuleForm(
                initialKind = initialKind,
                editingInterest = editingInterest,
                editingCashback = editingCashback,
                accounts = state.accounts,
                categories = state.categories,
                payees = state.payees,
                defaultAccountId = state.defaultAccountId,
                takenInterestAccountIds = interestAccountIds,
                takenCashbackAccountIds = cashbackAccountIds,
                submitting = submitting,
                onCancel = { if (!submitting) close() },
                onSubmitInterest = { submission ->
                    busy.run(
                        busyKey,
                        snackbarHostState,
                        successMessage = if (editingInterest != null) interestUpdatedMessage else interestAddedMessage,
                        onSuccess = close,
                    ) { onSaveInterest(editingInterest?.id, submission) }
                },
                onSubmitCashback = { submission ->
                    busy.run(
                        busyKey,
                        snackbarHostState,
                        successMessage = if (editingCashback != null) cashbackUpdatedMessage else cashbackAddedMessage,
                        onSuccess = close,
                    ) { onSaveCashback(editingCashback?.id, submission) }
                },
            )
        }
    }

    pendingDeleteInterest?.let { rule ->
        val deleteKey = "delete:interest:${rule.id}"
        val deleting = busy.isBusy(deleteKey)
        ConfirmDeleteDialog(
            title = stringResource(R.string.rewards_delete_interest_title),
            body = stringResource(R.string.rewards_delete_interest_body, rule.accountName.orEmpty()),
            deleting = deleting,
            onConfirm = {
                busy.run(deleteKey, snackbarHostState, successMessage = interestDeletedMessage, onSuccess = { pendingDeleteInterestId = null }) {
                    onDeleteInterest(rule.id)
                }
            },
            onDismiss = { pendingDeleteInterestId = null },
        )
    }

    pendingDeleteCashback?.let { rule ->
        val deleteKey = "delete:cashback:${rule.id}"
        val deleting = busy.isBusy(deleteKey)
        ConfirmDeleteDialog(
            title = stringResource(R.string.rewards_delete_cashback_title),
            body = stringResource(R.string.rewards_delete_cashback_body, rule.accountName.orEmpty()),
            deleting = deleting,
            onConfirm = {
                busy.run(deleteKey, snackbarHostState, successMessage = cashbackDeletedMessage, onSuccess = { pendingDeleteCashbackId = null }) {
                    onDeleteCashback(rule.id)
                }
            },
            onDismiss = { pendingDeleteCashbackId = null },
        )
    }
}

@Composable
private fun InterestRuleRow(
    rule: InterestRule,
    position: ItemPosition,
    toggling: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    val accountLabel = rule.accountName.orEmpty()
    val frequencyLabel = when (rule.frequency) {
        InterestFrequency.daily -> stringResource(R.string.rewards_frequency_daily)
        InterestFrequency.monthly -> stringResource(R.string.subscription_schedule, ordinal(rule.dayOfMonth))
    }
    val detailsParts = buildList {
        add(stringResource(R.string.rewards_interest_rate_pa, formatBasisPoints(rule.annualRateBp)))
        add(frequencyLabel)
        if (rule.withholdingTaxBp > 0) {
            add(stringResource(R.string.rewards_interest_tax_part, formatBasisPoints(rule.withholdingTaxBp)))
        }
        rule.balanceCap?.let { cap ->
            add(stringResource(R.string.rewards_interest_cap_part, displayMoney(cap, rule.accountCurrency)))
        }
    }.joinToString(" · ")

    val scheduleParts = buildList {
        if (rule.enabled) add(stringResource(R.string.subscription_next, formatLongDate(rule.nextRunOn)))
        rule.categoryName?.let { add(it) }
    }.joinToString(" · ")

    val estimatedPayout = remember(rule.accountBalance, rule.annualRateBp, rule.frequency, rule.withholdingTaxBp, rule.balanceCap) {
        calculateInterestPayout(
            balance = rule.accountBalance,
            annualRateBp = rule.annualRateBp,
            frequency = rule.frequency,
            withholdingTaxBp = rule.withholdingTaxBp,
            balanceCap = rule.balanceCap,
        )
    }

    val toggleLabel = stringResource(if (rule.enabled) R.string.cd_pause_item else R.string.cd_resume_item, accountLabel)
    val deleteLabel = stringResource(R.string.cd_delete_item, accountLabel)

    SwipeToRevealActions(
        modifier = modifier.fillMaxWidth(),
        accessibilityActions = listOf(
            CustomAccessibilityAction(toggleLabel) { onToggle(); true },
            CustomAccessibilityAction(deleteLabel) { onDelete(); true },
        ),
        actions = {
            ActionIconButton(
                if (rule.enabled) ActionIcon.PAUSE else ActionIcon.RESUME,
                toggleLabel,
                onToggle,
                loading = toggling,
            )
            ActionIconButton(ActionIcon.DELETE, deleteLabel, onDelete, danger = true)
        },
    ) {
        GroupedItem(position = position, modifier = Modifier.fillMaxWidth(), onClick = onEdit, selected = selected) {
            val secondaryTextColor = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (rule.enabled) 1f else 0.72f)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val dot = harmonisedColorOrNull(rule.categoryColor)
                        if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                        Text(accountLabel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                        if (!rule.enabled) {
                            PausedBadge(selected = selected)
                        }
                    }
                    Text(detailsParts, style = MaterialTheme.typography.bodySmall, color = secondaryTextColor)
                    if (scheduleParts.isNotEmpty()) {
                        Text(scheduleParts, style = MaterialTheme.typography.bodySmall, color = secondaryTextColor)
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MoneyText(
                        estimatedPayout,
                        tone = if (selected) MoneyTone.NEUTRAL else MoneyTone.SIGNED_ALERT,
                        currency = rule.accountCurrency,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(
                            if (rule.frequency == InterestFrequency.daily) R.string.rewards_interest_est_daily else R.string.rewards_interest_est_monthly,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryTextColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun CashbackRuleRow(
    rule: CashbackRule,
    position: ItemPosition,
    toggling: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    val accountLabel = rule.accountName.orEmpty()
    val detailsParts = buildList {
        add(stringResource(R.string.rewards_cashback_per_expense, formatBasisPoints(rule.rateBp)))
        rule.monthlyCap?.let { cap ->
            add(stringResource(R.string.rewards_cashback_cap_part, displayMoney(cap, rule.accountCurrency)))
        }
    }.joinToString(" · ")

    val footerParts = buildList {
        if (rule.earnedThisMonth > 0L || rule.monthlyCap != null) {
            add(stringResource(R.string.rewards_cashback_earned_month, displayMoney(rule.earnedThisMonth, rule.accountCurrency)))
        }
        rule.categoryName?.let { add(it) }
    }.joinToString(" · ")

    val toggleLabel = stringResource(if (rule.enabled) R.string.cd_pause_item else R.string.cd_resume_item, accountLabel)
    val deleteLabel = stringResource(R.string.cd_delete_item, accountLabel)

    SwipeToRevealActions(
        modifier = modifier.fillMaxWidth(),
        accessibilityActions = listOf(
            CustomAccessibilityAction(toggleLabel) { onToggle(); true },
            CustomAccessibilityAction(deleteLabel) { onDelete(); true },
        ),
        actions = {
            ActionIconButton(
                if (rule.enabled) ActionIcon.PAUSE else ActionIcon.RESUME,
                toggleLabel,
                onToggle,
                loading = toggling,
            )
            ActionIconButton(ActionIcon.DELETE, deleteLabel, onDelete, danger = true)
        },
    ) {
        GroupedItem(position = position, modifier = Modifier.fillMaxWidth(), onClick = onEdit, selected = selected) {
            val secondaryTextColor = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (rule.enabled) 1f else 0.72f)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val dot = harmonisedColorOrNull(rule.categoryColor)
                        if (dot != null) Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                        Text(accountLabel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                        if (!rule.enabled) {
                            PausedBadge(selected = selected)
                        }
                    }
                    Text(detailsParts, style = MaterialTheme.typography.bodySmall, color = secondaryTextColor)
                    if (footerParts.isNotEmpty()) {
                        Text(footerParts, style = MaterialTheme.typography.bodySmall, color = secondaryTextColor)
                    }
                }
                Text(
                    formatBasisPoints(rule.rateBp),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun PausedBadge(selected: Boolean) {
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

@Composable
private fun RewardRuleForm(
    initialKind: RewardKind,
    editingInterest: InterestRule?,
    editingCashback: CashbackRule?,
    accounts: List<Account>,
    categories: List<Category>,
    payees: List<Payee>,
    defaultAccountId: String?,
    takenInterestAccountIds: Set<String>,
    takenCashbackAccountIds: Set<String>,
    submitting: Boolean,
    onCancel: () -> Unit,
    onSubmitInterest: (InterestRuleSubmission) -> Unit,
    onSubmitCashback: (CashbackRuleSubmission) -> Unit,
) {
    val isEditing = editingInterest != null || editingCashback != null
    val today = remember { utcToday() }
    val initialStartIso = rememberSaveable {
        editingInterest?.nextRunOn ?: today.plusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE)
    }
    val initialStart = LocalDate.parse(initialStartIso)

    var kind by rememberSaveable { mutableStateOf(initialKind) }

    val availableAccounts = remember(kind, accounts, takenInterestAccountIds, takenCashbackAccountIds, editingInterest?.accountId, editingCashback?.accountId) {
        val taken = if (kind == RewardKind.INTEREST) takenInterestAccountIds else takenCashbackAccountIds
        val ownAccountId = if (kind == RewardKind.INTEREST) editingInterest?.accountId else editingCashback?.accountId
        accounts.filter { acc ->
            acc.id == ownAccountId || (!acc.archived && acc.id !in taken)
        }
    }

    val defaultInterestCategoryId = remember(categories) {
        incomeCategories(categories)
            .firstOrNull { !it.archived && it.system == null && it.name.equals("Interest", ignoreCase = true) }
            ?.id
            .orEmpty()
    }

    var accountId by rememberSaveable {
        mutableStateOf(
            editingInterest?.accountId
                ?: editingCashback?.accountId
                ?: (availableAccounts.firstOrNull { it.id == defaultAccountId } ?: availableAccounts.firstOrNull())?.id
                ?: "",
        )
    }
    var categoryId by rememberSaveable {
        mutableStateOf(
            when {
                editingInterest != null -> editingInterest.categoryId.orEmpty()
                editingCashback != null -> editingCashback.categoryId.orEmpty()
                initialKind == RewardKind.INTEREST -> defaultInterestCategoryId
                else -> ""
            },
        )
    }

    // Interest-specific fields
    var annualRate by rememberSaveable { mutableStateOf(editingInterest?.let { toPercentString(it.annualRateBp) } ?: "") }
    var frequency by rememberSaveable { mutableStateOf(editingInterest?.frequency ?: InterestFrequency.daily) }
    var withholdingTax by rememberSaveable {
        mutableStateOf(editingInterest?.takeIf { it.withholdingTaxBp > 0 }?.let { toPercentString(it.withholdingTaxBp) } ?: "")
    }
    var balanceCap by rememberSaveable {
        mutableStateOf(editingInterest?.balanceCap?.let { toDecimalString(it) } ?: "")
    }
    var startOnIso by rememberSaveable { mutableStateOf(initialStartIso) }
    val startOn = LocalDate.parse(startOnIso)
    var pickingDate by rememberSaveable { mutableStateOf(false) }

    // Cashback-specific fields
    var cashbackRate by rememberSaveable { mutableStateOf(editingCashback?.let { toPercentString(it.rateBp) } ?: "") }
    var monthlyCap by rememberSaveable { mutableStateOf(editingCashback?.monthlyCap?.let { toDecimalString(it) } ?: "") }

    // Keep the chosen account valid whenever switching kind during creation.
    LaunchedEffect(kind, availableAccounts) {
        if (!isEditing && availableAccounts.none { it.id == accountId }) {
            accountId = (availableAccounts.firstOrNull { it.id == defaultAccountId } ?: availableAccounts.firstOrNull())?.id ?: ""
        }
    }

    val opened = rememberSaveable(
        saver = listSaver<List<String>, String>(save = { it }, restore = { it }),
    ) {
        listOf(
            kind.name,
            accountId,
            categoryId,
            annualRate,
            frequency.name,
            withholdingTax,
            balanceCap,
            startOnIso,
            cashbackRate,
            monthlyCap,
        )
    }
    val currentSnapshot = listOf(
        kind.name,
        accountId,
        categoryId,
        annualRate,
        frequency.name,
        withholdingTax,
        balanceCap,
        startOnIso,
        cashbackRate,
        monthlyCap,
    )

    val incomeCategoryGroups = remember(categories) { groupForPicker(incomeCategories(categories)) }
    val frequentCategories = remember(payees, incomeCategoryGroups) { frequentCategoryIds(payees, incomeCategoryGroups) }
    val selectedAccount = remember(accounts, accountId) { accounts.firstOrNull { it.id == accountId } }
    val currency = selectedAccount?.currency ?: DEFAULT_CURRENCY
    val currencyPrefix = currencySymbol(currency)

    val form = rememberFormValidation()
    val accountField = form.field(
        "account",
        if (availableAccounts.none { it.id == accountId }) {
            if (availableAccounts.isEmpty()) stringResource(R.string.rewards_no_available_accounts)
            else stringResource(R.string.error_choose_account)
        } else null,
    )

    val annualRateBp = parseBasisPoints(annualRate)
    val annualRateField = form.field(
        "annualRate",
        when {
            annualRate.isBlank() -> stringResource(R.string.error_reward_rate_required)
            annualRateBp == null || annualRateBp <= 0 -> stringResource(R.string.error_rate_range)
            else -> null
        },
    )
    val taxBp = if (withholdingTax.isBlank()) 0 else parseBasisPoints(withholdingTax)
    val taxField = form.field(
        "tax",
        if (withholdingTax.isNotBlank() && taxBp == null) stringResource(R.string.error_tax_range) else null,
    )
    val balanceCapMinor = if (balanceCap.isBlank()) null else parseMoney(balanceCap)
    val balanceCapField = form.field(
        "balanceCap",
        if (balanceCap.isNotBlank() && (balanceCapMinor == null || balanceCapMinor <= 0L)) {
            stringResource(R.string.error_cap_number)
        } else null,
    )
    val startField = form.field(
        "start",
        if (startOn.isBefore(today) && (editingInterest == null || startOn != initialStart)) {
            stringResource(R.string.error_start_in_past)
        } else null,
    )

    val cashbackRateBp = parseBasisPoints(cashbackRate)
    val cashbackRateField = form.field(
        "cashbackRate",
        when {
            cashbackRate.isBlank() -> stringResource(R.string.error_reward_rate_required)
            cashbackRateBp == null || cashbackRateBp <= 0 -> stringResource(R.string.error_rate_range)
            else -> null
        },
    )
    val monthlyCapMinor = if (monthlyCap.isBlank()) null else parseMoney(monthlyCap)
    val monthlyCapField = form.field(
        "monthlyCap",
        if (monthlyCap.isNotBlank() && (monthlyCapMinor == null || monthlyCapMinor <= 0L)) {
            stringResource(R.string.error_cap_number)
        } else null,
    )

    val title = when {
        editingInterest != null -> stringResource(R.string.rewards_edit_interest)
        editingCashback != null -> stringResource(R.string.rewards_edit_cashback)
        else -> stringResource(R.string.rewards_new_rule)
    }

    FullScreenDialog(
        title = title,
        onDismiss = onCancel,
        onSave = submit@{
            if (kind == RewardKind.INTEREST) {
                if (!form.valid(accountField, annualRateField, taxField, balanceCapField, startField)) {
                    form.touchAll(accountField, annualRateField, taxField, balanceCapField, startField)
                    return@submit
                }
                val rate = annualRateBp ?: return@submit
                val tax = taxBp ?: return@submit
                onSubmitInterest(
                    InterestRuleSubmission(
                        accountId = accountId,
                        categoryId = categoryId.ifBlank { null },
                        annualRateBp = rate,
                        frequency = frequency,
                        withholdingTaxBp = tax,
                        balanceCap = balanceCapMinor,
                        startOn = if (editingInterest == null || startOn != initialStart) startOnIso else null,
                    ),
                )
            } else {
                if (!form.valid(accountField, cashbackRateField, monthlyCapField)) {
                    form.touchAll(accountField, cashbackRateField, monthlyCapField)
                    return@submit
                }
                val rate = cashbackRateBp ?: return@submit
                onSubmitCashback(
                    CashbackRuleSubmission(
                        accountId = accountId,
                        categoryId = categoryId.ifBlank { null },
                        rateBp = rate,
                        monthlyCap = monthlyCapMinor,
                    ),
                )
            }
        },
        saveEnabled = availableAccounts.isNotEmpty(),
        submitting = submitting,
        dirty = currentSnapshot != opened,
    ) {
        if (!isEditing) {
            ConnectedButtonGroup(
                options = RewardKind.entries,
                selected = kind,
                onSelect = { next ->
                    if (next != kind) {
                        kind = next
                        categoryId = if (next == RewardKind.INTEREST) defaultInterestCategoryId else ""
                    }
                },
                label = { stringResource(it.labelRes) },
            )
        }

        val archivedFormat = stringResource(R.string.name_archived, "%1\$s")
        val accountLabel = { acc: Account -> if (acc.archived) archivedFormat.format(acc.name) else acc.name }
        DropdownField(
            label = stringResource(R.string.label_account),
            value = availableAccounts.firstOrNull { it.id == accountId }?.let(accountLabel) ?: "",
            options = availableAccounts.map { SelectOption(it.id, accountLabel(it)) },
            onSelect = { accountId = it },
            field = accountField,
        )

        if (kind == RewardKind.INTEREST) {
            YuukaTextField(
                value = annualRate,
                onValueChange = { annualRate = it },
                label = stringResource(R.string.rewards_interest_rate_label),
                placeholder = stringResource(R.string.rewards_interest_rate_placeholder),
                singleLine = true,
                field = annualRateField,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                suffix = "%",
            )

            ConnectedButtonGroup(
                options = InterestFrequency.entries,
                selected = frequency,
                onSelect = { frequency = it },
                label = {
                    stringResource(
                        if (it == InterestFrequency.daily) R.string.rewards_frequency_daily else R.string.rewards_frequency_monthly,
                    )
                },
            )

            PickerField(
                value = formatLongDate(startOnIso),
                label = stringResource(if (editingInterest != null) R.string.label_next_posts_on else R.string.label_starts_on),
                supportingText = stringResource(
                    if (frequency == InterestFrequency.daily) R.string.rewards_interest_daily_start_hint else R.string.rewards_interest_monthly_start_hint,
                ) + if (editingInterest != null) " " + stringResource(R.string.subscription_restart_hint) else "",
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

            CategoryPickerField(
                label = stringResource(R.string.label_category),
                selectedId = categoryId,
                groups = incomeCategoryGroups,
                allCategories = categories,
                frequentIds = frequentCategories,
                onSelect = { categoryId = it },
            )

            YuukaTextField(
                value = withholdingTax,
                onValueChange = { withholdingTax = it },
                label = stringResource(R.string.rewards_tax_label),
                placeholder = stringResource(R.string.rewards_tax_placeholder),
                hint = stringResource(R.string.rewards_tax_hint),
                singleLine = true,
                field = taxField,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                suffix = "%",
                onClear = { withholdingTax = "" },
            )

            YuukaTextField(
                value = balanceCap,
                onValueChange = { balanceCap = it },
                label = stringResource(R.string.rewards_balance_cap_label),
                placeholder = stringResource(R.string.rewards_balance_cap_placeholder),
                hint = stringResource(R.string.rewards_balance_cap_hint),
                singleLine = true,
                field = balanceCapField,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                prefix = currencyPrefix,
                onClear = { balanceCap = "" },
            )

            if (selectedAccount != null && selectedAccount.balance > 0L && annualRateBp != null && annualRateBp > 0 && taxBp != null) {
                val previewPayout = calculateInterestPayout(
                    balance = selectedAccount.balance,
                    annualRateBp = annualRateBp,
                    frequency = frequency,
                    withholdingTaxBp = taxBp,
                    balanceCap = balanceCapMinor?.takeIf { it > 0L },
                )
                Text(
                    stringResource(
                        if (frequency == InterestFrequency.daily) R.string.rewards_interest_preview_daily else R.string.rewards_interest_preview_monthly,
                        formatMoney(previewPayout, currency),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        } else {
            YuukaTextField(
                value = cashbackRate,
                onValueChange = { cashbackRate = it },
                label = stringResource(R.string.rewards_cashback_rate_label),
                placeholder = stringResource(R.string.rewards_cashback_rate_placeholder),
                singleLine = true,
                field = cashbackRateField,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                suffix = "%",
            )

            CategoryPickerField(
                label = stringResource(R.string.label_category),
                selectedId = categoryId,
                groups = incomeCategoryGroups,
                allCategories = categories,
                frequentIds = frequentCategories,
                onSelect = { categoryId = it },
            )

            YuukaTextField(
                value = monthlyCap,
                onValueChange = { monthlyCap = it },
                label = stringResource(R.string.rewards_monthly_cap_label),
                placeholder = stringResource(R.string.rewards_monthly_cap_placeholder),
                hint = stringResource(R.string.rewards_monthly_cap_hint),
                singleLine = true,
                field = monthlyCapField,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                prefix = currencyPrefix,
                onClear = { monthlyCap = "" },
            )
        }

        if (!isEditing) {
            YuukaSays(YuukaMood.Pleased, stringResource(R.string.rewards_form_line), Modifier.padding(top = 8.dp))
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun RewardsScreenPreview() {
    ScreenPreview {
        RewardsScreenContent(
            RewardsUiState(
                interestRules = listOf(
                    InterestRule(
                        id = "int_1",
                        accountId = "acc_savings",
                        accountName = "Rainy Day",
                        accountCurrency = "PHP",
                        accountBalance = 12_000_000L,
                        categoryId = "cat_interest",
                        categoryName = "Interest",
                        categoryColor = "#0ea5e9",
                        annualRateBp = 400,
                        frequency = InterestFrequency.daily,
                        withholdingTaxBp = 2000,
                        balanceCap = 10_000_000L,
                        startOn = "2026-12-01",
                        dayOfMonth = 1,
                        nextRunOn = "2026-12-21",
                        enabled = true,
                    ),
                ),
                cashbackRules = listOf(
                    CashbackRule(
                        id = "cbk_1",
                        accountId = "acc_checking",
                        accountName = "Everyday",
                        accountCurrency = "PHP",
                        categoryId = "cat_interest",
                        categoryName = "Cashback",
                        categoryColor = "#10b981",
                        rateBp = 100,
                        monthlyCap = 100_000L,
                        earnedThisMonth = 24_500L,
                        enabled = true,
                    ),
                ),
                accounts = PreviewData.accounts,
                categories = PreviewData.categories,
            ),
        )
    }
}
