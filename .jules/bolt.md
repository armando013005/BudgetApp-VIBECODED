# Bolt's Performance Journal

This journal records critical architectural and performance learnings discovered during the optimization of the application.

## 2024-11-21 - N+1 Flow/Room Database Query Anti-pattern
**Learning:** Using `.first()` (or any other blocking/terminal collector) on database Flows inside loops or combine blocks creates an N+1 database query bottleneck. For example, loading spending for N budgets by calling `getSpendingByCategory(...).first()` on every emission of the Budgets list queries the database N separate times sequentially. When a transaction is added or updated, the entire list updates, triggering those N queries all over again. This blocks the main thread, drains battery, and causes visible lag on the UI.
**Action:** Always fetch the required entities in bulk and aggregate/associate them in-memory. By combining `budgetRepository.getBudgetsForMonth(month, year)`, `transactionRepository.getTransactionsByDateRange(start, end)`, and `categoryDao.getAllCategories()` Flows together, we can perform standard in-memory groupings and associations (e.g., `.associateBy { it.id }` and `.groupBy { it.categoryId }`). This reduces database access from O(N) sequential queries to O(1) bulk queries per Flow emission, improving UI reactivity and lowering device overhead.

## 2024-11-21 - N+1 Sequential Database Queries in Plaid Transaction Sync
**Learning:** Resolving Category IDs by calling a database lookup `categoryDao.getCategoryByName(...)` inside a transaction loop during Plaid sync creates a major O(N) sequential query bottleneck on the background/database thread. When a user syncs accounts with multiple new transactions, this blocks execution and increases latency significantly.
**Action:** Always preload lookup entities in bulk. Preload the small categories list with a single bulk query `categoryDao.getAllCategoriesList()` and associate them in-memory into a lookup map before mapping transactions. This reduces database queries from O(N) to O(1), making synchronization lightning fast.
