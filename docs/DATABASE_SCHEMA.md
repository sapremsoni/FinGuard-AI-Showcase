# Preliminary PostgreSQL schema

```mermaid
erDiagram
  users ||--o{ user_roles : assigned
  roles ||--o{ user_roles : grants
  users ||--o{ sessions : opens
  sessions ||--o{ refresh_tokens : rotates
  users ||--o{ password_reset_tokens : requests
  users ||--o{ financial_accounts : owns
  users ||--o{ transaction_categories : owns
  financial_accounts ||--o{ transactions : records
  transaction_categories o|--o{ transactions : classifies
  financial_accounts ||--o{ import_jobs : receives
  import_jobs ||--o{ import_rows : stages
  import_jobs o|--o{ transactions : imports
  transaction_categories o|--o{ budgets : limits
  users ||--o{ budgets : owns
  users ||--o{ savings_goals : sets
  savings_goals ||--o{ savings_contributions : tracks
  transactions ||--o{ savings_contributions : funds
  users ||--o{ subscriptions : reviews
  subscriptions ||--o{ subscription_transactions : matches
  transactions ||--o{ subscription_transactions : evidences
  users ||--o{ virtual_accounts : owns
  users ||--o{ virtual_operations : initiates
  virtual_operations ||--o{ virtual_entries : posts
  virtual_accounts ||--o{ virtual_entries : receives
  transactions o|--o{ fraud_alerts : scores
  virtual_operations o|--o{ fraud_alerts : scores
  model_versions o|--o{ fraud_alerts : evaluates
  fraud_alerts ||--o{ fraud_explanations : explains
  fraud_alerts ||--o{ fraud_feedback : reviews
  users ||--o{ forecasts : requests
  model_versions o|--o{ forecasts : predicts
  users ||--o{ documents : owns
  documents ||--o{ document_extractions : versions
  users ||--o{ notifications : receives
  users ||--o{ notification_preferences : controls
  users ||--o{ assistant_conversations : starts
  assistant_conversations ||--o{ assistant_messages : contains
  users o|--o{ audit_logs : acts
  users o|--o{ outbox_events : scopes
```

UUID primary keys by default, including server-created entity IDs. Join tables use the composites below. Use UTC `timestamptz` for instants and `date` for statement posting day and budget period. User-scoped parent tables expose `UNIQUE(owner_id,id)`; user-scoped children reference `(owner_id,parent_id)` for cross-owner integrity alongside service-layer ownership checks. Per-user category seeds are copied from templates. Row deletions default to RESTRICT unless a dependent row has no standalone lifecycle.

| Tables | Keys, invariants and indexes |
|---|---|
| users, roles, user_roles | Case-normalized email unique. Role name unique. Join PK (user_id, role_id); indexed role_id for aggregate admin queries. |
| sessions, refresh_tokens, password_reset_tokens | Sessions indexed by user and last use. Unique hashes of cryptographically random tokens; timestamps for expiration, consumption and revocation. Refresh token references session and optional predecessor; unique predecessor prevents branching. Reset requests consume under lock. |
| financial_accounts, transaction_categories | Owner FK. Fixed account currency. Owner/name uniqueness for categories. Store opening balance and valuation date. Archive referenced accounts/categories or require explicit cascading user deletion. |
| transactions | Account/category/import owner FKs. Positive amount with explicit direction. Unique (owner_id, account_id, source, external_id) when stable external ID exists. Candidate fingerprint indexed for ambiguity review. Index (owner_id, posted_on DESC, id DESC), (owner_id, account_id, posted_on), (owner_id, category_id, posted_on). Optimistic revision for edits. |
| import_jobs, import_rows | Job scoped to account and owner with state/revision. Rows unique (job_id, row_number). Statement digest scoped to owner/account/parser for exact replay. Confirm locks job, transaction inserts and completion commit together. |
| budgets, savings_goals, savings_contributions | Budget unique by owner/month/currency/category, treating null category as one total budget via NULLS NOT DISTINCT. Goals scoped to owner/currency. Contributions link eligible source transactions with allocated decimal amount, locking source during allocations and validating aggregate cap. |
| subscriptions, subscription_transactions | Owner/normalized merchant/currency unique initially. Persist cadence, confidence, confirmation state and next date. Join PK (subscription_id, transaction_id); owner integrity on both links. |
| virtual_accounts, virtual_operations, virtual_entries | V7 creates owned virtual accounts and an immutable operation journal. Composite foreign keys enforce owner and currency. A unique owner/request UUID prevents duplicate operations. A view emits two opposite signed legs for each posted operation and zero legs for a decline. A null account ID represents synthetic clearing in the operation currency. |
| fraud_alerts, fraud_explanations, fraud_feedback, model_versions | Alert has exactly one source via two typed FKs and XOR check. Version registry unique by model task and version, records immutable artifact digest. Explanation unique by alert/revision. Feedback records author, label and time, plus source transaction link for missed alerts when needed. Index alerts by owner and evaluation time. |
| forecasts | Owner plus target, model version, training cutoff, evaluation window, point estimates and bounds. One row per horizon with unique run/horizon. Index owner/cutoff. |
| documents, document_extractions | Owner, storage key unique, digest, MIME, size, expiry and processing status. Extractions unique by (document_id, revision); provenance and field confidence. Corrections create new revisions. |
| notifications, notification_preferences | Unique (owner_id, event_id, kind). Monotonic delivery sequence with owner index for replay. Preferences PK (owner_id, kind). Index unread by owner and sequence. |
| assistant_conversations, assistant_messages | Owner-scoped FK and index (conversation_id, created_at, id). Persist requested retention and minimal result provenance. |
| audit_logs, outbox_events | Audit records redacted operation metadata, actor pseudonym, timestamp, trace ID. Outbox rows indexed on next-attempt time for pending events; dedup keys and lease expiry; owner nullable for system events. |
| idempotency_requests | Unique (owner_id, operation, key). Store request digest, result reference and expiry. Commit together with mutation. Reuse with changed body returns conflict. |

