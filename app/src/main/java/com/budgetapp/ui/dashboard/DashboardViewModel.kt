package com.budgetapp.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.budgetapp.data.local.entity.CategoryEntity
import com.budgetapp.data.local.entity.TransactionEntity
import com.budgetapp.data.local.dao.CategoryDao
import com.budgetapp.data.repository.AccountRepository
import com.budgetapp.data.repository.TransactionRepository
import com.budgetapp.util.DateUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CategorySpending(
    val category: CategoryEntity,
    val amount: Double
)

data class DashboardUiState(
    val totalBalance: Double = 0.0,
    val monthlySpending: Double = 0.0,
    val recentTransactions: List<TransactionEntity> = emptyList(),
    val categorySpending: List<CategorySpending> = emptyList(),
    val categories: Map<Int, CategoryEntity> = emptyMap()
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val transactionRepository: TransactionRepository,
    private val categoryDao: CategoryDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState

    init {
        loadDashboard()
    }

    private fun loadDashboard() {
        val month = DateUtils.getCurrentMonth()
        val year = DateUtils.getCurrentYear()
        val (start, end) = DateUtils.getMonthStartEnd(month, year)

        viewModelScope.launch {
            // Combine all dashboard data into a single unified Flow.
            // This avoids redundant subscription to categoryDao.getAllCategories(),
            // calculates monthly spending in-memory to eliminate an extra SQLite aggregate query,
            // and updates UI state atomically to reduce recompositions.
            combine(
                accountRepository.getTotalBalance(),
                transactionRepository.getManualTransactionSum(),
                transactionRepository.getRecentTransactions(5),
                categoryDao.getAllCategories(),
                transactionRepository.getTransactionsByDateRange(start, end)
            ) { accountBalance, manualTxSum, recent, categories, transactions ->
                val categoryMap = categories.associateBy { it.id }

                // Total balance = Plaid-reported account balances + manual transaction adjustments
                val totalBalance = (accountBalance ?: 0.0) + manualTxSum

                // Calculate spending per category and total monthly spending in-memory.
                // This eliminates the N+1 queries and removes the extra aggregate query from Room.
                val spendingMap = transactions
                    .filter { it.amount < 0 && it.categoryId != null }
                    .groupBy { it.categoryId!! }
                    .mapValues { (_, txs) -> txs.sumOf { it.amount } }

                val monthlySpending = transactions
                    .filter { it.amount < 0 }
                    .sumOf { it.amount }

                val categorySpending = categories.mapNotNull { cat ->
                    val amount = spendingMap[cat.id] ?: 0.0
                    if (amount != 0.0) CategorySpending(cat, amount) else null
                }

                DashboardUiState(
                    totalBalance = totalBalance,
                    monthlySpending = monthlySpending,
                    recentTransactions = recent,
                    categorySpending = categorySpending,
                    categories = categoryMap
                )
            }.collect { state ->
                _uiState.value = state
            }
        }
    }
}
