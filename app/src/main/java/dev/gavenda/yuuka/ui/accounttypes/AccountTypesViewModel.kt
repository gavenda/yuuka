package dev.gavenda.yuuka.ui.accounttypes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.gavenda.yuuka.data.model.AccountType
import dev.gavenda.yuuka.repository.LedgerRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class AccountTypesUiState(val types: List<AccountType> = emptyList())

/** Mirrors `AccountTypesView.vue`. */
class AccountTypesViewModel(private val ledgerRepository: LedgerRepository) : ViewModel() {
    val uiState: StateFlow<AccountTypesUiState> = ledgerRepository.accountTypes
        .map(::AccountTypesUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountTypesUiState())

    /** New types go after the existing ones rather than at the top. */
    suspend fun create(name: String) {
        val sortOrder = uiState.value.types.maxOfOrNull { it.sortOrder }?.plus(1) ?: 0
        ledgerRepository.createAccountType(name, sortOrder)
    }

    /**
     * The active types in the order they were dragged into. Archived types are not dragged, and keep their
     * order after the active ones, as the API lists them.
     */
    suspend fun reorder(activeIds: List<String>) {
        val archived = uiState.value.types.filter { it.archived }.map { it.id }
        ledgerRepository.reorderAccountTypes(activeIds + archived)
    }

    suspend fun rename(id: String, name: String) = ledgerRepository.renameAccountType(id, name)

    suspend fun setArchived(id: String, archived: Boolean) = ledgerRepository.setAccountTypeArchived(id, archived)

    suspend fun delete(id: String) = ledgerRepository.deleteAccountType(id)
}