Money uses `NUMERIC(19,4)` and Java BigDecimal. Reject amounts above currency scale or column range. Cross-currency aggregation reports one result per currency. Exchange rates require a future versioned contract. Posted dates are distinct from created timestamps. Simulation postings, account balances and idempotency outcomes commit together. PostgreSQL READ COMMITTED with row locks protects ledger writes, refresh rotation, import confirms and contribution caps. Multi-query analytics requiring a single snapshot uses read-only REPEATABLE READ. Outbox workers claim rows with `SKIP LOCKED`, retry with bounded backoff and deduplicate consumers.

Retention defaults proposed for local use are staged imports 24 hours, raw statement uploads deleted after extraction or within 24 hours, disabled-by-default long-term original documents, refresh sessions 30 days, reset tokens 20 minutes, delivery/retry metadata 30 days and redacted security audit 90 days. Introduce deletion tombstones for restore reconciliation without retaining user financial content. Account deletion revokes sessions immediately, removes user-scoped records and files through a retriable job, and anonymizes retained security audit events. Document backup expiry and rehearse reapplying deletions after restore.

Flyway applies ordered immutable forward migrations from an empty database. Use a restricted migration role, Hibernate validate mode and an expand/migrate/contract sequence for incompatible changes. Test both a clean schema and upgrades with representative old data before release.

## Phase 2 identity migration

`V2__identity.sql` adds users, seeded roles, user_roles, sessions, refresh_tokens, password_reset_tokens and bounded-lifetime auth_rate_limits. User rows and sessions use UUID primary keys. The owner FK cascades account deletion to roles, sessions and reset tokens. Session deletion cascades to refresh digests. Email is normalized and unique. A reset token is unique per owner and replaced by a later request. Database transactions lock the owner row before changing session or reset state. A consumed refresh digest stays associated with its session to detect replay. Scheduled cleanup deletes expired rate buckets, reset tokens and sessions. Rate buckets contain hashed identifiers and expire independently of account deletion. Identity export contains a repeatable-read snapshot of profile and active session metadata.

## Phase 3 ledger migration

`V3__financial_ledger.sql` creates financial_accounts, transaction_categories, finance_category_templates, transactions, transaction_revisions and transaction_create_requests. Existing users receive template categories during migration. Registration copies the same templates in its transaction. Composite foreign keys include owner ID at the transaction-to-account and transaction-to-category boundaries. Owner deletion cascades through ledger records, their revision snapshots and request receipts.

