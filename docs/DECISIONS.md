# Architecture decisions and open questions

| ID | Decision and rationale |
|---|---|
| 001 | Modular Java API plus one Python service keeps finance rules and authorization in one deployable backend while supporting the Python modeling ecosystem. Avoid an independent event broker until the outbox workload warrants it. |
| 002 | PostgreSQL stores authoritative data and Outbox events. Transactional storage makes job scheduling and business changes atomic. Redis can support shared rate limits after multi-instance deployment. |
| 003 | Provision a separate virtual ledger. Stable account locking and idempotent operations preserve synthetic balances under concurrent retries. |
| 004 | Use decimal strings, fixed currency per account and grouped reporting by currency. Local demonstration defaults to INR and Asia/Kolkata, with configurable preferences and no conversion. Budget scope applies within each currency. |
| 005 | Serve the UI and public API same-origin. Keep the Python service private with bounded, authenticated calls. |
| 006 | Return synchronous confirmation of financial writes and process derived risk asynchronously. Causal outbox IDs and dedup prevent duplicate derived records. |
| 007 | Review candidates before confirming subscriptions, suspicious activity or ambiguous duplicates. Use explicit machine states for missing history and optional-service outages. |
| 008 | Use a local or containerized Java 21 JDK and Maven Wrapper. Keep Phase 0 docs and configuration inventory in the root, add service directories with approved functionality, and keep Git main as the local baseline. |
| 009 | Prefer short-lived originals and provenance-based extracted fields. Keep document summaries extractive and omit unverifiable values. |
| 010 | Use field-level extraction confidence only when supportable. Preserve PDF/CSV source references for review and store corrected values as revisions. |

| 011 | Treat PostgreSQL and the Flyway readiness marker as mandatory while treating ML availability as advisory. Keep liveness independent so the application can recover from a dependency restart. |
| 012 | Expose only nginx ingress in development. Java, PostgreSQL and ML communicate over separate Compose networks, and FastAPI requires an internal bearer credential even on its private network. |

Open for later phases: settle deployment authority, data jurisdiction, key rotation ownership and measured retention objectives before any real data. Confirm representative statement formats before adapter work, and supported currencies and locale presentation before broad rollout. Benchmark against a licensed real dataset only after provenance and usage terms are established. Decide whether optional model and email infrastructure are enabled for deployment after testing the local defaults.

| Phase 2 decision | Rationale |
|---|---|
| Durable auth rate buckets in PostgreSQL | Atomic limits work across backend replicas and reuse mandatory storage. Counters store hashed keys and expire through scheduled cleanup. |
| Opaque refresh digests grouped by session and an owner row lock | Rotation, replay revocation, reset and deletion serialize on a stable owner. The consumed digest remains in the family until expiry. |
| Private Mailpit development catcher and SMTP configuration | Verify actual reset email delivery without external accounts or paid services. |
| Synchronous identity deletion | At this phase all user-owned records are relational and can be removed together through foreign keys. Introduce a coordinated cleanup job when external document storage arrives. |

| Phase 3 decision | Rationale |
|---|---|
| Currency-specific decimal strings and derived account balances | Exact values round-trip through Java, JSON and PostgreSQL. Calculating balances from ledger rows keeps edits and deletions synchronized. |
| Archive linked accounts and categories, keep transaction revision snapshots | Associations and historical financial context remain available after users hide or delete active records. Account deletion still removes its entire owned ledger. |
| Serialize ledger writes per owner and persist the creation receipt | Duplicate checks, replay and optimistic revisions stay consistent under concurrent requests without locks shared by unrelated users. |

| Phase 4 decision | Rationale |
|---|---|
| Bounded synchronous parsing behind explicit preview | Fits the fixed file and parser deadlines while keeping all writes out of the parser and preserving confirmation as a separate transaction. |
| Static text PDF with explicit table adapters and evidence labels | Keeps ingestion deterministic and surfaces unsupported layouts or missing text. |
| Raw input kept in memory | Original files are unnecessary for confirmation. Store normalized rows or the extracted text, with expiry tailored to each review workflow. |
| Scoped job receipt and ledger duplicate recheck | Deals with retries and transactions recorded after preview while preserving atomic history and balances. |

| Phase 5 decision | Rationale |
|---|---|
| One repeatable-read dashboard snapshot | Keeps charts, balances, summaries and latest activity consistent when transactions change during the request. |
| One currency per analysis | Keeps comparison and grouping meaningful without exchange-rate data. Amounts remain exact through the API. |
| Equal-day prior window and as-of account balances | Makes comparisons reproducible and allows users to reconcile opening amounts and ledger changes at the selected cutoff. |

| Phase 6 decision | Rationale |
|---|---|
| Budget states and income allocations derive from the ledger | Editing or deleting a transaction updates spending and goal progress without copying balances or treating allocations as transfers. |
| Recurring candidates use three equal charges and two cadence-compatible intervals | Highlights repeated patterns conservatively and reserves confirmation for the user. |
| In-app reminder states | Keeps alerts useful now. Scheduled notification delivery can reuse confirmed payment estimates in Phase 13. |
