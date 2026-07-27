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
            // Unify multiple independent Flow subscriptions inside the ViewModel into a single
            // cohesive combine block. All UI state updates (total balance, monthly spending,
            // recent transactions, category spending) occur atomically on every emission.
            // This prevents duplicate database observers (e.g. on categories), resolves race conditions
            // where separate collections reset/overwrite state fields, and reduces unnecessary UI recompositions.
            // Additionally, computing monthly/category spending in-memory from the already fetched
            // transactions in the current month range avoids redundant SQLite SUM queries.
            combine(
                accountRepository.getTotalBalance(),
                transactionRepository.getManualTransactionSum(),
                transactionRepository.getRecentTransactions(5),
                categoryDao.getAllCategories(),
                transactionRepository.getTransactionsByDateRange(start, end)
            ) { accountBalance, manualTxSum, recentTransactions, categories, currentMonthTransactions ->
                val categoryMap = categories.associateBy { it.id }

                // 1. Calculate Total Balance: Plaid-reported account balances + manual transaction adjustments
                val totalBalance = (accountBalance ?: 0.0) + manualTxSum

                // 2. Compute Monthly Spending in-memory from current month's transactions
                val monthlySpending = currentMonthTransactions.filter { it.amount < 0 }.sumOf { it.amount }

                // 3. Compute Category Spending in-memory from current month's transactions
                val spendingMap = currentMonthTransactions
                    .filter { it.amount < 0 && it.categoryId != null }
                    .groupBy { it.categoryId!! }
                    .mapValues { (_, txs) -> txs.sumOf { it.amount } }

                val categorySpendingList = categories.mapNotNull { cat ->
                    val amount = spendingMap[cat.id] ?: 0.0
                    if (amount != 0.0) CategorySpending(cat, amount) else null
                }

                DashboardUiState(
                    totalBalance = totalBalance,
                    monthlySpending = monthlySpending,
                    recentTransactions = recentTransactions,
                    categorySpending = categorySpendingList,
                    categories = categoryMap
                )
            }.collect { state ->
                _uiState.value = state
            }
        }
    }
}
