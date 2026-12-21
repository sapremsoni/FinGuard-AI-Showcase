# Test strategy

Use Vitest and React Testing Library for UI state and accessibility, JUnit and Mockito for Java domain rules, PostgreSQL Testcontainers for migrations and persistence/concurrency, Pytest for parsing/inference, OpenAPI contract comparisons and Playwright for browser workflows on Compose. Test fixtures are synthetic and versioned. Exercise ownership with two independent users and a separate ADMIN session. Use the real API and DB in end-to-end suites. Mock third parties only at controlled failure boundaries and label those cases.

| Integration chain | Minimum assertion | Phase |
|---|---|---|
| UI → auth API → DB | Register/login/rotate/revoke with stored session | 2 |
| UI → transaction API → DB | Decimal CRUD, pagination, isolation | 3 |
| Upload → parser → import → DB | Row reports, owner confirmation, deduplication | 4 |
| Transactions → analytics → UI | Reconciled totals, date boundaries and currency | 5 |
| Transactions → budgets → notifications | Threshold crossing persists exactly once under retry | 6, 13 |
| Transactions → subscriptions → reminders | Candidate confirmation controls reminders | 6, 13 |
| Payment → ledger → balance | Double entry and conservation under races | 7 |
| Transaction → model → score → alert | Persist version and reasons, verify outage fallback | 9 |
| Alert → explanation → feedback | Attribution and ownership | 10 |
| History → forecast → UI | Interval, insufficient-data state and authorized history | 11 |
| Assistant → retrieval → response | Deterministic facts match seeded ledger totals | 12 |
| Events → notifications → UI | Deduplication, persistence, reconnect and replay | 13 |
| Admin UI → aggregates | USER denied, ADMIN sees redacted metrics | 13 |
| Compose → health → application | Clean install, restart and dependency outages | 1, 15 |

E2E separately checks 1 register/login, 2 create account, 3 manual entry, 4 upload, 5 confirm import, 6 analytics, 7 create budget, 8 trigger alert, 9 simulate payment, 10 score, 11 explain, 12 submit feedback, 13 forecast, 14 assistant question, 15 read notification, 16 admin permissions, 17 export/delete, 18 restart persistence, 19 outage and recovery.

Initial performance workload is a synthetic 500-user dataset, 500 transactions/user, 25 concurrent clients over 10 minutes after a two-minute warmup. Use representative mixed requests (50% transaction lists, 30% summaries, 20% transaction writes), measure request latency at p50/p95/p99, throughput, errors and queue lag. Target p95 <500 ms for normal synchronous API operations. Report machine, versions, dataset and configuration. Report stream performance and asynchronous completion times separately. Record successful checks, failed checks, dependency blockers and not-run checks in the [test report](TEST_REPORT.md).
