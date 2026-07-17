# Bolt's Performance Journal

This journal records critical architectural and performance learnings discovered during the optimization of the application.

## 2024-11-21 - N+1 Flow/Room Database Query Anti-pattern
**Learning:** Using `.first()` (or any other blocking/terminal collector) on database Flows inside loops or combine blocks creates an N+1 database query bottleneck. For example, loading spending for N budgets by calling `getSpendingByCategory(...).first()` on every emission of the Budgets list queries the database N separate times sequentially. When a transaction is added or updated, the entire list updates, triggering those N queries all over again. This blocks the main thread, drains battery, and causes visible lag on the UI.
**Action:** Always fetch the required entities in bulk and aggregate/associate them in-memory. By combining `budgetRepository.getBudgetsForMonth(month, year)`, `transactionRepository.getTransactionsByDateRange(start, end)`, and `categoryDao.getAllCategories()` Flows together, we can perform standard in-memory groupings and associations (e.g., `.associateBy { it.id }` and `.groupBy { it.categoryId }`). This reduces database access from O(N) sequential queries to O(1) bulk queries per Flow emission, improving UI reactivity and lowering device overhead.

## 2024-11-22 - N+1 Query in Bulk Transaction Synchronization
**Learning:** During bulk transaction synchronization from external providers like Plaid, resolving properties sequentially (e.g., matching a Plaid category to a database category entity by name via `getCategoryByName()`) inside a loop/mapping results in a critical N+1 database query bottleneck. For importing N new transactions, this triggers N sequential SQLite select queries, blocking repository execution.
**Action:** Always pre-fetch the lookup reference collection (such as categories) in bulk using a single query (e.g., `getAllCategoriesList()`), associate them in-memory (e.g., `associateBy { it.name }`), and perform the resolution in O(1) via the associated map inside the loop.
