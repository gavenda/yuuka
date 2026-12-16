package dev.gavenda.yuuka.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.annotation.DrawableRes
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.BuildConfig
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.BudgetMode
import dev.gavenda.yuuka.data.remote.ApiError
import dev.gavenda.yuuka.domain.ThemeMode
import dev.gavenda.yuuka.domain.ThemePreference
import dev.gavenda.yuuka.domain.currencySymbol
import dev.gavenda.yuuka.domain.isYuukaBirthday
import dev.gavenda.yuuka.ui.common.ConnectedButtonGroup
import dev.gavenda.yuuka.ui.common.DetailTopBar
import dev.gavenda.yuuka.ui.common.FullScreenDialog
import dev.gavenda.yuuka.ui.common.ItemPosition
import dev.gavenda.yuuka.ui.common.LocalSnackbarHostState
import dev.gavenda.yuuka.ui.common.SelectionDialog
import dev.gavenda.yuuka.ui.common.SpeechBubble
import dev.gavenda.yuuka.ui.common.YuukaMood
import dev.gavenda.yuuka.ui.common.YuukaPortrait
import dev.gavenda.yuuka.ui.common.YuukaSwitch
import dev.gavenda.yuuka.ui.common.GroupedItem
import dev.gavenda.yuuka.ui.common.SegmentedGap
import dev.gavenda.yuuka.ui.common.pillTextFieldColors
import dev.gavenda.yuuka.ui.common.positionInGroup
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import java.util.*
import kotlin.text.contains
import dev.gavenda.yuuka.ui.common.PreviewData
import dev.gavenda.yuuka.ui.common.ScreenPreview
import androidx.compose.ui.tooling.preview.Preview


/** The default currency and nine of the most traded: what the display-currency list offers before a search. */
private val COMMON_CURRENCIES = listOf("PHP", "USD", "EUR", "JPY", "GBP", "CNY", "AUD", "CAD", "SGD", "HKD")

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
    themePreference: ThemePreference = koinInject(),
    onOpenAccountTypes: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SettingsScreenContent(
        state = state,
        modifier = modifier,
        themePreference = themePreference,
        onSave = viewModel::save,
        onOpenAccountTypes = onOpenAccountTypes,
    )
}

