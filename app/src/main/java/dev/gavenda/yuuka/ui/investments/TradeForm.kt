package dev.gavenda.yuuka.ui.investments

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.EtfMatch
import dev.gavenda.yuuka.data.model.Security
import dev.gavenda.yuuka.data.model.SecurityKinds
import dev.gavenda.yuuka.data.model.Trade
import dev.gavenda.yuuka.domain.Holding
import dev.gavenda.yuuka.domain.TradeKinds
import dev.gavenda.yuuka.domain.UNIT
import dev.gavenda.yuuka.domain.boardLot
import dev.gavenda.yuuka.domain.currencySymbol
import dev.gavenda.yuuka.domain.EtfExchanges
import dev.gavenda.yuuka.domain.dividendTax
import dev.gavenda.yuuka.domain.etfDividendTax
import dev.gavenda.yuuka.domain.formatLocalTime
import dev.gavenda.yuuka.domain.formatLongDate
import dev.gavenda.yuuka.domain.ibkrFees
import dev.gavenda.yuuka.domain.isEtf
import dev.gavenda.yuuka.domain.isFund
import dev.gavenda.yuuka.domain.parseMoney
import dev.gavenda.yuuka.domain.parsePrice
import dev.gavenda.yuuka.domain.parseUnits
import dev.gavenda.yuuka.domain.positions
import dev.gavenda.yuuka.domain.priceInput
import dev.gavenda.yuuka.domain.pseFees
import dev.gavenda.yuuka.domain.tickerOf
import dev.gavenda.yuuka.domain.toDecimalString
import dev.gavenda.yuuka.domain.tradeGross
import dev.gavenda.yuuka.domain.unitsFor
import dev.gavenda.yuuka.domain.unitsHeldBefore
import dev.gavenda.yuuka.domain.unitsInput
import dev.gavenda.yuuka.domain.valueOf
import dev.gavenda.yuuka.ui.common.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val KINDS = listOf(TradeKinds.BUY, TradeKinds.SELL, TradeKinds.DIVIDEND)

private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

/** The time of day an `occurredOn` names, or null when it names only the day. */
internal fun timeOf(occurredOn: String): LocalTime? =
    if (occurredOn.length > 10) runCatching { LocalTime.parse(occurredOn.substring(11, 16)) }.getOrNull() else null

/**
 * A buy, a sell or a cash dividend of a PSE stock, or a subscription, a redemption or a distribution of a UITF, as a
 * full-screen form. The security comes first and fills in the account that holds it and its last close or NAVPU.
 *
 * For a stock, the fees a PSE broker charges (or a dividend's final tax) are worked out as the shares and price are
 * typed, so what the trade costs or brings in is known before it is saved. A fund is bought for an amount, as a
 * trust bank sells it: the amount and the NAVPU fill in the units, which stay editable to match the confirmation,
 * and the amount is the cash. Its fees, if any, are typed. An ETF is bought through Interactive Brokers, in its own
 * currency and from an account holding it, in shares to four decimals: its commission under IBKR's Fixed pricing (a
 * dividend's US withholding) is filled in as the shares and price are typed, and left editable for what the
 * confirmation says; one not kept yet is found with [searchEtfs] and added with [addSecurity]. Given [editing], it
 * opens on that trade and puts it right, its cash leg with it.
 */
