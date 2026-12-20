package dev.gavenda.yuuka.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.gavenda.yuuka.data.model.Account
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY
import dev.gavenda.yuuka.repository.LedgerRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class SettingsUiState(
    val displayCurrency: String = DEFAULT_CURRENCY,
    val defaultAccountId: String? = null,
    val accounts: List<Account> = emptyList(),
)

class SettingsViewModel(
    private val ledgerRepository: LedgerRepository,
) : ViewModel() {
    val uiState: StateFlow<SettingsUiState> = combine(ledgerRepository.settings, ledgerRepository.accounts) { settings, accounts ->
        SettingsUiState(
            displayCurrency = settings?.displayCurrency ?: DEFAULT_CURRENCY,
            defaultAccountId = settings?.defaultAccountId,
            accounts = accounts.filter { !it.archived },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /**
     * Only changed fields are sent; a default account that is null now but was set is cleared,
     * rather than left out of the write.
     */
    suspend fun save(displayCurrency: String, defaultAccountId: String?) {
        val stored = uiState.value
        ledgerRepository.updateSettings(
            displayCurrency = displayCurrency.takeIf { it != stored.displayCurrency },
            defaultAccountId = defaultAccountId,
            clearDefaultAccount = defaultAccountId == null && stored.defaultAccountId != null,
        )
    }
}