/** The screen itself, drawn from the state it is handed — which is what lets a preview show it without a view model. */
@Composable
internal fun SettingsScreenContent(
    state: SettingsUiState,
    modifier: Modifier = Modifier,
    themePreference: ThemePreference = koinInject(),
    onSave: suspend (displayCurrency: String, budgetMode: BudgetMode, defaultAccountId: String?) -> Unit = { _, _, _ -> },
    onOpenAccountTypes: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current

    val themeMode by themePreference.themeMode.collectAsStateWithLifecycle()

    val currencies = remember {
        Currency.getAvailableCurrencies().toList()
    }

    var currencyDraft by remember { mutableStateOf(state.displayCurrency) }
    var budgetModeDraft by remember { mutableStateOf(state.budgetMode) }
    var defaultAccountDraft by remember { mutableStateOf(state.defaultAccountId) }
    var isAccountSheetOpen by remember { mutableStateOf(false) }
    var isCurrencySheetOpen by remember { mutableStateOf(false) }
    val currencyFieldState = rememberTextFieldState("")

    val couldNotSaveSettingMessage = stringResource(R.string.could_not_save_setting)
    val firstActiveAccountLabel = stringResource(R.string.first_active_account)

    LaunchedEffect(state.displayCurrency, state.budgetMode, state.defaultAccountId) {
        currencyDraft = state.displayCurrency
        budgetModeDraft = state.budgetMode
        defaultAccountDraft = state.defaultAccountId
    }

    // Every choice here is made from a list, so there is nothing to get wrong and nothing to confirm:
    // a pick is written as it is made, the way the theme switches always behaved. The write is local
    // first and cannot fail for want of a network, so only a rejection has anything to say.
    val persist: (String, BudgetMode, String?) -> Unit = { currency, budgetMode, defaultAccountId ->
        scope.launch {
            try {
                onSave(currency, budgetMode, defaultAccountId)
            } catch (e: ApiError) {
                snackbarHostState.showSnackbar(e.message ?: couldNotSaveSettingMessage)
            }
        }
    }

    Scaffold(
        // The shell's own Scaffold already keeps the page clear of the system bars and the bottom bar.
        contentWindowInsets = WindowInsets(0),
        modifier = modifier,
        topBar = { DetailTopBar(title = stringResource(R.string.destination_settings)) },
        
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Section 1: Currency
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsGroupHeader(title = stringResource(R.string.settings_section_currency))
                SettingsGroupContainer {
                    SettingItemRow(position = ItemPosition.Single, onClick = { isCurrencySheetOpen = true }) {
                        Icon(
                            painterResource(R.drawable.attach_money_48px),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.display_currency), style = MaterialTheme.typography.titleMedium)
                            Text(
                                currencyDraft,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            currencySymbol(currencyDraft),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            painterResource(R.drawable.keyboard_arrow_right_48px),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Section 2: Appearance
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsGroupHeader(title = stringResource(R.string.settings_section_appearance))
                SettingsGroupContainer {
                    ExpressiveButtonGroupSettingItem(
                        icon = R.drawable.palette_48px,
                        title = stringResource(R.string.settings_display_mode_title),
                        subtitle = stringResource(R.string.settings_display_mode_subtitle),
                        options = ThemeMode.entries,
                        selectedOption = themeMode,
                        onOptionSelected = { themePreference.setThemeMode(it) },
                        labelProvider = {
                            stringResource(
                                when (it) {
                                    ThemeMode.system -> R.string.theme_system
                                    ThemeMode.light -> R.string.theme_light
                                    ThemeMode.dark -> R.string.theme_dark
                                },
                            )
                        },
                        // Following the system is the icon alone; light and dark say so beside theirs.
                        optionIcon = {
                            when (it) {
                                ThemeMode.system -> R.drawable.brightness_auto_48px
                                ThemeMode.light -> R.drawable.light_mode_48px
                                ThemeMode.dark -> R.drawable.dark_mode_48px
                            }
                        },
                        iconOnly = setOf(ThemeMode.system),
                        position = ItemPosition.Single
                    )
                }
            }

            // Section 3: Budgeting
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsGroupHeader(title = stringResource(R.string.settings_section_budgeting))
                SettingsGroupContainer {
                    ExpressiveButtonGroupSettingItem(
                        icon = R.drawable.note_alt_48px,
                        title = stringResource(R.string.settings_budget_mode_title),
                        subtitle = stringResource(R.string.settings_budget_mode_subtitle),
                        options = BudgetMode.entries,
                        selectedOption = budgetModeDraft,
                        onOptionSelected = {
                            budgetModeDraft = it
                            persist(currencyDraft, it, defaultAccountDraft)
                        },
                        labelProvider = { stringResource(if (it == BudgetMode.fixed) R.string.label_fixed else R.string.budget_mode_monthly) },
                        // A fixed plan holds for every month, ticked off once; a monthly one is set month by month.
                        optionIcon = {
                            when (it) {
                                BudgetMode.fixed -> R.drawable.calendar_check_48px
                                BudgetMode.monthly -> R.drawable.calendar_month_48px
                            }
                        },
                        position = ItemPosition.Single
                    )
                }
            }

            // Section 4: Accounts. A list to manage rather than a value to pick, so it is a screen of its own.
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsGroupHeader(title = stringResource(R.string.settings_section_accounts))
                SettingsGroupContainer {
                    SettingItemRow(position = ItemPosition.Single, onClick = onOpenAccountTypes) {
                        Icon(
                            painterResource(R.drawable.account_tree_48px),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.account_types_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.account_types_summary),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Icon(
                            painterResource(R.drawable.keyboard_arrow_right_48px),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Section 5: Transactions
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsGroupHeader(title = stringResource(R.string.settings_section_transactions))
                SettingsGroupContainer {
                    SettingItemRow(position = ItemPosition.Single, onClick = { isAccountSheetOpen = true }) {
                        Icon(
                            painterResource(R.drawable.supervisor_account_48px),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.default_account), style = MaterialTheme.typography.titleMedium)
                            Text(
                                state.accounts.firstOrNull { it.id == defaultAccountDraft }?.name
                                    ?: firstActiveAccountLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Icon(
                            painterResource(R.drawable.keyboard_arrow_right_48px),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            About(birthday = remember { isYuukaBirthday() })
        }
    }

    // Every currency there is, behind a search: a list that long, with the keyboard up, wants the whole screen.
    // Its first row is drawn like a search bar; it is a plain text field, not Material's SearchBar.
    if (isCurrencySheetOpen) {
        val closeCurrencySheet = {
            currencyFieldState.clearText()
            isCurrencySheetOpen = false
        }
        val searchFocus = remember { FocusRequester() }
        // Tapping a row only marks it. Changing the currency relabels every figure in the app, so it waits for Save.
        var pickedCurrency by remember { mutableStateOf(currencyDraft) }

        FullScreenDialog(
            title = stringResource(R.string.display_currency),
            onDismiss = closeCurrencySheet,
            onSave = {
                currencyDraft = pickedCurrency
                persist(pickedCurrency, budgetModeDraft, defaultAccountDraft)
                closeCurrencySheet()
            },
            saveEnabled = pickedCurrency != currencyDraft,
            // Settings may already have Account types beside it, so this stays a dialog wherever it opens.
            beside = false,
            dirty = pickedCurrency != currencyDraft,
            scrollable = false,
        ) {
            // Asked for from inside the dialog: the field is only there to take the focus once the host has drawn it.
            LaunchedEffect(Unit) { searchFocus.requestFocus() }
            TextField(
                state = currencyFieldState,
                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus),
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = CircleShape,
                colors = pillTextFieldColors(),
                placeholder = { Text(stringResource(R.string.settings_search_currency_placeholder)) },
                leadingIcon = { Icon(painterResource(R.drawable.search_48px), contentDescription = null) },
                trailingIcon = {
                    if (currencyFieldState.text.isNotEmpty()) {
                        IconButton(onClick = { currencyFieldState.clearText() }) {
                            Icon(painterResource(R.drawable.close_48px), contentDescription = stringResource(R.string.cd_clear))
                        }
                    }
                },
            )

            val query = currencyFieldState.text.toString()
            // Before anything is typed the list is the ten currencies most people would pick from, not the three
            // hundred the platform knows; a search still reaches every one of them. The currency in use leads
            // either list — and joins the short one if it is not among the ten — so it is the first thing seen.
            val filteredCurrencies = remember(query, currencyDraft) {
                val shown = if (query.isBlank()) {
                    (listOf(currencyDraft) + COMMON_CURRENCIES).distinct().mapNotNull { code -> currencies.firstOrNull { it.currencyCode == code } }
                } else {
                    currencies.filter {
                        it.displayName.contains(query, ignoreCase = true) || it.currencyCode.contains(query, ignoreCase = true)
                    }
                }
                shown.sortedByDescending { it.currencyCode == currencyDraft }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            ) {
                if (filteredCurrencies.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.settings_no_currency_matches, query.trim()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                        )
                    }
                } else {
                    itemsIndexed(filteredCurrencies, key = { _, currency -> currency.currencyCode }) { index, currency ->
                        ExpressiveCurrencyItemRow(
                            currency = currency,
                            isSelected = currency.currencyCode == pickedCurrency,
                            position = positionInGroup(index, filteredCurrencies.lastIndex),
                            onClick = { pickedCurrency = currency.currencyCode },
                        )
                    }
                }
            }
        }
    }

    if (isAccountSheetOpen) {
        val accounts = state.accounts.sortedBy { it.typeName }
        val totalRows = accounts.size + 1
        SelectionDialog(title = stringResource(R.string.settings_select_default_account), onDismiss = { isAccountSheetOpen = false }) {
            item {
                ExpressiveModalSelectionItem(
                    icon = R.drawable.supervisor_account_48px,
                    title = firstActiveAccountLabel,
                    isSelected = defaultAccountDraft == null,
                    position = positionInGroup(0, totalRows - 1),
                    onClick = {
                        defaultAccountDraft = null
                        isAccountSheetOpen = false
                        persist(currencyDraft, budgetModeDraft, null)
                    },
                )
            }
            itemsIndexed(accounts) { index, account ->
                ExpressiveModalSelectionItem(
                    icon = R.drawable.account_circle_48px,
                    title = account.name,
                    subtitle = account.typeName,
                    isSelected = account.id == defaultAccountDraft,
                    position = positionInGroup(index + 1, totalRows - 1),
                    onClick = {
                        defaultAccountDraft = account.id
                        isAccountSheetOpen = false
                        persist(currencyDraft, budgetModeDraft, account.id)
                    },
                )
            }
        }
    }

}

@Composable
fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 8.dp)
            .semantics { heading() },
    )
}

