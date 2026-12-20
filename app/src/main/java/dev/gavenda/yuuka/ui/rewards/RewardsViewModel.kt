package dev.gavenda.yuuka.ui.rewards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.gavenda.yuuka.data.model.Account
import dev.gavenda.yuuka.data.model.CashbackRule
import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.data.model.InterestFrequency
import dev.gavenda.yuuka.data.model.InterestRule
import dev.gavenda.yuuka.data.model.Payee
import dev.gavenda.yuuka.repository.LedgerRepository
import dev.gavenda.yuuka.repository.PayeeRepository
import dev.gavenda.yuuka.repository.RewardRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class RewardsUiState(
    val interestRules: List<InterestRule> = emptyList(),
    val cashbackRules: List<CashbackRule> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val payees: List<Payee> = emptyList(),
    val defaultAccountId: String? = null,
)

data class InterestRuleSubmission(
    val accountId: String,
    val categoryId: String?,
    val annualRateBp: Int,
    val frequency: InterestFrequency,
    val withholdingTaxBp: Int,
    val balanceCap: Long?,
    /** Null when editing left the start date alone, so the schedule is not restarted. */
    val startOn: String?,
)

data class CashbackRuleSubmission(
    val accountId: String,
    val categoryId: String?,
    val rateBp: Int,
    val monthlyCap: Long?,
)

class RewardsViewModel(
    private val rewardRepository: RewardRepository,
    ledgerRepository: LedgerRepository,
    payeeRepository: PayeeRepository,
) : ViewModel() {
    val uiState: StateFlow<RewardsUiState> = combine(
        rewardRepository.interestRules,
        rewardRepository.cashbackRules,
        ledgerRepository.accounts,
        ledgerRepository.categories,
        payeeRepository.payees,
        ledgerRepository.settings,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        RewardsUiState(
            interestRules = values[0] as List<InterestRule>,
            cashbackRules = values[1] as List<CashbackRule>,
            accounts = values[2] as List<Account>,
            categories = values[3] as List<Category>,
            payees = values[4] as List<Payee>,
            defaultAccountId = (values[5] as dev.gavenda.yuuka.data.model.Settings?)?.defaultAccountId,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RewardsUiState())

    suspend fun saveInterestRule(id: String?, submission: InterestRuleSubmission) {
        with(submission) {
            if (id == null) {
                rewardRepository.createInterestRule(
                    accountId = accountId,
                    categoryId = categoryId,
                    annualRateBp = annualRateBp,
                    frequency = frequency,
                    withholdingTaxBp = withholdingTaxBp,
                    balanceCap = balanceCap,
                    startOn = requireNotNull(startOn),
                )
            } else {
                rewardRepository.updateInterestRule(
                    id = id,
                    accountId = accountId,
                    categoryId = categoryId,
                    annualRateBp = annualRateBp,
                    frequency = frequency,
                    withholdingTaxBp = withholdingTaxBp,
                    balanceCap = balanceCap,
                    startOn = startOn,
                )
            }
        }
    }

    suspend fun setInterestEnabled(id: String, enabled: Boolean) = rewardRepository.setInterestEnabled(id, enabled)

    suspend fun deleteInterestRule(id: String) = rewardRepository.deleteInterestRule(id)

    suspend fun saveCashbackRule(id: String?, submission: CashbackRuleSubmission) {
        with(submission) {
            if (id == null) {
                rewardRepository.createCashbackRule(
                    accountId = accountId,
                    categoryId = categoryId,
                    rateBp = rateBp,
                    monthlyCap = monthlyCap,
                )
            } else {
                rewardRepository.updateCashbackRule(
                    id = id,
                    accountId = accountId,
                    categoryId = categoryId,
                    rateBp = rateBp,
                    monthlyCap = monthlyCap,
                )
            }
        }
    }

    suspend fun setCashbackEnabled(id: String, enabled: Boolean) = rewardRepository.setCashbackEnabled(id, enabled)

    suspend fun deleteCashbackRule(id: String) = rewardRepository.deleteCashbackRule(id)
}
