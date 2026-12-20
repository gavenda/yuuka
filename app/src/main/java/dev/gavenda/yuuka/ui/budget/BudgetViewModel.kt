package dev.gavenda.yuuka.ui.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.gavenda.yuuka.data.model.*
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY
import dev.gavenda.yuuka.domain.currentMonth
import dev.gavenda.yuuka.repository.BudgetRepository
import dev.gavenda.yuuka.repository.LedgerRepository
import kotlinx.coroutines.flow.*

data class BudgetUiState(
    val month: String = currentMonth(),
    val currency: String = DEFAULT_CURRENCY,
    val summary: Summary? = null,
    val expenseBreakdown: List<CategoryBreakdown> = emptyList(),
    val incomeBreakdown: List<CategoryBreakdown> = emptyList(),
    val cashflowBreakdown: List<CategoryBreakdown> = emptyList(),
    val plannedIncome: Long = 0,
    val plannedIncomeMode: IncomePlanMode = IncomePlanMode.fixed,
    val plannedIncomeGrossAmount: Long? = null,
) {
    val totalPlanned: Long get() = expenseBreakdown.sumOf { it.planned }
    val totalActual: Long get() = expenseBreakdown.sumOf { it.actual }
    val totalAllocated: Long get() = (expenseBreakdown + cashflowBreakdown).sumOf { it.planned }
    val unallocatedIncome: Long get() = plannedIncome - totalAllocated
    val hasAnyCategories: Boolean get() = summary != null && (expenseBreakdown.isNotEmpty() || incomeBreakdown.isNotEmpty() || cashflowBreakdown.isNotEmpty())
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BudgetViewModel(
    ledgerRepository: LedgerRepository,
    private val budgetRepository: BudgetRepository,
) : ViewModel() {
    private val month = MutableStateFlow(currentMonth())

    val uiState: StateFlow<BudgetUiState> = combine(
        month,
        ledgerRepository.settings,
        month.flatMapLatest { budgetRepository.observeSummary(it) },
    ) { currentMonthValue, settings, summary ->
        val standard = summary.categories.filter { it.kind != CategoryKind.transfer }
        val expense = standard.filter { it.kind == CategoryKind.expense }.sortedByDescending { it.actual }
        val income = standard.filter { it.kind == CategoryKind.income }.sortedByDescending { it.actual }
        val cashflow = summary.categories.filter { it.kind == CategoryKind.transfer }.sortedByDescending { it.actual }

        BudgetUiState(
            month = currentMonthValue,
            currency = settings?.displayCurrency ?: DEFAULT_CURRENCY,
            summary = summary,
            expenseBreakdown = expense,
            incomeBreakdown = income,
            cashflowBreakdown = cashflow,
            plannedIncome = summary.plannedIncome,
            plannedIncomeMode = summary.plannedIncomeMode,
            plannedIncomeGrossAmount = summary.plannedIncomeGrossAmount,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetUiState())

    fun setMonth(next: String) {
        month.value = next
    }

    suspend fun setBudgetAmount(categoryId: String, amount: Long) =
        budgetRepository.setBudgetAmount(categoryId, amount)

    suspend fun setBudgetPercent(categoryId: String, percent: Double) =
        budgetRepository.setBudgetPercent(categoryId, percent)

    suspend fun setIncomePlan(amount: Long, mode: IncomePlanMode, grossAmount: Long?) =
        budgetRepository.setIncomePlan(amount, mode.name, grossAmount)
}