@Composable
fun SettingsGroupContainer(content: @Composable ColumnScope.() -> Unit) {
    // A segmented list: each row paints itself in its place in the group (`GroupedItem`), a gap apart.
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SegmentedGap), content = content)
}

@Composable
fun <T> ExpressiveButtonGroupSettingItem(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    options: List<T>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    labelProvider: @Composable (T) -> String,
    optionIcon: ((T) -> Int)? = null,
    iconOnly: Set<T> = emptySet(),
    position: ItemPosition
) {
    // Outer setting block layout structured uniformly with other rows
    SettingItemRow(position = position, onClick = {}, enabled = false) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()
            ) {
                SettingIconAndText(icon, title, subtitle)
            }

            Spacer(modifier = Modifier.height(16.dp))

            // The Material 3 Expressive connected button group, as every other one-of-several choice in
            // the app draws it — segmented buttons are deprecated in its favour.
            ConnectedButtonGroup(
                options = options,
                selected = selectedOption,
                onSelect = onOptionSelected,
                label = { labelProvider(it) },
                icon = optionIcon,
                iconOnly = iconOnly,
            )
        }
    }
}

@Composable
fun ExpressiveSwitchSettingItem(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: ItemPosition
) {
    GroupedItem(position = position, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingIconAndText(icon, title, subtitle)
            Spacer(modifier = Modifier.width(16.dp))
            YuukaSwitch(
                checked = checked,
                onCheckedChange = null,
            )
        }
    }
}

