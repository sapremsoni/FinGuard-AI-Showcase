# Requirements baseline

| Module | Required outcome | Phase |
|---|---|---|
| Identity | Registration, login/logout, rotating and revocable sessions, reset, profile, roles, export and deletion | 2 |
| Accounts and transactions | Multi-account CRUD, categories, history, search, sorting, filtering, pagination, duplicate handling and decimal export | 3 |
| Statements | CSV and text PDF adapters, explicit unsupported format, normalized preview, confirm, errors and import history | 4 |
| Analytics | Income, expense, savings, balances, grouped trends, comparisons, health calculation and recent activity with date filters | 5, 6, 9 |
| Budgets and savings | Monthly/category limits, utilization, thresholds, history and transaction-backed savings goals | 6 |
| Subscriptions | Evidence-based candidates, manual confirmation/correction, next estimate, cost and recurring history | 6, 13 |
| Simulation | Synthetic accounts, debit/credit, card/UPI/transfer scenarios, ledger and duplicate/concurrency handling | 7 |
| Risk | Rules, anomaly and supervised ML, legitimate historical features, calibrated classification and outage fallback | 8–9 |
| Explainability | Versioned persisted contributions, reasons, user review and false-positive/negative feedback | 10 |
| Forecast | Monthly and category estimates, uncertainty, temporal backtests and insufficient-data state | 11 |
| Assistant | Authorized financial questions with deterministic facts, optional Ollama interpretation and conversation history | 12 |
| Documents | Statement, salary slip, invoice, receipt and loan formats, extracted fields/confidence, corrections and deletion | 4 |
| Notifications | Persistent user inbox, preferences, fraud/budget/import/reminder events and resumable real-time delivery | 13 |
| Administration | Least-privilege aggregate health, fraud/model stats, import/error monitoring, audited user administration | 13 |

A feature is accepted only with wired authorized UI/API/storage paths and applicable tests. Account data and simulator data use separate ledgers. Charts and summaries derive from persisted data. Display source periods, currencies, uncertainty and the status of optional services. User-facing changes include accessible loading, empty, validation and error states and light/dark themes.

Targets include at least 80% meaningful core backend coverage, normal API p95 below 500 ms under the documented workload, model precision at least 85% and recall at least 90% on a locked test split, and zero known unresolved critical vulnerabilities or cross-user leaks in tested workflows. Report observed results and limitations against these targets.
