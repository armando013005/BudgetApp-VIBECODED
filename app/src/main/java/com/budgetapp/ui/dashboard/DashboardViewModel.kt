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
            // Unify multiple independent Flow subscriptions inside ViewModels into a single cohesive combine(...) block.
            // Compute aggregate metrics (totalBalance and monthlySpending) in-memory from detailed lists already fetched
            // rather than executing separate SQLite aggregate queries (e.g., SUM). This prevents duplicate database observers,
            // ensures atomic state updates, eliminates flickering race conditions, and reduces UI recompositions.
            combine(
                accountRepository.getAllAccounts(),
                transactionRepository.getManualTransactionSum(),
                transactionRepository.getTransactionsByDateRange(start, end),
                transactionRepository.getRecentTransactions(5),
                categoryDao.getAllCategories()
            ) { accounts, manualTxSum, transactions, recent, categories ->
                val categoryMap = categories.associateBy { it.id }

                // 1. Total balance: Plaid-reported account balances + manual transaction adjustments
                val accountBalance = accounts.sumOf { it.balance }
                val totalBalance = accountBalance + manualTxSum

                // 2. Monthly spending (computed in-memory from monthly transactions instead of separate database query)
                val monthlySpending = transactions
                    .filter { it.amount < 0 }
                    .sumOf { it.amount }

                // 3. Category spending (computed reactively in-memory to avoid extra DB query/observers and race conditions)
                val spendingMap = transactions
                    .filter { it.amount < 0 && it.categoryId != null }
                    .groupBy { it.categoryId!! }
                    .mapValues { (_, txs) -> txs.sumOf { it.amount } }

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
