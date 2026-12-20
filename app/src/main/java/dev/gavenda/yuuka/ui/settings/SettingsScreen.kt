package dev.gavenda.yuuka.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.gavenda.yuuka.BuildConfig
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.domain.AppPreferences
import dev.gavenda.yuuka.domain.ThemeMode
import dev.gavenda.yuuka.domain.TimeFormatMode
import dev.gavenda.yuuka.domain.TimePickerInputMode
import dev.gavenda.yuuka.domain.currencySymbol
import dev.gavenda.yuuka.domain.isYuukaBirthday
import dev.gavenda.yuuka.ui.common.*
import dev.gavenda.yuuka.update.AppUpdater
import dev.gavenda.yuuka.update.UpdateCheckResult
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import java.util.*
import androidx.compose.ui.tooling.preview.Preview


/** The default currency and nine of the most traded: what the display-currency list offers before a search. */
private val COMMON_CURRENCIES = listOf("PHP", "USD", "EUR", "JPY", "GBP", "CNY", "AUD", "CAD", "SGD", "HKD")

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = koinViewModel(),
    preferences: AppPreferences = koinInject(),
    updater: AppUpdater = koinInject(),
    onOpenAccountTypes: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    SettingsScreenContent(
        state = state,
        modifier = modifier,
        preferences = preferences,
        onSave = viewModel::save,
        onCheckUpdates = updater::checkNow,
        onOpenAccountTypes = onOpenAccountTypes,
    )
}

