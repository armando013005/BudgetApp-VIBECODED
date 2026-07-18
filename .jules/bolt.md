# Bolt's Performance Journal

This journal records critical architectural and performance learnings discovered during the optimization of the application.

## 2024-11-21 - N+1 Flow/Room Database Query Anti-pattern
**Learning:** Using `.first()` (or any other blocking/terminal collector) on database Flows inside loops or combine blocks creates an N+1 database query bottleneck. For example, loading spending for N budgets by calling `getSpendingByCategory(...).first()` on every emission of the Budgets list queries the database N separate times sequentially. When a transaction is added or updated, the entire list updates, triggering those N queries all over again. This blocks the main thread, drains battery, and causes visible lag on the UI.
**Action:** Always fetch the required entities in bulk and aggregate/associate them in-memory. By combining `budgetRepository.getBudgetsForMonth(month, year)`, `transactionRepository.getTransactionsByDateRange(start, end)`, and `categoryDao.getAllCategories()` Flows together, we can perform standard in-memory groupings and associations (e.g., `.associateBy { it.id }` and `.groupBy { it.categoryId }`). This reduces database access from O(N) sequential queries to O(1) bulk queries per Flow emission, improving UI reactivity and lowering device overhead.

## 2024-11-22 - O(N) Plaid Sync Database Query Bottleneck
**Learning:** Mapping Plaid transactions sequentially and querying the database in every iteration of `.map` or `.forEach` to resolve the category ID (`categoryDao.getCategoryByName`) causes an N+1 database query problem. This sequentially blocks IO and degrades performance heavily when syncing a large backlog of transactions.
**Action:** Fetch all categories in bulk upfront with a single database query using `categoryDao.getAllCategoriesList()`, map them into an in-memory lookup map (`categories.associateBy { it.name }`), and resolve category IDs with fast O(1) memory lookups. This scales linearly without DB lookup overhead.