Active account and category names are case-insensitively unique per user. Active transactions have scoped date, amount, account/date and category/date indexes. A partial source-reference uniqueness index and a matching-entry lookup index support duplicate control. Ledger writes take the user's PostgreSQL row lock and recheck session state before mutating. Create, edit and deletion events append a JSONB snapshot in the same transaction. An archived account or category keeps its foreign keys and summaries. Deletion records are omitted from balances. The create-replay receipt stores the request hash and original response for the life of the account owner. Operational expiry and larger exports can be revisited when required by measured workloads and retention decisions.

## Phase 4 import and document migration

`V4__statements_and_documents.sql` adds `statement_imports`, `statement_import_rows` and `financial_documents`. Import jobs store owner, account, file label, content hash, parser layout, status, timestamps, revision and a confirmation receipt. The partial owner/account/hash uniqueness index deduplicates ready and confirmed previews. The row table stores normalized amounts and status or a safe error code. It never stores the original CSV or PDF payload. Imported transactions link to an owner-scoped source row through a composite foreign key, and a unique index prevents posting the same staged row twice. Loan, receipt, invoice, salary slip, credit-card and bank statement classifications are stored with evidence metadata. Document rows store current structured values and bounded text, with revision checks, 30-day expiry and owner deletion. Upload expiry removes unconfirmed row data while retaining job metadata. Account deletion cascades through the owner’s ledger, import and document records. V5 defers three owner-scoped import links until commit so the account, category, import and transaction deletions can finish together.

Phase 5 is read-only and adds no migration. Analytics uses the active date and account indexes, scoped joins, and PostgreSQL numeric aggregates. The combined dashboard reads its scope, balances, trends, summary, groups and recent records under one repeatable-read transaction.

Phase 6 adds V6 budgets, savings goals and their contributions, and subscription reviews. Budget scope is unique by owner, month, currency and optional expense category. Contributions reference owned goals and transactions and are serialized with ledger mutations on the user's row lock. Calculated progress caps reservations against the active income amount in allocation order. Budget utilization and recurring payment evidence are queried from the live ledger. Explicit confirmed and dismissed subscription review settings persist separately from inferred candidates.

### Virtual balance calculation

V7 stores each operation once. Current balances sum the signed legs for each virtual account, so a transfer updates both balances through the same atomic insert. The transaction holds the owner's existing session-checked database lock from idempotency lookup through balance validation and posting. The owner overview uses repeatable read and checks journal leg counts, zero net per operation and nonnegative account totals. Owner deletion cascades through virtual accounts and operations. Imported and manual financial activity continues to use the financial ledger.

### Phase 11 forecast storage

Flyway V10 creates `forecasts` and `forecast_points`. The run owns the
currency, target, exclusive cutoff, immutable actuals and recurring snapshots,
status, model version, and per-horizon evaluation window and metrics. The
category foreign key includes the owner. Owner deletion cascades through saved
runs and points. A partial queue index supports worker ordering, and a partial
unique index allows one queued run per owner. Each estimate has one row per
run and horizon, with numeric point and range constraints. A row lock claims a
queued job and the transaction saves its horizons and final status atomically.
A worker interruption before commit leaves the queued job eligible for retry.

## Phase 12 assistant history

Flyway V11 adds `assistant_conversations` and `assistant_messages`. The
conversation primary key includes `owner_id`. The message foreign key
includes both `owner_id` and `conversation_id`, so a conversation can
contain only its owner's messages. Owner deletion cascades to conversations
and messages. Deleting a conversation removes the complete stored history
for that conversation. Each message stores one bounded question and a JSONB
snapshot of the response and provenance. Owner-scoped timestamp and UUID
indexes support stable descending pagination. Existing tables and records
remain compatible with the migration.

## Phase 13 notification and administration storage

Flyway V12 adds `users.suspended` with a false default for existing users.
`audit_logs` records effective status changes, their reasons and trace IDs.
Actor and subject foreign keys become null when an account is deleted.

`notification_outbox` has one durable row per owner, kind and source event
key. Fraud, statement import and budget changes enqueue in the same
transaction as the source record. The recurring scan deduplicates by
subscription and due date. Budget monitoring initializes existing severity
levels without replaying historical crossings. The delivery worker claims
eligible events with row locks and saves the inbox row, owner sequence and
processed marker in one transaction. A failed delivery leaves no sequence
gap and is rescheduled with backoff. Disabled preferences mark events
processed without creating inbox rows. Owner deletion cascades to the
inbox, preferences, sequences and outbox rows. Processed rows remain as
deduplication receipts while the account exists.
