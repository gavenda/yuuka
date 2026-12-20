package dev.gavenda.yuuka.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.gavenda.yuuka.data.model.Account
import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.data.model.Payee
import dev.gavenda.yuuka.data.model.Tag
import dev.gavenda.yuuka.data.model.Transaction
import dev.gavenda.yuuka.data.model.TransactionFilters
import dev.gavenda.yuuka.data.remote.ExchangeRate
import dev.gavenda.yuuka.domain.*
import dev.gavenda.yuuka.repository.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class TransactionsUiState(
    val currency: String = DEFAULT_CURRENCY,
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val defaultAccountId: String? = null,
    /** What the filters are narrowed to, in the order it was picked; empty means unfiltered. */
    val accountFilter: Set<String> = emptySet(),
    val categoryFilter: Set<String> = emptySet(),
    val tagFilter: Set<String> = emptySet(),
    val searchText: String = "",
    val rows: List<TransactionRow> = emptyList(),
    val loaded: Boolean = false,
    /** Names entered before, which the form's payee field offers back. */
    val payees: List<Payee> = emptyList(),
)

enum class SaveResultKind { TRANSACTION_ADDED, TRANSACTION_UPDATED, TRANSFER_ADDED, TRANSFER_UPDATED }

data class RoundUpNotice(val amount: Long, val currency: String, val accountName: String)

data class CashbackNotice(val amount: Long, val currency: String)

data class TransactionSaveResult(
    val kind: SaveResultKind,
    val roundUp: RoundUpNotice? = null,
    val cashback: CashbackNotice? = null,
)

sealed interface TransactionSubmission {
    data class Plain(
        val accountId: String,
        val categoryId: String?,
        val amount: Long,
        val occurredOn: String,
        val payee: String,
        val notes: String,
        val tagIds: List<String>,
    ) : TransactionSubmission

