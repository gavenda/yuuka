package dev.gavenda.yuuka.ui.categories

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.gavenda.yuuka.R
import dev.gavenda.yuuka.data.model.Category
import dev.gavenda.yuuka.data.model.CategoryKind
import dev.gavenda.yuuka.repository.LedgerRepository
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class CategoryFamily(val parent: Category, val children: List<Category>)

data class CategorySection(
    val key: String,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    val kind: CategoryKind,
    val families: List<CategoryFamily>,
)

data class CategoriesUiState(val categories: List<Category> = emptyList(), val showArchived: Boolean = false) {
    val archivedCount: Int get() = categories.count { it.archived }

    /**
     * Three sections, each a list of top-level categories with their own
     * children beneath. Cashflow is separated out because those categories
     * belong to transfers rather than to spending. Mirrors `CategoriesView.vue`.
     */
    val sections: List<CategorySection>
        get() {
            val visible = categories.filter { showArchived || !it.archived }

            fun familiesFor(match: (Category) -> Boolean) = visible
                .filter { it.parentId == null && match(it) }
                .map { parent -> CategoryFamily(parent, visible.filter { it.parentId == parent.id }) }

            return listOf(
                CategorySection(
                    "expense",
                    R.string.category_kind_expense,
                    R.string.category_section_expense_desc,
                    CategoryKind.expense,
                    familiesFor { it.kind == CategoryKind.expense },
                ),
                CategorySection(
                    "income",
                    R.string.category_kind_income,
                    R.string.category_section_income_desc,
                    CategoryKind.income,
                    familiesFor { it.kind == CategoryKind.income },
                ),
                CategorySection(
                    "cashflow",
                    R.string.category_kind_cashflow,
                    R.string.category_section_cashflow_desc,
                    CategoryKind.transfer,
                    familiesFor { it.kind == CategoryKind.transfer },
                ),
            )
        }
}

/** Mirrors `CategoriesView.vue`. */
class CategoriesViewModel(private val ledgerRepository: LedgerRepository) : ViewModel() {
    private val showArchived = MutableStateFlow(false)

    val uiState: StateFlow<CategoriesUiState> = combine(ledgerRepository.categories, showArchived, ::CategoriesUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState())

    fun toggleShowArchived() {
        showArchived.value = !showArchived.value
    }

    suspend fun createCategory(name: String, kind: CategoryKind, color: String, parentId: String?) =
        ledgerRepository.createCategory(name, kind, color, parentId)

    /** Updates name, kind (for top-level categories), colour, and parent (for leaf categories). */
    suspend fun updateCategory(id: String, name: String, kind: CategoryKind, color: String, parentId: String?) =
        ledgerRepository.updateCategory(id, name, kind, color, parentId = parentId, updateParent = true)

    suspend fun setArchived(id: String, archived: Boolean) = ledgerRepository.setCategoryArchived(id, archived)

    suspend fun deleteCategory(id: String) = ledgerRepository.deleteCategory(id)
}