@Composable
fun TradeForm(
    state: InvestmentsUiState,
    onSave: suspend (TradeSubmission) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    editing: Trade? = null,
    initialSymbol: String? = null,
    initialAccount: String? = null,
    searchEtfs: suspend (String) -> List<EtfMatch> = { emptyList() },
    addSecurity: suspend (String) -> Security? = { null },
) {
    val busy = rememberBusyState()
    val snackbarHostState = LocalSnackbarHostState.current
    val savedMessage = stringResource(if (editing != null) R.string.investments_trade_updated else R.string.investments_trade_added)
    val editingFund = editing != null && isFund(editing.symbol)
    val editingEtf = editing != null && isEtf(editing.symbol)

    var kind by rememberSaveable { mutableStateOf(editing?.kind ?: TradeKinds.BUY) }
    var symbol by rememberSaveable { mutableStateOf(editing?.symbol ?: initialSymbol) }
    var account by rememberSaveable { mutableStateOf(editing?.accountId ?: initialAccount ?: state.brokerCash.keys.firstOrNull()) }
    var dateIso by rememberSaveable { mutableStateOf(editing?.occurredOn?.take(10) ?: LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)) }
    val date = LocalDate.parse(dateIso)
    // A trade entered before times were kept has none, and stays without one unless it is given one.
    var timeIso by rememberSaveable {
        mutableStateOf(
            if (editing != null) timeOf(editing.occurredOn)?.format(TIME_FORMAT)
            else LocalTime.now().withSecond(0).withNano(0).format(TIME_FORMAT),
        )
    }
    val time = timeIso?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
    var units by rememberSaveable { mutableStateOf(editing?.let { unitsInput(it.units) } ?: "") }
    var price by rememberSaveable {
        mutableStateOf(
            editing?.let { priceInput(it.price) }
                ?: initialSymbol?.let { state.securitiesBySymbol[it] }?.let { priceInput(it.price) }
                ?: "",
        )
    }
    // A fund's subscription or redemption: the cash, as the trust bank said it.
    var amount by rememberSaveable {
        mutableStateOf(
            if (editing != null && editingFund && editing.kind != TradeKinds.DIVIDEND) {
                toDecimalString(tradeGross(editing.units, editing.price, editing.gross))
            } else {
                ""
            },
        )
    }
    // A fund's fees, typed; an ETF's, filled in and editable; a stock's are worked out.
    var typedFees by rememberSaveable {
        mutableStateOf(if (editing != null && (editingFund || editingEtf) && editing.fees > 0) toDecimalString(editing.fees) else "")
    }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    // An ETF a search found that could not then be looked up (offline, or Yahoo unwell): said as the security's error.
    var etfLookupFailed by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    val opened = rememberSaveable(
        saver = listSaver<List<String?>, String?>(save = { it }, restore = { it }),
    ) { listOf(kind, symbol, account, dateIso, timeIso, units, price, amount, typedFees) }

    val fund = symbol?.let { isFund(it) } ?: false
    val etf = symbol?.let { isEtf(it) } ?: false
    // A fund's fees are typed, an ETF's filled in from IBKR's schedule and editable.
    val feesTyped = fund || etf
    // A fund's subscription or redemption is entered as an amount, which the units follow.
    val byAmount = fund && kind != TradeKinds.DIVIDEND
    val security = symbol?.let { state.securitiesBySymbol[it] }
    // What the trade is in: its security's currency, which its account must hold.
    val currency = symbol?.let { state.currencyOf(it) }
    val currencyMark = currencySymbol(currency ?: "PHP")
    // Keep the trade's own archived account pickable while editing so historical trades don't deadlock on Save.
    val formAccounts = remember(state.allAccounts, state.accounts, editing?.accountId) {
        val all = state.allAccounts.ifEmpty { state.accounts }
        all.filter { !it.archived || it.id == editing?.accountId }
    }
    val accounts = formAccounts.filter { currency == null || it.currency == currency }
    val held = state.holdings.firstOrNull { it.symbol == symbol && it.position.accountId == account }
    // What can be sold now: what is held, plus what the sell being edited already takes out of it.
    val available = (held?.units ?: 0) +
        if (editing != null && editing.kind == TradeKinds.SELL && editing.symbol == symbol && editing.accountId == account) editing.units else 0
    // A dividend is paid on what was held, so its units are filled in from the history whenever the security, the
    // account or the date changes — and left as they are otherwise, since a sell after the ex-date still earns
    // the dividend on the shares it sold. An edit opens on the units it was saved with.
    val heldBefore = if (symbol != null && account != null) unitsHeldBefore(state.trades, account!!, symbol!!, date.toString()) else 0
    val fillKey = listOf(kind, symbol, account, dateIso)
    var filledFor by rememberSaveable(
        stateSaver = listSaver<List<String?>?, String?>(save = { it ?: emptyList() }, restore = { it.ifEmpty { null } }),
    ) { mutableStateOf<List<String?>?>(if (editing != null) fillKey else null) }
    LaunchedEffect(fillKey) {
        if (kind == TradeKinds.DIVIDEND && filledFor != fillKey) units = if (heldBefore > 0) unitsInput(heldBefore) else ""
        filledFor = fillKey
    }

    val unitsValue = parseUnits(units, whole = !fund && !etf)
    val priceValue = parsePrice(price)
    val amountValue = parseMoney(amount)?.takeIf { it > 0 }
    val feesValue = if (typedFees.isBlank()) 0L else parseMoney(typedFees)?.takeIf { it >= 0 }

    // A fund's units follow its amount and NAVPU, as the trust bank works them out, whenever either changes; they
    // are left editable for a confirmation that rounded them otherwise. An edit opens on the units it was saved with.
    val unitsKey = listOf(byAmount.toString(), symbol, amount, price)
    var unitsFilledFor by rememberSaveable(
        stateSaver = listSaver<List<String?>?, String?>(save = { it ?: emptyList() }, restore = { it.ifEmpty { null } }),
    ) { mutableStateOf<List<String?>?>(if (editing != null) unitsKey else null) }
    LaunchedEffect(unitsKey) {
        if (byAmount && unitsFilledFor != unitsKey && amountValue != null && priceValue != null) {
            units = unitsInput(unitsFor(amountValue, priceValue))
        }
        unitsFilledFor = unitsKey
    }

    // What a dividend can be paid on: each security in each account it was ever traded in, plus the one being
    // edited. Picking one picks its account too, so the account is named beside a security only where the same one
    // is in two accounts and the name is what tells them apart.
    val archivedFormat = stringResource(R.string.name_archived, "%1\$s")
    val dividendSources = remember(state.trades, state.securities, formAccounts, editing, archivedFormat) {
        val names = formAccounts.associate { it.id to if (it.archived) archivedFormat.format(it.name) else it.name }
        val bySymbol = state.securities.associateBy { it.symbol }
        val pairs = (state.trades.map { it.accountId to it.symbol } + listOfNotNull(editing?.let { it.accountId to it.symbol }))
            .distinct()
            .filter { (accountId, symbol) -> accountId in names && symbol in bySymbol }
        val shared = pairs.groupBy { it.second }.filterValues { it.size > 1 }.keys
        pairs.sortedWith(compareBy({ it.second }, { names[it.first] })).map { (accountId, symbol) ->
            val name = bySymbol.getValue(symbol).name
            val head = if (isFund(symbol)) name else "${tickerOf(symbol)} · $name"
            SelectOption("$accountId|$symbol", head + if (symbol in shared) " · ${names[accountId]}" else "")
        }
    }
    val dividendSource = "$account|$symbol"

    val occurredOn = dateIso + (time?.let { "T" + it.format(TIME_FORMAT) } ?: "")
    // A back-dated sell, or a buy edited down or moved after a sell that needs it, would sell more than is held.
    val historyHolds = remember(state.trades, editing?.id, account, symbol, kind, occurredOn, unitsValue, priceValue, byAmount, amountValue) {
        unitsValue == null || priceValue == null || symbol == null || account == null ||
            positions(
                state.trades.filter { it.id != editing?.id } + Trade(
                    id = editing?.id ?: "",
                    accountId = account!!,
                    symbol = symbol!!,
                    kind = kind,
                    occurredOn = occurredOn,
                    units = unitsValue,
                    price = priceValue,
                    gross = if (byAmount) amountValue else null,
                    fees = 0,
                    amount = 0,
                    transactionId = "",
                    createdAt = editing?.createdAt ?: Instant.now().toString(),
                ),
            ) != null
    }

    // The cash before fees: a fund's amount, or the units at the price.
    val gross = if (byAmount) amountValue else if (unitsValue != null && priceValue != null) valueOf(unitsValue, priceValue) else null
    val bank = formAccounts.firstOrNull { it.id == account }?.bank
    val minCommission = Banks.minCommission(bank)
    val roundsUp = Banks.roundsFeesUp(bank)
    // What IBKR's schedule says an ETF trade costs, or its dividend has withheld: what the fees field is filled in with.
    val exchange = security?.exchange
    val etfFees = if (!etf || exchange == null || gross == null || unitsValue == null) {
        null
    } else if (kind == TradeKinds.DIVIDEND) {
        etfDividendTax(gross, exchange)
    } else {
        ibkrFees(gross, unitsValue, exchange, currency ?: "USD")
    }
    // An ETF's fees follow what IBKR's schedule works out whenever that changes, so fees typed over it stand until
    // the shares, price or kind move it; an edit opens on the fees it was saved with. As the web's form does.
    var feesFilledWith by rememberSaveable { mutableStateOf(if (editing != null) etfFees else null) }
    LaunchedEffect(etfFees) {
        if (etfFees != null && etfFees != feesFilledWith) {
            typedFees = if (etfFees > 0) toDecimalString(etfFees) else ""
            feesFilledWith = etfFees
        }
    }
    // What comes off the gross: a fund's or an ETF's typed fees, a stock dividend's final tax, or a stock trade's PSE fees.
    val fees = when {
        feesTyped -> feesValue ?: 0
        gross == null -> 0
        kind == TradeKinds.DIVIDEND -> dividendTax(gross)
        else -> pseFees(gross, kind == TradeKinds.SELL, minCommission, roundsUp).total
    }

    val form = rememberFormValidation()
    val stockField = form.field(
        "stock",
        if (etfLookupFailed) {
            stringResource(R.string.investments_etf_lookup_failed)
        } else if (security == null || kind == TradeKinds.DIVIDEND && dividendSources.none { it.value == dividendSource }) {
            stringResource(R.string.error_choose_security)
        } else {
            null
        },
    )
    val accountField = form.field(
        "account",
        when {
            accounts.any { it.id == account } -> null
            formAccounts.any { it.id == account } -> stringResource(R.string.error_account_currency, currency.orEmpty())
            else -> stringResource(if (fund) R.string.error_choose_account else R.string.error_choose_broker)
        },
    )
    val amountField = form.field("amount", if (byAmount && amountValue == null) stringResource(R.string.error_amount_number) else null)
    val unitsField = form.field(
        "units",
        when {
            unitsValue == null -> stringResource(
                when {
                    fund -> R.string.error_units_number
                    etf -> R.string.error_shares_number
                    else -> R.string.error_shares_whole
                },
            )
            kind == TradeKinds.SELL && unitsValue > available -> stringResource(R.string.error_shares_over_held, unitsText(available))
            !historyHolds -> stringResource(if (fund) R.string.error_units_over_history else R.string.error_shares_over_history)
            else -> null
        },
    )
    val priceField = form.field("price", if (priceValue == null) stringResource(R.string.error_price_number) else null)
    val feesField = form.field(
        "fees",
        when {
            !feesTyped -> null
            feesValue == null -> stringResource(R.string.error_fees_number)
            gross != null && kind != TradeKinds.BUY && gross - feesValue <= 0 -> stringResource(R.string.error_fees_too_high)
            else -> null
        },
    )

    FullScreenDialog(
        title = stringResource(if (editing != null) R.string.investments_edit_trade else R.string.investments_new_trade),
        onDismiss = onDismiss,
        onSave = submit@{
            if (!form.valid(stockField, accountField, amountField, unitsField, priceField, feesField)) {
                form.touchAll(stockField, accountField, amountField, unitsField, priceField, feesField)
                return@submit
            }
            val chosenSymbol = symbol ?: return@submit
            val chosenAccount = account ?: return@submit
            val count = unitsValue ?: return@submit
            val each = priceValue ?: return@submit
            busy.run("trade", snackbarHostState, successMessage = savedMessage, onSuccess = onDismiss) {
                onSave(TradeSubmission(chosenAccount, chosenSymbol, kind, occurredOn, count, each, if (byAmount) amountValue else null, fees))
            }
        },
        saveEnabled = true,
        submitting = busy.isBusy("trade"),
        dirty = listOf(kind, symbol, account, dateIso, timeIso, units, price, amount, typedFees) != opened,
    ) {
        ConnectedButtonGroup(
            options = KINDS,
            selected = kind,
            onSelect = { kind = it },
            label = { tradeKindLabel(it, symbol.orEmpty()) },
        )

        if (kind == TradeKinds.DIVIDEND) {
            // Only a security already traded can pay a dividend, so it is picked from those rather than searched
            // for, and the account it is in comes with it.
            DropdownField(
                label = stringResource(R.string.investments_label_security),
                value = dividendSources.firstOrNull { it.value == dividendSource }?.label ?: "",
                options = dividendSources,
                onSelect = { picked ->
                    account = picked.substringBefore('|')
                    symbol = picked.substringAfter('|')
                },
                field = stockField,
            )
        } else {
            SecurityField(
                securities = state.securities,
                selected = security,
                field = stockField,
                search = searchEtfs,
                resolve = addSecurity,
                onLookupFailed = { etfLookupFailed = it },
                onClear = { symbol = null },
                onSelect = { picked ->
                    symbol = picked.symbol
                    // The security fills in the account that already holds it, as a payee fills in the rest — or,
                    // when the account chosen does not hold its currency, the first that does.
                    val holding = state.held.firstOrNull { it.symbol == picked.symbol }
                    if (holding != null) {
                        account = holding.position.accountId
                    } else if (formAccounts.firstOrNull { it.id == account }?.currency != picked.currency) {
                        account = state.accounts.firstOrNull { !it.archived && it.currency == picked.currency }?.id
                    }
                    price = priceInput(picked.price)
                },
            )
        }

        if (kind != TradeKinds.DIVIDEND) {
            val accountLabel = { acc: dev.gavenda.yuuka.data.model.Account ->
                if (acc.archived) archivedFormat.format(acc.name) else acc.name
            }
            DropdownField(
                label = stringResource(if (fund) R.string.investments_label_fund_account else R.string.investments_label_broker),
                value = formAccounts.firstOrNull { it.id == account }?.let(accountLabel) ?: "",
                options = accounts.map { SelectOption(it.id, accountLabel(it)) },
                onSelect = { account = it },
                field = accountField,
                hint = held?.takeIf { it.units > 0 }?.let { stringResource(R.string.investments_held_hint, unitsText(it.units)) },
            )
        }

        val use24Hour = rememberUse24Hour()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PickerField(
                value = formatLongDate(dateIso),
                label = stringResource(R.string.label_date),
                onClick = { pickingDate = true },
                modifier = Modifier.weight(1f),
            )
            PickerField(
                value = time?.let { formatLocalTime(it, use24Hour) } ?: "",
                label = stringResource(R.string.label_time),
                placeholder = stringResource(R.string.placeholder_optional),
                onClick = { pickingTime = true },
                onClear = { timeIso = null },
                modifier = Modifier.weight(1f),
            )
        }

        val priceInputField = @Composable {
            YuukaTextField(
                value = price,
                onValueChange = { price = it },
                label = stringResource(
                    when {
                        kind == TradeKinds.DIVIDEND && fund -> R.string.investments_label_distribution_per_unit
                        kind == TradeKinds.DIVIDEND -> R.string.investments_label_dividend_per_share
                        fund -> R.string.investments_label_navpu
                        else -> R.string.investments_label_price
                    },
                ),
                singleLine = true,
                field = priceField,
                prefix = currencyMark,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }

        // A fund is bought for an amount and a NAVPU, which the units follow; a stock for a number of shares at a price.
        if (byAmount) {
            YuukaTextField(
                value = amount,
                onValueChange = { amount = it },
                label = stringResource(R.string.investments_label_amount),
                singleLine = true,
                field = amountField,
                prefix = currencyMark,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        if (fund) priceInputField()

        val lot = if (fund || etf) null else priceValue?.let { boardLot(it) }
        YuukaTextField(
            value = units,
            onValueChange = { units = it },
            label = stringResource(if (fund) R.string.investments_units else R.string.investments_shares),
            singleLine = true,
            field = unitsField,
            keyboardOptions = KeyboardOptions(keyboardType = if (fund || etf) KeyboardType.Decimal else KeyboardType.Number),
            // A dividend is paid on whatever was held, so the board lot means nothing there.
            hint = when {
                byAmount -> stringResource(R.string.investments_units_hint)
                kind == TradeKinds.DIVIDEND || lot == null -> null
                unitsValue != null && (unitsValue / UNIT) % lot != 0L -> stringResource(R.string.investments_odd_lot_hint, "%,d".format(lot))
                else -> stringResource(R.string.investments_board_lot_hint, "%,d".format(lot))
            },
        )

        if (kind == TradeKinds.SELL && available > 0) {
            AssistChip(
                onClick = {
                    units = unitsInput(available)
                    if (byAmount && priceValue != null) {
                        val exactAmount = toDecimalString(valueOf(available, priceValue))
                        amount = exactAmount
                        // Keep exact available units rather than letting LaunchedEffect round them from centavos.
                        unitsFilledFor = listOf(byAmount.toString(), symbol, exactAmount, price)
                    }
                },
                label = {
                    Text(
                        stringResource(
                            if (fund) R.string.investments_redeem_all else R.string.investments_sell_all,
                            unitsText(available),
                        ),
                    )
                },
            )
        }

        if (!fund) priceInputField()

        // An ETF's fees field holds IBKR's commission, or the tax withheld from a dividend.
        val feesLabel = stringResource(
            when {
                !etf -> R.string.investments_label_fees
                kind == TradeKinds.DIVIDEND -> R.string.investments_tax_withheld
                else -> R.string.investments_commission
            },
        )
        if (feesTyped) {
            YuukaTextField(
                value = typedFees,
                onValueChange = { typedFees = it },
                label = feesLabel,
                singleLine = true,
                field = feesField,
                prefix = currencyMark,
                placeholder = stringResource(R.string.placeholder_optional),
                hint = stringResource(
                    when {
                        !etf -> R.string.investments_fees_hint
                        kind != TradeKinds.DIVIDEND -> R.string.investments_ibkr_fees_hint
                        exchange == EtfExchanges.US -> R.string.investments_us_withholding_hint
                        else -> R.string.investments_ucits_withholding_hint
                    },
                ),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }

        if (gross != null && unitsValue != null) {
            Breakdown(kind, fund, feesTyped, feesLabel, currency ?: "PHP", gross, fees, held, unitsValue, minCommission, roundsUp)
        }

        if (editing != null && onDelete != null) {
            TextButton(
                onClick = onDelete,
                enabled = !busy.isBusy("trade"),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
            ) {
                Icon(
                    painterResource(R.drawable.delete_48px),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.investments_delete_trade))
            }
        }
    }

    if (pickingDate) {
        YuukaDatePickerDialog(
            initial = date,
            onDismiss = { pickingDate = false },
            onPicked = { dateIso = it.format(DateTimeFormatter.ISO_LOCAL_DATE); pickingDate = false },
        )
    }
    if (pickingTime) {
        YuukaTimePickerDialog(
            initial = time ?: LocalTime.now(),
            onDismiss = { pickingTime = false },
            onPicked = { timeIso = it.format(TIME_FORMAT); pickingTime = false },
        )
    }
}

/** How a security reads in the picker: a stock's or an ETF's ticker and name, a fund's name and the trust entity that runs it. */
private fun pickerLabel(security: Security): String =
    if (security.kind == SecurityKinds.FUND) listOfNotNull(security.name, security.provider).joinToString(" · ") else "${tickerOf(security.symbol)} · ${security.name}"

/**
 * The stock, fund or ETF, typed rather than scrolled to: the PSE lists hundreds, and the trust banks hundreds more
 * UITFs. What is typed is matched against symbols first, then names (and a fund's trust entity), and the menu offers
 * the closest few. ETFs are not all kept — there are thousands — so the ones Yahoo Finance finds for what is typed
 * ([search]) follow, and picking one asks [resolve] to add it first. Mirrors `SecurityInput.vue`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SecurityField(
    securities: List<Security>,
    selected: Security?,
    field: FieldState,
    search: suspend (String) -> List<EtfMatch>,
    resolve: suspend (String) -> Security?,
    /** Whether the ETF last picked could not be looked up, which the form says as the field's error. */
    onLookupFailed: (Boolean) -> Unit,
    onClear: () -> Unit,
    onSelect: (Security) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(selected?.let { pickerLabel(it) } ?: "") }
    LaunchedEffect(selected?.symbol) {
        if (selected != null) query = pickerLabel(selected)
    }
    var open by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(emptyList<EtfMatch>()) }
    var searching by remember { mutableStateOf(false) }
    var resolving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val needle = query.trim().uppercase()
    val exchangeLabels = mapOf(
        EtfExchanges.US to stringResource(R.string.investments_exchange_us),
        EtfExchanges.LSE to stringResource(R.string.investments_exchange_lse),
    )
    val remoteLabel = { match: EtfMatch -> "${tickerOf(match.symbol)} · ${match.name} · ${exchangeLabels[match.exchange] ?: match.exchange}" }
    // Yahoo is asked a moment after typing stops, and only for something that looks like a ticker or a name.
    LaunchedEffect(needle, selected?.symbol) {
        found = emptyList()
        searching = false
        // Nothing to ask while an ETF just picked is being looked up: what the field shows then is its label, not a query.
        if (resolving || needle.length !in 2..60 || selected != null && query == pickerLabel(selected)) return@LaunchedEffect
        delay(300)
        searching = true
        try {
            found = search(query.trim())
        } finally {
            searching = false
        }
    }
    val matches = remember(needle, securities) {
        if (needle.isEmpty() || selected != null && query == pickerLabel(selected)) {
            emptyList()
        } else {
            (
                // An ETF is typed by its ticker (`VOO`), not its symbol (`ETF-VOO`).
                securities.filter { it.symbol.startsWith(needle) || tickerOf(it.symbol).startsWith(needle) } +
                    securities.filter { it.name.uppercase().contains(needle) || it.provider?.uppercase()?.contains(needle) == true }
                )
                .distinct()
                .take(8)
        }
    }
    val kept = securities.map { it.symbol }.toSet()
    val remote = found.filter { it.symbol !in kept }
    val expanded = open && (matches.isNotEmpty() || remote.isNotEmpty())

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { open = it }, modifier = Modifier.fillMaxWidth()) {
        YuukaTextField(
            value = query,
            onValueChange = {
                query = it
                open = true
                onLookupFailed(false)
                if (selected != null && it != pickerLabel(selected)) onClear()
            },
            label = stringResource(R.string.investments_label_security),
            singleLine = true,
            field = field,
            onClear = {
                query = ""
                found = emptyList()
                open = false
                onLookupFailed(false)
                onClear()
            },
            hint = when {
                resolving -> stringResource(R.string.investments_etf_looking_up)
                searching -> stringResource(R.string.investments_etf_searching)
                else -> null
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { open = false }) {
            matches.forEach { security ->
                DropdownMenuItem(
                    text = { Text(pickerLabel(security), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        onSelect(security)
                        query = pickerLabel(security)
                        open = false
                    },
                )
            }
            remote.forEach { match ->
                DropdownMenuItem(
                    text = { Text(remoteLabel(match), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        resolving = true
                        query = remoteLabel(match)
                        open = false
                        onLookupFailed(false)
                        scope.launch {
                            val security = resolve(match.symbol)
                            resolving = false
                            if (security == null) {
                                field.touch()
                                onLookupFailed(true)
                            } else {
                                onSelect(security)
                                query = pickerLabel(security)
                            }
                        }
                    },
                )
            }
        }
    }
}

/** What the trade comes to, fee by fee, ending on the figure that moves the account's cash. */
@Composable
private fun Breakdown(
    kind: String,
    fund: Boolean,
    feesTyped: Boolean,
    feesLabel: String,
    currency: String,
    gross: Long,
    fees: Long,
    held: Holding?,
    units: Long,
    minCommission: Long,
    roundsUp: Boolean,
) {
    val sell = kind == TradeKinds.SELL
    Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FigureRow(stringResource(R.string.investments_gross)) { MoneyText(gross, currency = currency, style = MaterialTheme.typography.bodyLarge) }
            when {
                feesTyped -> FigureRow(feesLabel) {
                    MoneyText(if (kind == TradeKinds.BUY) fees else -fees, currency = currency, style = MaterialTheme.typography.bodyLarge)
                }
                kind == TradeKinds.DIVIDEND -> FigureRow(stringResource(R.string.investments_final_tax)) {
                    MoneyText(-fees, style = MaterialTheme.typography.bodyLarge)
                }
                else -> {
                    val lines = pseFees(gross, sell, minCommission, roundsUp)
                    val sign = if (sell) -1L else 1L
                    FigureRow(stringResource(R.string.investments_commission)) { MoneyText(sign * lines.commission, style = MaterialTheme.typography.bodyLarge) }
                    FigureRow(stringResource(R.string.investments_vat)) { MoneyText(sign * lines.vat, style = MaterialTheme.typography.bodyLarge) }
                    FigureRow(stringResource(R.string.investments_pse_fee)) { MoneyText(sign * lines.pseFee, style = MaterialTheme.typography.bodyLarge) }
                    FigureRow(stringResource(R.string.investments_sccp)) { MoneyText(sign * lines.sccp, style = MaterialTheme.typography.bodyLarge) }
                    if (sell) FigureRow(stringResource(R.string.investments_sales_tax)) { MoneyText(-lines.salesTax, style = MaterialTheme.typography.bodyLarge) }
                }
            }
            HorizontalDivider()
            when (kind) {
                TradeKinds.BUY -> Total(stringResource(R.string.investments_total_cost), gross + fees, currency)
                TradeKinds.SELL -> {
                    val proceeds = gross - fees
                    Total(stringResource(R.string.investments_net_proceeds), proceeds, currency)
                    if (held != null && held.units > 0 && units <= held.units) {
                        val gain = proceeds - Math.round(held.costBasis * units.toDouble() / held.units)
                        FigureRow(stringResource(R.string.investments_gain_on_sale)) {
                            MoneyText(gain, currency = currency, tone = MoneyTone.SIGNED_ALERT, explicit = true, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                else -> Total(stringResource(if (fund) R.string.investments_net_distribution else R.string.investments_net_dividend), gross - fees, currency)
            }
        }
    }
}

@Composable
private fun Total(label: String, amount: Long, currency: String) {
    FigureRow(label) { MoneyText(amount, currency = currency, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium)) }
}
