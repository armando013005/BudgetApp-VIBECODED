package com.budgetapp.ui.budgets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.budgetapp.data.local.dao.CategoryDao
import com.budgetapp.data.local.entity.BudgetEntity
import com.budgetapp.data.local.entity.CategoryEntity
import com.budgetapp.data.repository.BudgetRepository
import com.budgetapp.data.repository.TransactionRepository
import com.budgetapp.util.DateUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BudgetItem(
    val budget: BudgetEntity,
    val category: CategoryEntity,
    val spent: Double,
    val percentage: Float
)

data class BudgetsUiState(
    val budgetItems: List<BudgetItem> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val currentMonth: Int = DateUtils.getCurrentMonth(),
    val currentYear: Int = DateUtils.getCurrentYear()
)

@HiltViewModel
class BudgetsViewModel @Inject constructor(
    private val budgetRepository: BudgetRepository,
    private val transactionRepository: TransactionRepository,
    private val categoryDao: CategoryDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(BudgetsUiState())
    val uiState: StateFlow<BudgetsUiState> = _uiState

    init {
        loadBudgets()
    }

    private fun loadBudgets() {
        val month = _uiState.value.currentMonth
        val year = _uiState.value.currentYear
        val (start, end) = DateUtils.getMonthStartEnd(month, year)

        viewModelScope.launch {
            // Combine budgets, transactions for current month range, and all categories.
            // This eliminates N+1 database queries per budget item and avoids multiple active
            // Flow collectors/subscriptions on categoryDao.getAllCategories(), performing all
            // spending calculations reactively in-memory and updating uiState atomically.
            combine(
                budgetRepository.getBudgetsForMonth(month, year),
                transactionRepository.getTransactionsByDateRange(start, end),
                categoryDao.getAllCategories()
            ) { budgets, transactions, categories ->
                val categoriesMap = categories.associateBy { it.id }
                val spendingMap = transactions
                    .filter { it.amount < 0 && it.categoryId != null }
                    .groupBy { it.categoryId!! }
                    .mapValues { (_, txs) -> txs.sumOf { it.amount } }

                val items = budgets.mapNotNull { budget ->
                    val category = categoriesMap[budget.categoryId] ?: return@mapNotNull null
                    val spent = spendingMap[budget.categoryId] ?: 0.0
                    val spentAbs = kotlin.math.abs(spent)
                    val percentage = if (budget.monthlyLimit > 0) (spentAbs / budget.monthlyLimit).toFloat().coerceIn(0f, 1.5f) else 0f
                    BudgetItem(budget, category, spentAbs, percentage)
                }

                BudgetsUiState(
                    budgetItems = items,
                    categories = categories,
                    currentMonth = month,
                    currentYear = year
                )
            }.collect { state ->
                _uiState.value = state
            }
        }
    }

    fun addBudget(categoryId: Int, monthlyLimit: Double) {
        viewModelScope.launch {
            budgetRepository.addBudget(
                BudgetEntity(
                    categoryId = categoryId,
                    monthlyLimit = monthlyLimit,
                    month = _uiState.value.currentMonth,
                    year = _uiState.value.currentYear
                )
            )
        }
    }

    fun deleteBudget(budget: BudgetEntity) {
        viewModelScope.launch {
            budgetRepository.deleteBudget(budget)
        }
    }
}