    data class Transfer(
        val fromAccountId: String,
        val toAccountId: String,
        val categoryId: String?,
        val amount: Long,
        /** What arrived, in the destination's currency; [amount] between two accounts of one currency. */
        val toAmount: Long,
        val occurredOn: String,
        val payee: String,
        val notes: String,
        val tagIds: List<String>,
        /** What it cost, an expense on the source account; null for none (and, on an edit, takes one off). */
        val fee: TransferFee?,
        /** On an edit, the fee the form read the transfer as having, which may not be in the copy. */
        val feeId: String? = null,
    ) : TransactionSubmission
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)
class TransactionsViewModel(
    private val ledgerRepository: LedgerRepository,
    private val transactionRepository: TransactionRepository,
    private val payeeRepository: PayeeRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(TransactionsUiState())
    val uiState: StateFlow<TransactionsUiState> = _uiState.asStateFlow()

    private val filterKey = MutableStateFlow(TransactionFilters())
    private val searchInput = MutableStateFlow("")

    private fun currentFilters() = TransactionFilters(
        accountIds = _uiState.value.accountFilter,
        categoryIds = _uiState.value.categoryFilter,
        tagIds = _uiState.value.tagFilter,
        search = _uiState.value.searchText.trim().ifBlank { null },
    )

    init {
        viewModelScope.launch {
            combine(
                ledgerRepository.accounts,
                ledgerRepository.categories,
                ledgerRepository.tags,
                ledgerRepository.settings,
                payeeRepository.payees,
            ) { accounts, categories, tags, settings, payees ->
                { state: TransactionsUiState ->
                    state.copy(
                        accounts = accounts,
                        categories = categories,
                        tags = tags,
                        currency = settings?.displayCurrency ?: DEFAULT_CURRENCY,
                        defaultAccountId = settings?.defaultAccountId,
                        payees = payees,
                    )
                }
            }.collect { apply -> _uiState.update(apply) }
        }

        viewModelScope.launch {
            searchInput.debounce(250.milliseconds).distinctUntilChanged().collect {
                filterKey.value = currentFilters()
            }
        }

        viewModelScope.launch {
            filterKey
                .flatMapLatest { f ->
                    transactionRepository.observeFiltered(f).map(::mergeTransferRows).flowOn(Dispatchers.Default)
                }
                .collect { rows -> _uiState.update { it.copy(rows = rows, loaded = true) } }
        }
    }

    fun setAccountFilter(accountIds: Set<String>) {
        _uiState.update { it.copy(accountFilter = accountIds) }
        filterKey.value = currentFilters()
    }

    fun setCategoryFilter(categoryIds: Set<String>) {
        _uiState.update { it.copy(categoryFilter = categoryIds) }
        filterKey.value = currentFilters()
    }

    fun setTagFilter(tagIds: Set<String>) {
        _uiState.update { it.copy(tagFilter = tagIds) }
        filterKey.value = currentFilters()
    }

    fun setSearchText(text: String) {
        _uiState.update { it.copy(searchText = text) }
        searchInput.value = text
    }

    /** Saves the form, a new row when [editing] is null, and returns the structured outcome for localized confirmation. */
    suspend fun save(editing: Transaction?, submission: TransactionSubmission): TransactionSaveResult {
        var createdAutomations: CreateTransactionResult? = null

        when (submission) {
            is TransactionSubmission.Plain -> if (editing != null) {
                transactionRepository.updateTransaction(
                    editing.id,
                    submission.accountId,
                    submission.categoryId,
                    submission.amount,
                    submission.occurredOn,
                    submission.payee,
                    submission.notes,
                    submission.tagIds,
                )
            } else {
                createdAutomations = transactionRepository.createTransaction(
                    submission.accountId,
                    submission.categoryId,
                    submission.amount,
                    submission.occurredOn,
                    submission.payee,
                    submission.notes,
                    submission.tagIds,
                )
            }

            is TransactionSubmission.Transfer -> {
                val transferId = editing?.transferId
                if (transferId != null) {
                    transactionRepository.updateTransfer(
                        transferId,
                        editing.id,
                        submission.fromAccountId,
                        submission.toAccountId,
                        submission.categoryId,
                        submission.amount,
                        submission.toAmount,
                        submission.occurredOn,
                        submission.payee,
                        submission.notes,
                        submission.tagIds,
                        submission.fee,
                        submission.feeId,
                    )
                } else {
                    transactionRepository.createTransfer(
                        submission.fromAccountId,
                        submission.toAccountId,
                        submission.categoryId,
                        submission.amount,
                        submission.toAmount,
                        submission.occurredOn,
                        submission.payee,
                        submission.notes,
                        submission.tagIds,
                        submission.fee,
                    )
                }
            }
        }

        val isEditing = editing != null
        val kind = when (submission) {
            is TransactionSubmission.Transfer -> if (isEditing) SaveResultKind.TRANSFER_UPDATED else SaveResultKind.TRANSFER_ADDED
            is TransactionSubmission.Plain -> if (isEditing) SaveResultKind.TRANSACTION_UPDATED else SaveResultKind.TRANSACTION_ADDED
        }
        val roundUpNotice = createdAutomations?.roundUp?.let {
            val currency = _uiState.value.accounts.firstOrNull { acc -> acc.id == it.accountId }?.currency ?: _uiState.value.currency
            RoundUpNotice(it.amount, currency, it.accountName.orEmpty())
        }
        val cashbackNotice = createdAutomations?.cashback?.let {
            val currency = _uiState.value.accounts.firstOrNull { acc -> acc.id == it.accountId }?.currency ?: _uiState.value.currency
            CashbackNotice(it.amount, currency)
        }
        return TransactionSaveResult(kind, roundUpNotice, cashbackNotice)
    }

    /** A transfer whole — outflow, inflow, then its fee — or null when it cannot be had. */
    suspend fun transfer(transferId: String): List<Transaction>? =
        try {
            transactionRepository.transfer(transferId)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }

    /** The fee the transfer being edited already cost, for its form; null when it cost none. */
    suspend fun transferFee(transferId: String): Transaction? = transfer(transferId)?.firstOrNull { it.feeTransferId == transferId }

    /** The rate a transfer's form suggests, or null when it cannot be had (offline, or a pair nobody quotes). */
    suspend fun exchangeRate(from: String, to: String, date: String): ExchangeRate? =
        try {
            transactionRepository.exchangeRate(from, to, date)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }

    /** Deletes [transaction], and the other side with it when it is a transfer's. */
    suspend fun delete(transaction: Transaction) = transactionRepository.deleteTransactionOrTransfer(transaction)
}