/** The screen itself, drawn from the state it is handed — which is what lets a preview show it without a view model. */
@Composable
internal fun SettingsScreenContent(
    state: SettingsUiState,
    modifier: Modifier = Modifier,
    preferences: AppPreferences = koinInject(),
    onSave: suspend (displayCurrency: String, defaultAccountId: String?) -> Unit = { _, _ -> },
    onCheckUpdates: (suspend () -> UpdateCheckResult)? = null,
    onOpenAccountTypes: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current

    val themeMode by preferences.themeMode.collectAsStateWithLifecycle()
    val timeFormatMode by preferences.timeFormatMode.collectAsStateWithLifecycle()
    val timePickerInputMode by preferences.timePickerInputMode.collectAsStateWithLifecycle()

    val currencies = remember {
        Currency.getAvailableCurrencies().sortedBy { it.currencyCode }
    }

    var currencyDraft by rememberSaveable { mutableStateOf(state.displayCurrency) }
    var defaultAccountDraft by rememberSaveable { mutableStateOf(state.defaultAccountId) }
    var isAccountSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isCurrencySheetOpen by rememberSaveable { mutableStateOf(false) }
    val currencyFieldState = rememberTextFieldState("")

    val displayCurrencyUpdatedMessage = stringResource(R.string.display_currency_updated)
    val firstActiveAccountLabel = stringResource(R.string.first_active_account)

    LaunchedEffect(state.displayCurrency, state.defaultAccountId) {
        currencyDraft = state.displayCurrency
        defaultAccountDraft = state.defaultAccountId
    }

    // Every choice here is written local-first to Room and queued to Firestore immediately.
    val persist: (String, String?, String?) -> Unit = { currency, defaultAccountId, successMessage ->
        scope.launch {
            onSave(currency, defaultAccountId)
            if (successMessage != null) snackbarHostState.showSnackbar(successMessage)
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
                        onOptionSelected = { preferences.setThemeMode(it) },
                        labelProvider = {
                            stringResource(
                                when (it) {
                                    ThemeMode.system -> R.string.theme_system
                                    ThemeMode.light -> R.string.theme_light
                                    ThemeMode.dark -> R.string.theme_dark
                                },
                            )
                        },
                        optionIcon = {
                            when (it) {
                                ThemeMode.system -> R.drawable.brightness_auto_48px
                                ThemeMode.light -> R.drawable.light_mode_48px
                                ThemeMode.dark -> R.drawable.dark_mode_48px
                            }
                        },
                        position = ItemPosition.Top,
                    )
                    ExpressiveButtonGroupSettingItem(
                        icon = R.drawable.schedule_48px,
                        title = stringResource(R.string.settings_time_format_title),
                        subtitle = stringResource(R.string.settings_time_format_subtitle),
                        options = TimeFormatMode.entries,
                        selectedOption = timeFormatMode,
                        onOptionSelected = { preferences.setTimeFormatMode(it) },
                        labelProvider = {
                            stringResource(
                                when (it) {
                                    TimeFormatMode.system -> R.string.time_format_system
                                    TimeFormatMode.h12 -> R.string.time_format_12h
                                    TimeFormatMode.h24 -> R.string.time_format_24h
                                },
                            )
                        },
                        position = ItemPosition.Middle,
                    )
                    ExpressiveButtonGroupSettingItem(
                        icon = R.drawable.keyboard_48px,
                        title = stringResource(R.string.settings_time_picker_input_title),
                        subtitle = stringResource(R.string.settings_time_picker_input_subtitle),
                        options = TimePickerInputMode.entries,
                        selectedOption = timePickerInputMode,
                        onOptionSelected = { preferences.setTimePickerInputMode(it) },
                        labelProvider = {
                            stringResource(
                                if (it == TimePickerInputMode.scroll) R.string.time_picker_scroll else R.string.time_picker_keyboard,
                            )
                        },
                        optionIcon = {
                            if (it == TimePickerInputMode.scroll) R.drawable.schedule_48px else R.drawable.keyboard_48px
                        },
                        position = ItemPosition.Bottom,
                    )
                }
            }

            // Section 3: Accounts. A list to manage rather than a value to pick, so it is a screen of its own.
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

            // Section 4: Transactions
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

            val upToDateMessage = stringResource(R.string.update_up_to_date)
            val checkFailedMessage = stringResource(R.string.update_check_failed)
            var checkingUpdates by remember { mutableStateOf(false) }
            About(
                birthday = remember { isYuukaBirthday() },
                checkingUpdates = checkingUpdates,
                onCheckUpdates = onCheckUpdates?.let { check ->
                    {
                        if (!checkingUpdates) {
                            scope.launch {
                                checkingUpdates = true
                                val result = try {
                                    check()
                                } finally {
                                    checkingUpdates = false
                                }
                                when (result) {
                                    UpdateCheckResult.UP_TO_DATE -> snackbarHostState.showSnackbar(upToDateMessage)
                                    UpdateCheckResult.FAILED -> snackbarHostState.showSnackbar(checkFailedMessage)
                                    UpdateCheckResult.UPDATE_AVAILABLE -> Unit
                                }
                            }
                        }
                    }
                },
            )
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
        var pickedCurrency by rememberSaveable { mutableStateOf(currencyDraft) }

        FullScreenDialog(
            title = stringResource(R.string.display_currency),
            onDismiss = closeCurrencySheet,
            onSave = {
                currencyDraft = pickedCurrency
                persist(pickedCurrency, defaultAccountDraft, displayCurrencyUpdatedMessage)
                closeCurrencySheet()
            },
            saveEnabled = pickedCurrency != currencyDraft,
            dirty = pickedCurrency != currencyDraft,
            scrollable = false,
        ) {
            Text(
                stringResource(R.string.display_currency_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                        persist(currencyDraft, null, null)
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
                        persist(currencyDraft, account.id, null)
                    },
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
private fun About(
    birthday: Boolean,
    checkingUpdates: Boolean = false,
    onCheckUpdates: (() -> Unit)? = null,
) {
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
        if (onCheckUpdates != null) {
            TextButton(onClick = onCheckUpdates, enabled = !checkingUpdates) {
                if (checkingUpdates) {
                    MutationLoadingIndicator()
                } else {
                    Text(stringResource(R.string.action_check_updates))
                }
            }
        }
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
