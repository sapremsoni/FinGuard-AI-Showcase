# Phase dependencies and approval gates

The approved phase order is sequential. The table identifies direct technical dependencies in addition to the previous phase's approval gate. Every phase also requires applicable checks and regression evidence per [AGENTS.md](AGENTS.md).

```mermaid
flowchart LR
  P0[0 Design] --> P1[1 Foundation] --> P2[2 Identity] --> P3[3 Accounts and records]
  P3 --> P4[4 Import and documents] --> P5[5 Analytics] --> P6[6 Plans and recurring payments]
  P6 --> P7[7 Simulation] --> P8[8 Training] --> P9[9 Risk integration] --> P10[10 Explanations]
  P10 --> P11[11 Forecasts] --> P12[12 Assistant] --> P13[13 Notifications and admin]
  P13 --> P14[14 Hardening] --> P15[15 Integration] --> P16[16 UI handoff] --> P17[17 Deployment]
  P3 -.-> P7
  P7 -.-> P9
  P5 -.-> P11
  P5 -.-> P12
  P6 -.-> P13
  P9 -.-> P13
```

| Phase | Direct technical dependencies | Measurable exit evidence |
|---|---|---|
| 0 Design and environment | Brief and workspace | Probe all eight requested tools and Docker daemon; document architecture, 14 modules, 18 gates, schema, API and threat model; validate doc links and diagrams |
| 1 Foundation | 0 | Reproducible clean Compose startup; three service health checks; frontend observes backend-backed DB readiness; backend authenticated call reaches Python; Flyway migrates empty PostgreSQL; Python failure handled; CI validates build and versions |
| 2 Identity | 1 | Browser register/login against DB; assert invalid credentials, reset expiry/reuse, JWT expiry, rotation and concurrent refresh, revocation/logout, RBAC, data isolation, profile export/delete |
| 3 Accounts and records | 2 | Browser account and transaction CRUD; assert exact decimal round trips and totals, revision races, duplicates, filters, ordered pagination and foreign user denial |
| 4 Import and documents | 3 | CSV and text PDF upload, parsed preview, confirm and refreshed transaction UI; tests for duplicate, malformed, scanned, partial failure, retention and correction for supported document types |
| 5 Analytics | 3, 4 | Fixture totals reconcile to rows for both boundaries of at least two date ranges; compare graphs, empty state, multiple currencies, categories, merchants and balance math |
| 6 Plans and recurring payments | 3, 5 | Create budgets/goals and exercise thresholds; edits/deletes recalculate progress; confirmed subscriptions and estimates tested against dated recurrence fixtures |
| 7 Simulator | 2, 3 | Post synthetic card, UPI, transfer, debit and credit; race attempts against finite balance and assert conservation; repeated idempotency key yields one outcome; imported activity unaffected |
| 8 Training | 3, 7 | Reproduce versioned artifacts with seeded data; leakage checks and frozen test split; publish required metrics, confusion matrix and license/provenance evidence |
| 9 Risk integration | 3, 7, 8 | Score regular and suspicious records; assert persisted risk and effective UI; simulate malformed, slow and offline ML responses; verify labelled fallback |
| 10 Explainability | 9 | Compare feature contributions to reference model output; explain alert and record confirmed/false-positive/missed reports with cross-user denial |
| 11 Forecasting | 3, 5 | Temporal backtests against two baselines, interval coverage and error results; assert insufficient history and chart display |
| 12 Assistant | 5, 6, 9, 11 | Supported intents match authorized backend calculations; test document injection isolation, cross-user denial and same facts without Ollama |
| 13 Notifications/admin | 2, 4, 6, 9 | Persist and display fraud, budget, import and reminder events; verify replay, dedup, reads and preferences; ADMIN views audited aggregates with USER denial |
| 14 Hardening | 2–13 | Run threat model checks, code/dependency/configuration scans, cross-user testing and restore drill; fix findings and record residual risk |
| 15 Integration and performance | 1–14 | Execute all 19 E2E workflows and 14 integration chains on clean services; report threshold and performance results under documented workload; verify restarts and outages |
| 16 UI redesign and handoff | 15 | Dedicated Git branch, documented UI boundaries, route/a11y/mobile checks and full regression, with no API contract diffs |
| 17 Deployment and report | 14–16 | Production-oriented config, TLS, health, backup/restore and rollout documentation; run deployment smoke and final security/integration checks; optional AWS instructions and final report |

Metrics are reported even when targets are missed. Mandatory workflow failures block progression. Phases 0 through 17 were approved. Public deployment and paid infrastructure require separate approval.