@Composable
private fun RowScope.SettingIconAndText(@DrawableRes icon: Int, title: String, subtitle: String) {
    Icon(
        painter = painterResource(icon),
        contentDescription = null,
        modifier = Modifier.size(24.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.width(16.dp))
    Column(modifier = Modifier.weight(1f)) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingItemRow(
    position: ItemPosition, onClick: () -> Unit, enabled: Boolean = true, content: @Composable RowScope.() -> Unit
) {
    GroupedItem(position = position, modifier = Modifier.fillMaxWidth(), onClick = if (enabled) onClick else null) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveModalSelectionItem(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String? = null,
    isSelected: Boolean,
    position: ItemPosition,
    onClick: () -> Unit,
    multiSelect: Boolean = false,
) {
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>()
    val topRadius by animateDpAsState(
        targetValue = when {
            isSelected -> 20.dp
            position == ItemPosition.Top || position == ItemPosition.Single -> 16.dp
            else -> 4.dp
        },
        animationSpec = spatial,
        label = "selectionTopRadius",
    )
    val bottomRadius by animateDpAsState(
        targetValue = when {
            isSelected -> 20.dp
            position == ItemPosition.Bottom || position == ItemPosition.Single -> 16.dp
            else -> 4.dp
        },
        animationSpec = spatial,
        label = "selectionBottomRadius",
    )
    val itemShape = RoundedCornerShape(
        topStart = topRadius,
        topEnd = topRadius,
        bottomStart = bottomRadius,
        bottomEnd = bottomRadius,
    )

    val containerColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "BgAnim",
    )
    val contentColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val supportingColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant

    val interactionModifier = if (multiSelect) {
        Modifier.toggleable(value = isSelected, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(itemShape)
            .background(containerColor)
            .then(interactionModifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = if (isSelected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
            )
            if (subtitle != null) Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = supportingColor,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        if (multiSelect) {
            Checkbox(checked = isSelected, onCheckedChange = null)
        } else if (isSelected) {
            Box(
                modifier = Modifier.size(20.dp).background(MaterialTheme.colorScheme.onSecondaryContainer, shape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.check_48px),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.secondaryContainer,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveCurrencyItemRow(
    currency: Currency, isSelected: Boolean, position: ItemPosition, onClick: () -> Unit
) {
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.Dp>()
    val topRadius by animateDpAsState(
        targetValue = when {
            isSelected -> 20.dp
            position == ItemPosition.Top || position == ItemPosition.Single -> 16.dp
            else -> 4.dp
        },
        animationSpec = spatial,
        label = "currencyTopRadius",
    )
    val bottomRadius by animateDpAsState(
        targetValue = when {
            isSelected -> 20.dp
            position == ItemPosition.Bottom || position == ItemPosition.Single -> 16.dp
            else -> 4.dp
        },
        animationSpec = spatial,
        label = "currencyBottomRadius",
    )
    val itemShape = RoundedCornerShape(
        topStart = topRadius,
        topEnd = topRadius,
        bottomStart = bottomRadius,
        bottomEnd = bottomRadius,
    )

    val containerColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "BgAnim",
    )
    val contentColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val supportingColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
    val badgeBgColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val badgeContentColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.onSurface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(itemShape)
            .background(containerColor)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // High-emphasis circular badge representing currency character
        Box(
            modifier = Modifier.size(40.dp).background(color = badgeBgColor, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = currency.symbol,
                style = if (currency.symbol.length <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                color = badgeContentColor,
                maxLines = 1,
                softWrap = false,
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = currency.currencyCode,
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
            )
            Text(
                text = currency.displayName,
                style = MaterialTheme.typography.bodyMedium,
                color = supportingColor,
            )
        }
        if (isSelected) {
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier.size(20.dp).background(MaterialTheme.colorScheme.onSecondaryContainer, shape = CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.check_48px),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = badgeContentColor,
                )
            }
        }
    }
}

/**
 * Yuuka saying what she is here for, over the app's name and version, then who she is and who drew her. On her
 * birthday she says so instead. It ends the screen and is no setting, so it has no card and no heading. Mirrors
 * the foot of `SettingsView.vue`.
 */
@Composable
private fun About(birthday: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            YuukaPortrait(YuukaMood.Gentle, width = ABOUT_PORTRAIT_WIDTH)
            // As tall as the badge she is in, which is as tall as it is wide, so the bubble's tail is level
            // with her face and not with the halo over it.
            Box(
                modifier = Modifier.weight(1f, fill = false).heightIn(min = ABOUT_PORTRAIT_WIDTH),
                contentAlignment = Alignment.CenterStart,
            ) {
                SpeechBubble(stringResource(if (birthday) R.string.about_birthday else R.string.about_line))
            }
        }
        Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleMedium)
        // Two plain lines in the third person, as they are about her and not from her. The credit is the
        // quieter of the two.
        val name = stringResource(R.string.character_name)
        val keeper = stringResource(R.string.about_keeper, name)
        val nameColor = MaterialTheme.colorScheme.primary
        Text(
            // Her name alone is picked out, wherever a translation puts it in the line.
            text = remember(keeper, name, nameColor) {
                buildAnnotatedString {
                    append(keeper)
                    val start = keeper.indexOf(name)
                    if (start >= 0) addStyle(SpanStyle(color = nameColor), start, start + name.length)
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        // The two names are picked out, the designer in secondary and the illustrator in tertiary: the
        // pyjamas' blue and the pink of their bows.
        val designer = stringResource(R.string.designer_name)
        val illustrator = stringResource(R.string.illustrator_name)
        val credit = stringResource(R.string.about_credit, designer, illustrator)
        val designerColor = MaterialTheme.colorScheme.secondary
        val illustratorColor = MaterialTheme.colorScheme.tertiary
        Text(
            text = remember(credit, designer, illustrator, designerColor, illustratorColor) {
                buildAnnotatedString {
                    append(credit)
                    val first = credit.indexOf(designer)
                    if (first >= 0) addStyle(SpanStyle(color = designerColor), first, first + designer.length)
                    val second = credit.indexOf(illustrator)
                    if (second >= 0) addStyle(SpanStyle(color = illustratorColor), second, second + illustrator.length)
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private val ABOUT_PORTRAIT_WIDTH = 96.dp

@Preview(showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    ScreenPreview {
        SettingsScreenContent(SettingsUiState(defaultAccountId = "acc_checking", accounts = PreviewData.accounts))
    }
}
