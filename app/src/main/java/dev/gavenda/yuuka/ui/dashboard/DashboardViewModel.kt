package dev.gavenda.yuuka.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.gavenda.yuuka.data.model.Subscription
import dev.gavenda.yuuka.data.model.Summary
import dev.gavenda.yuuka.data.model.Trend
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY
import dev.gavenda.yuuka.domain.InvestmentSummary
import dev.gavenda.yuuka.domain.holdings
import dev.gavenda.yuuka.domain.investmentSummary
import dev.gavenda.yuuka.domain.currentMonth
import dev.gavenda.yuuka.repository.BudgetRepository
import dev.gavenda.yuuka.repository.InvestmentRepository
import dev.gavenda.yuuka.repository.LedgerRepository
import dev.gavenda.yuuka.repository.SubscriptionRepository
import kotlinx.coroutines.flow.*

data class DashboardUiState(
    val month: String = currentMonth(),
    val currency: String = DEFAULT_CURRENCY,
    val summary: Summary? = null,
    /** The month before's summary, which "Where the money went" is compared with; null until it is known. */
    val previous: Summary? = null,
    /** Every subscription, for what is still to post this month. */
    val subscriptions: List<Subscription> = emptyList(),
    /** The months up to the one on show, for the trend charts; null until known. */
    val trend: Trend? = null,
    /** The holdings at their latest close, as Investments shows them; null with nothing held. */
    val investments: InvestmentSummary? = null,
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DashboardViewModel(
    ledgerRepository: LedgerRepository,
    budgetRepository: BudgetRepository,
    subscriptionRepository: SubscriptionRepository,
    investmentRepository: InvestmentRepository,
) : ViewModel() {
    private val month = MutableStateFlow(currentMonth())

    val uiState: StateFlow<DashboardUiState> = combine(
        month,
        ledgerRepository.settings,
        month.flatMapLatest { budgetRepository.observeDashboard(it) },
        subscriptionRepository.subscriptions,
        combine(investmentRepository.trades, investmentRepository.securities, ledgerRepository.settings) { trades, securities, settings ->
            investmentSummary(
                holdings(trades, securities.associateBy { it.symbol }, { null }),
                first = settings?.displayCurrency ?: DEFAULT_CURRENCY,
            )
        },
    ) { currentMonthValue, settings, snapshot, subscriptions, investments ->
        DashboardUiState(
            month = currentMonthValue,
            currency = settings?.displayCurrency ?: DEFAULT_CURRENCY,
            summary = snapshot.summary,
            previous = snapshot.previous,
            subscriptions = subscriptions,
            trend = snapshot.trend,
            investments = investments,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    fun setMonth(next: String) {
        month.value = next
    }
}
