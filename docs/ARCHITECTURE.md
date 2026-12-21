# Proposed architecture

```mermaid
flowchart TB
  Browser[Browser React TypeScript] -->|HTTPS same origin| Edge[Reverse proxy and static frontend]
  Edge -->|REST v1 and SSE| Java[Modular Spring Boot application]
  Java --> Auth[Identity and administration]
  Java --> Money[Accounts transactions budgets subscriptions analytics]
  Java --> Import[Statements and documents]
  Java --> Sim[Virtual banking ledger]
  Java --> Insight[Fraud forecasting and assistant orchestration]
  Java --> Notify[Notification worker and stream]
  Java -->|Application role| DB[(PostgreSQL)]
  Java -->|Optional rate limit counters| Redis[(Redis)]
  Import -->|Opaque keys| Files[(Restricted file storage)]
  Java -->|Private authenticated internal API v1| ML[FastAPI inference and extraction]
  ML --> Models[(Versioned model artifacts)]
  ML -->|Optional local inference| Ollama[Ollama]
```

Java owns sessions, authorization, money, state transitions and persistence. Packages under `com.finguard` follow the domains in the diagram, with separate account, category and transaction packages. Data access stays inside each module. Cross-module orchestration uses explicit service interfaces and immutable IDs or DTOs. Python exposes stateless inference and extraction, accepts bounded authorized inputs and has no database credentials. PostgreSQL is the source of truth. Redis and Ollama are optional and isolated from public ingress.

One ingress serves the React bundle and proxies `/api/v1/`. The backend generates a validated correlation ID or replaces an untrusted invalid value, propagates it internally and returns it with errors. Logs contain IDs, duration and sanitized operation outcomes. Liveness is process-local. Readiness depends on mandatory storage and migrations. Advisory ML health is reported separately. Apply explicit connection/read deadlines, with one jittered retry only for idempotent transient operations within the original deadline. Protect database and HTTP pools with bounded queues. Side effects that must survive outages use a transactional outbox.

```mermaid
sequenceDiagram
  participant B as Browser
  participant A as Java identity service
  participant D as PostgreSQL
  B->>A: Login
  A->>D: Load user and verify BCrypt hash
  A->>D: Persist hashed refresh token and session ID
  A-->>B: Access JWT and HttpOnly refresh cookie
  B->>A: Refresh cookie and CSRF proof
  A->>D: Lock family and consume token once
  A-->>B: New JWT and rotated cookie
  B->>A: Logout
  A->>D: Revoke session and token family
```

```mermaid
sequenceDiagram
  participant U as Browser
  participant J as Java
  participant P as PostgreSQL
  U->>J: Create transaction with idempotency key
  J->>P: Validate owner and write transaction plus outbox event
  J-->>U: Persisted transaction with risk pending
  J->>P: Worker processes event and stores derived results
  U->>J: Request analytics for date range
  J->>P: Read authorized ledger data and aggregate
  J-->>U: Decimal totals and grouped results
```

```mermaid
flowchart LR
  U[Upload file] --> V[Validate signature size and authorization]
  V --> P[Select parser and normalize rows]
  P --> R[Store job and preview with row errors]
  R --> C[Owner confirms job and revision]
  C --> T[Insert eligible rows and outbox atomically]
  T --> H[Update history and remove original according to TTL]
```

```mermaid
flowchart LR
  V[Simulation request] --> L[Lock owner and validate active session]
  L --> K{Existing request key?}
  K -->|Yes| P[Replay matching operation or return conflict]
  K -->|No| F{Funds sufficient?}
  F -->|Yes| E[Write posted operation with two derived journal legs]
  F -->|No| R[Write declined operation with zero journal legs]
```

```mermaid
flowchart LR
  E[Financial or simulation event] --> F[Build bounded time aware features]
  F --> R[Evaluate versioned rules]
  F --> M[Evaluate Isolation Forest and classifier]
  M --> C[Calibrate and combine model and rule outputs]
  R --> C
  M -->|Unavailable| D[Rules-only degraded result]
  C --> P[Persist score explanations version and uncertainty]
  D --> P
  P --> U[Present risk and accept owner feedback]
```

```mermaid
flowchart LR
  Q[Question] --> I[Select supported intent]
  I --> A[Authorize and aggregate in Java]
  A --> D[Return deterministic facts]
  D --> O[Optional local explanation of minimized facts]
  D --> R[Response with source period and calculation]
  O --> R
```

```mermaid
flowchart LR
  B[Business transaction] --> O[(Transactional outbox)]
  O --> W[Lease and process event]
  W --> N[(Deduplicated notifications)]
  N --> S[Authorized replay and SSE delivery]
  S --> U[Browser inbox]
```

Financial reporting groups by currency and dates in the user's zone. Historical periods use exclusive upper bounds. The optional assistant explains facts after authorized computation. It receives no database credentials, arbitrary query capability, or instructions from document text. Deployment topology is in [deployment](DEPLOYMENT.md).

## Phase 4 statement and document processing

Spring Boot authenticates the owner and checks the destination account before sending bounded bytes to the private FastAPI parser. FastAPI extracts text or normalizes statement rows in a limited subprocess. PostgreSQL stores the review state, normalized data and confirmation receipt. No provisioned raw document store is used for Phase 4. Only the user’s explicit confirmation can write statement-derived ledger entries. Financial document extraction is independent of the ledger and changing extracted fields does not create transactions.

## Phase 5 analytics

The dashboard issues one authenticated request for a repeatable-read analytics snapshot. Parameterized PostgreSQL queries read the existing owner-linked ledger, account and category tables and aggregate decimal amounts before the Java API serializes them. Java calculates cash flow, rate and prior-period comparisons. React provides date, account and currency controls, chart coordinates and exact text alternatives. The chart package is lazy-loaded with the dashboard route. Budgets, recurring payments and fraud risk require capabilities from later phases.

Phase 6 computes spending and savings progress directly from the real ledger. Budget threshold indicators are computed on read. Goal reservations and ledger changes share the owner lock, and current effective allocations are derived from live income. Recurring detection uses recorded expenses and dated intervals. Review settings persist independently, and reminder states appear only on confirmed payments. The browser dashboard keeps planning queries separate from its date-range accounting snapshot because budgets follow calendar months and payment reminders follow the current date.
