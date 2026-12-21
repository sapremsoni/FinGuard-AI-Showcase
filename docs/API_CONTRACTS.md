# Draft API contract v1

Public base `/api/v1`. Requests are JSON unless multipart is indicated. Access JWT is sent as Bearer; public identity endpoints are rate-limited and use managed cookies where specified. Scope by principal throughout. IDs are UUIDs, dates are ISO 8601, instants use UTC with explicit offset and money fields are decimal strings with ISO 4217 currency. Mutations reject unknown input fields and validate bounds. Collections return `{items, nextCursor}` with an opaque cursor bound to normalized filters and the authenticated owner; limit defaults to 25 and maxes at 100. Use stable ID tie-breakers and cursor-aware indexed sorts. Editable resources support `If-Match` revisions. Payment, transaction creation and import confirmation require `Idempotency-Key`; repeat of the same operation and digest replays its outcome, changed input returns 409.

| Operation relative to /api/v1 | Inputs and successful outputs |
|---|---|
| POST /auth/register, /auth/login | Email/password, optional displayName at registration → registration 201 or login 200 with accessToken/expiresIn and refresh cookie |
| POST /auth/refresh, /auth/logout | Refresh cookie plus CSRF proof → rotated session response 200 or revoked session 204 |
| POST /auth/password-reset/request, /auth/password-reset/confirm | Email → uniform 202; token/newPassword → 204 |
| GET/PATCH/DELETE /users/me; GET /users/me/export | Profile fields/revision → profile; password confirmation → deletion 204; export streams owner JSON with documented schema |
| GET /users/me/sessions; DELETE /users/me/sessions/{id} | Session summaries or owner revocation 204 |
| GET/POST /accounts; GET/PATCH/DELETE /accounts/{id} | Name, currency, openingAmount, openingDate, type → account, archive 204; list includes calculated balance |
| GET/POST /categories; PATCH/DELETE /categories/{id} | Name and scope → category; referenced category archives |
| GET/POST /transactions; GET/PATCH/DELETE /transactions/{id} | Query accountId, categoryId, direction, date bounds, search, sort and cursor; write accountId, postedOn, direction, amount, categoryId, merchant and optional sourceRef → stored transaction and revision |
| GET/POST /imports; GET /imports/{id}; GET /imports/{id}/rows; POST /imports/{id}/confirm | Multipart file and account ID → 201 preview or failure job; read status and paged normalized rows/errors; confirm revision and accepted row selection → counts and final status |
| GET /analytics, /analytics/summary, /analytics/trends, /analytics/breakdown | Date bounds, optional account and currency → dashboard, totals, monthly trends or grouped expense breakdown |
| GET/POST /budgets; PATCH/DELETE /budgets/{id} | Month/category/currency/limit/threshold → budget and utilization |
| GET/POST /savings-goals; PATCH/DELETE /savings-goals/{id}; POST /savings-goals/{id}/contributions | Name, currency, target amount, target date; transaction ID and allocation → goal, contribution and progress |
| GET /subscriptions; GET/PATCH /subscriptions/{id} | Candidate or confirmed filter; correction/confirmation → cadence, next date, estimated cost and source transaction IDs |
| GET /virtual; POST /virtual/accounts; POST /virtual/transactions | Owner virtual balances, paged history and consistency; name and currency → account; manual payment or generated scenario → posted or declined operation |
| GET /fraud/alerts; GET /fraud/alerts/{id}; GET /fraud/alerts/{id}/explanations; POST /fraud/feedback | Source and risk filters; source ID, optional alert ID, label and note → risk result, contributions or feedback 201 |
| GET/POST /forecasts; GET /forecasts/{id} | Target, cutoff, currency, horizon → queued job, estimate and interval history or insufficient_data |
| GET/POST /documents; GET/DELETE /documents/{id}; PATCH /documents/{id}/extraction | Multipart file → 201 extraction; correction → new revision; deletion → 204 |
| GET/POST /assistant/conversations; GET/POST /assistant/conversations/{id}/messages; DELETE /assistant/conversations/{id} | Bounded question and optional supported date parameters → scoped facts, provenance and optional explanation |
| GET /notifications; PATCH /notifications/{id}; GET/PATCH /notification-preferences | Unread/cursor filter; read boolean; kind and enabled → stored notification or preferences |
| GET /notifications/stream | Authenticated fetch stream with Last-Event-ID → monotonic SSE IDs, heartbeats and replay; stale cursor requests resync |
| GET /admin/users, /admin/health, /admin/statistics, /admin/audit; PATCH /admin/users/{id}/status | ADMIN only. Redacted user summary or aggregate metrics; explicit reason for suspension or reactivation → audited status |
| GET /health/live, /health/ready | Minimal health; 200 healthy, 503 unavailable; detailed metrics on private management network |

Default create status 201, read/update 200, delete 204 and durable async acceptance 202. Return RFC 9457 JSON with `type`, `title`, `status`, stable `code`, `traceId`, and optional field errors. Common codes: 400 INVALID_REQUEST, 401 AUTH_REQUIRED, 403 FORBIDDEN, 404 RESOURCE_NOT_FOUND including foreign-owned IDs, 409 CONFLICT, 412 REVISION_MISMATCH, 413 FILE_TOO_LARGE, 415 UNSUPPORTED_MEDIA, 422 VALIDATION_FAILED, 429 RATE_LIMITED and 503 DEPENDENCY_UNAVAILABLE. 429 includes Retry-After. Draft thresholds: login 5 attempts/min per account plus IP caps, reset 3/hour per normalized email and IP, uploads 10/min per user, general API 120/min per user. Tune under load, bound authenticated streams and avoid account enumeration.

Private base `/internal/v1` requires a scoped, rotated service credential over TLS outside isolated local Compose. POST /risk/score accepts pseudonymous bounded numeric features and missingness indicators and returns risk score, classification, reasons, contribution values, model version, evaluation time and uncertainty. POST /forecasts accepts dated decimal aggregates and returns horizons, baseline comparison, bounds or insufficient_data. POST /documents/extract accepts only validated bounded bytes and explicit type and returns structured fields with provenance/confidence. POST /assistant/explain accepts verified aggregates and returns optional interpretation. Java validates all internal outputs. Initial budgets are 1.5 seconds for scoring, 10 seconds for async forecast and 20 seconds for extraction. Missing ML yields explicit degraded rules or unable-to-evaluate status; documents retain retryable job state. Ollama failure returns deterministic facts.

Create public OpenAPI from Spring DTOs and private OpenAPI from FastAPI during implementation, commit reviewed versioned snapshots and generate TypeScript types from the public snapshot. CI will validate schema and compare implementation contracts, including authentication, decimal and status behavior. This prose draft is the design baseline pending the first executable contracts.

## Phase 1 health implementation

`GET /api/v1/health/live` returns 200 and `{"status":"live"}` for a responding Java process. `GET /api/v1/health/ready` returns `{status,database,ml}`, with each field either `ready` or `unavailable`. Java checks the PostgreSQL row established by Flyway and uses a bounded authenticated request to ML. A database failure returns 503. ML failure is advisory and keeps the API ready when PostgreSQL is available. These probes are intentionally unauthenticated at ingress and include `Cache-Control: no-store` and a validated or server-generated `X-Correlation-ID`. No credentials or stack details are returned.

`GET /internal/v1/health` is private and requires an internal bearer credential. FastAPI returns `{"status":"ready"}` or a generic 401. Compose publishes only the frontend ingress. The integration script tests these contracts against running services. OpenAPI generation for domain APIs begins as their controllers are added.

## Phase 2 identity implementation

The generated contract is available at `GET /api/v1/openapi` (JSON) and `GET /api/v1/openapi.yaml`. Identity endpoints return RFC 9457 problems with a stable code and a correlation ID. Health routes remain public.

| Operation | Success and important behavior |
|---|---|
| POST /auth/register | 201 with profile. Normalize and uniquely constrain email. Registration assigns USER. Invalid fields return 400 and a duplicate email returns 409. |
| POST /auth/login | 200 with `accessToken` and `expiresIn`, plus refresh and CSRF cookies. Invalid credentials return a generic 401. |
| POST /auth/refresh | 200 with a fresh JWT and rotated refresh cookie. Requires the exact origin and CSRF cookie/header match. Replay revokes the session family. |
| POST /auth/logout | 204 with cleared cookies. Requires the exact origin and CSRF proof. Revokes the session and its corresponding access tokens. |
| POST /auth/password-reset/request | 202 for known and unknown valid email addresses. Delivery is asynchronous. |
| POST /auth/password-reset/confirm | 204 after consuming `token` and saving `newPassword`. Expired, replayed and invalid tokens return 400. A successful reset revokes existing sessions. |
| GET/PATCH /users/me | 200 profile with a strong ETag built from the revision. PATCH accepts `displayName`. Omitted ETag returns 428 and stale ETag returns 412. |
| DELETE /users/me | 204 after matching the supplied `password`. Account and identity children are deleted transactionally. Deletion returns 403 on wrong password. |
| GET /users/me/export | 200 JSON attachment containing version 1 profile and active session metadata. Phase 3 adds a financial section while preserving the version 1 identity fields. |
| GET /users/me/sessions | 200 with active, owner-scoped session `items`, each marking the current session. |
| DELETE /users/me/sessions/{id} | 204 for an owned session, 404 for absent or foreign IDs. |
| GET /admin/access | 200 for ADMIN, 403 for USER, and 401 without a valid session. Business administration remains scheduled for Phase 13. |

Access bearer tokens use RS256, five minutes by default, issuer `finguard` and audience `finguard-api`. The server checks current roles and active session state on protected requests. Refresh uses an HttpOnly host-only cookie scoped to `/api/v1/auth` and a separately readable CSRF cookie at `/`. Both are SameSite Strict and use Secure with an HTTPS origin. The browser stores JWTs in memory and coordinates refresh across tabs through Web Locks where available. Refresh sessions expire after 30 days. Reset links use a 20-minute single-use token in a URL fragment.

Phase 2 uses persisted rate limits rather than the preliminary thresholds above. Login allows 8 attempts per normalized email and 80 per ingress client IP per minute. Registration allows 20 per IP per 15 minutes. Reset requests use 20 per IP and 3 per email per hour. The email cooldown keeps the uniform 202 response. Refresh, logout, reset confirmation and deletion have distinct operation limits. Client IP comes from the nginx peer, with a header overwritten by ingress. A hosted upstream proxy can cause clients to share that budget. Tune trusted ingress addresses and thresholds before deployment.

## Phase 3 ledger implementation

All ledger routes require a live access session and resolve ownership from its principal. A resource ID owned by another user returns 404. An unknown JSON field or numeric JSON money value returns 400. Amounts use decimal strings with up to 15 integral digits and the ISO currency scale, up to four fractional digits. Opening amounts may be negative. Transaction amounts must be positive, with an explicit `INCOME` or `EXPENSE` direction. Account responses include total income, expense and active transaction count. Balance equals opening amount plus income minus expense. Each response uses the account currency, with no conversion.

| Operation | Phase 3 contract |
|---|---|
| GET /accounts, /categories | `{items}`. Set `includeArchived=true` to include archived entries. |
| POST /accounts | 201 with Location and ETag. Fields are `name`, `currency`, `type`, `openingAmount`, `openingDate`. |
| GET/PATCH/DELETE /accounts/{id} | Read an account, update name and type, or archive it. Archived accounts retain transactions and cannot receive new entries. |
| POST /categories; GET/PATCH/DELETE /categories/{id} | Name and scope (INCOME, EXPENSE or BOTH). Archive retains historical links. An incompatible scope change returns 409 if active entries use the other direction. |
| GET /transactions | `{items, nextCursor}`. Filters are `accountId`, `categoryId`, `direction`, `from` inclusive, `to` exclusive, literal case-insensitive `search`, `includeDeleted`, and `limit` from 1–100. Sort values are `newest`, `oldest`, `highest`, `lowest`. Amount sorting requires an account filter. Cursors carry a sort anchor and UUID tie-breaker and are bound to the owner and filters. |
| POST /transactions | 201 with Location and ETag. Body carries account, optional category, posting date, direction, amount, merchant and optional source reference. Matching requests with an identical owner-scoped Idempotency-Key replay the original stored response. Reusing a key with a changed normalized payload returns 409. |
| GET/PATCH/DELETE /transactions/{id} | Read, replace editable fields, or mark the transaction deleted. Deleted rows remain queryable by ID and excluded from default lists and balances. |
| GET /transactions/{id}/history | `{items}` with the newest revision first. Set `before` to the last revision's number for older entries, and `limit` from 1–100. |
| GET /users/me/export | JSON attachment includes `financial.accounts`, `financial.categories`, `financial.transactions` and `financial.history` in the same repeatable-read snapshot as identity data. |

PATCH and DELETE use the current strong ETag in `If-Match`. Missing or malformed preconditions return 428 and stale revisions return 412. The app detects matching active entries by account, date, direction, decimal amount and case-insensitive merchant. It returns `POSSIBLE_DUPLICATE` with 409 and supports explicit `allowDuplicate` after review. Active source references are unique within owner, account and source and remain enforced even after confirmation. The posting date cannot precede the selected account's opening date. Phase 4 adds statement import processing and history.

## Phase 4 statement and document processing

| Route | Contract |
|---|---|
| POST /api/v1/imports | Multipart `file`, `accountId` and optional `profile`. Returns 201 with Location and ETag for an owner-scoped preview or a stored parsing failure. Retries of the same bytes for an active or confirmed preview on that account return the existing job. |
| GET /api/v1/imports; GET /api/v1/imports/{id} | Owner history and job counts. Collections accept a prior `before` cursor and `limit` from 1–100. Imported records remain tied to their target account. |
| GET /api/v1/imports/{id}/rows; GET /api/v1/imports/{id}/errors | Review normalized rows and download a JSON error report. Expired previews return 410 for rows; list metadata remains available. |
| POST /api/v1/imports/{id}/confirm | Strong `If-Match`, `Idempotency-Key`, and selected `rowIds` from the ready preview. Records and history commit together. Unselected eligible rows become skipped. Rows that now match the ledger become duplicates. Replay with the same key and unordered selection returns the completed job. |
| POST /api/v1/documents; GET /api/v1/documents; GET /api/v1/documents/{id} | Upload a static text PDF, list metadata and review extracted text. A new or repeated extraction returns 201 and an ETag. Invalid PDF content returns a safe diagnosis. |
| PATCH /api/v1/documents/{id}/extraction; DELETE /api/v1/documents/{id} | Requires latest `If-Match`. Correction supplies `kind` and the full set of structured fields. DELETE removes the document and extracted text with 204. |
| POST /internal/v1/statements/parse; POST /internal/v1/documents/extract | Private, service-bearer-only octet-stream endpoints. Java sends bounded bytes and a statement format/profile where appropriate. File-wide parsing issues return a safe code to Java. |

Files are limited to 2 MiB. CSV statements are UTF-8 with CSV quoting. Supported layouts include `Date,Description,Amount` (negative expense, positive income), `Date,Description,Debit,Credit` (one nonzero side), and HDFC-style Date, Narration, Withdrawal Amt. and Deposit Amt. headings. Generic optional columns are Reference and Currency. The HDFC adapter reads Chq./Ref.No. when present. Dates support ISO and documented day-first slash/hyphen forms; two-digit years use 2000–2099. Shown source references are kept as text. Java converts normalized amounts using account currency scale and gives row-level validation when currency or posting dates conflict with the account. Supported text PDFs expose the same headings and delimited columns, for example pipe or CSV columns. The parser accepts up to 500 statement rows, 30 PDF pages and 100,000 extracted characters. It returns explicit codes for unmatched layouts, unavailable text and unsafe or malformed inputs.

Account duplicates use normalized posting date, direction and amount together with a matching description or a matching reference from a prior statement entry. Duplicate checks happen at preview and again under the account owner's transaction lock. Merchant keyword categories are suggestions based on available active category templates. Unmatched descriptions remain uncategorized. A confirmation commits the selected rows, exact balances, creation history and the receipt together. Temporary previews expire after 24 hours. Document extracted text expires after 30 days. Owner export includes import metadata and document extraction details. Raw file bytes are never returned.

## Phase 5 financial analytics

The protected analytics endpoints share `from` (inclusive) and `to` (exclusive) ISO dates, optional `accountId` and optional `currency`. Select a range from 1 to 366 days. The optional account must belong to the authenticated owner. Currency is chosen from the scoped accounts and defaults to the first available ISO currency code in sort order. A mismatched currency returns 400. Account selection accepts archived accounts with historical activity. All values describe stored manual or confirmed statement entries. Deleted entries and unconfirmed preview rows are excluded.

| Route | Result |
|---|---|
| GET /api/v1/analytics | Scope, summary, monthly trends, category and merchant groups, account balances and eight recent transactions from one repeatable-read snapshot. |
| GET /api/v1/analytics/summary | Scope, exact income, expenses, net savings, transaction count, spend comparison, savings rate, flow state and balances. |
| GET /api/v1/analytics/trends | Scope and one monthly item for each intersecting calendar month, including months with zero activity. |
| GET /api/v1/analytics/breakdown | Scope and expense groups. The optional `group` is `CATEGORY` (default) or `MERCHANT`. |

Amounts are exact decimal strings at the selected currency scale, with no exchange-rate conversion. Income minus expenses gives net savings. The previous spending period ends at the selected start date and has the same number of days. Expense change is current minus previous spending. Percent change divides that difference by previous spending. Savings rate divides net savings by income. Percentages round to one decimal and use null when the denominator is zero. Cash flow state is based on transaction count and the sign of net savings. Each account balance adds opening amount and net active postings before `to`, including postings earlier than `from`. Accounts opening after the balance cutoff are omitted from the balance list. Category and case-insensitive merchant groups show up to eight named groups and an exact remainder. The scope echoes the selected dates and previous start. If an owner has no accounts, currency and summary are null and the arrays are empty. Owners with accounts and an empty period receive zero totals and zero-filled trends.

## Phase 6 planning

- `GET /budgets?month=YYYY-MM` lists monthly or category budgets. Omitting the month includes historical budgets. POST creates a budget. PATCH and DELETE require its current revision in `If-Match`. The API returns exact current spending, remaining amount, utilization, previous calendar month's spending and change. An alert state reaches THRESHOLD at the configured percentage and OVERSPENT after exceeding the limit.
- `GET/POST /savings-goals` and `PATCH/DELETE /savings-goals/{id}` manage named, single-currency goals. `GET/POST /savings-goals/{id}/contributions` lists or allocates recorded income. `DELETE /savings-goals/{id}/contributions/{entry}` removes an allocation. Mutations on existing goals require the latest revision. Allocations across goals may use only the available amount of an active same-currency income record. If income shrinks, earliest allocations count first. Deleted, changed-direction or mismatched-currency income contributes zero.
- `GET /subscriptions?state=CANDIDATE|CONFIRMED|DISMISSED` lists repeating expense patterns and explicit reviews. Candidates require three equal charges and two successive gaps fitting the same cadence. PATCH with the current revision confirms, corrects or dismisses a pattern. Estimated monthly and annual cost use the selected cadence and amount. Confirmed reminders are in-app states based on the estimated or overridden date and the user's lead time. Upcoming confirmed payments also appear in the dashboard. Payment history comes from active ledger entries for the same normalized merchant and currency.
- Existing owner export includes `planning` with budgets, goals, allocations and recurring reviews. All monetary amounts are decimal strings.

## Implemented virtual banking endpoints

All three endpoints require an active user session. The simulator uses synthetic funds and a separate journal.

- `GET /virtual?page=0` returns `{accounts, transactions, hasMore, consistent}`. Accounts include ID, name, currency and decimal-string balance. History returns up to 50 operations ordered newest first with a stable ID tie-breaker. `page` is zero-based. Each operation includes its kind, endpoints, currency, amount, optional scenario, status, reason and server timestamp. A null endpoint represents synthetic clearing.
- `POST /virtual/accounts` takes `{name, currency}` and returns 201 with a zero-balance virtual account.
- `POST /virtual/transactions` requires an `Idempotency-Key` UUID. Manual input is `{accountId, kind, amount, destinationId?}`. Supported kinds are `CREDIT`, `DEBIT`, `UPI`, `CARD` and `TRANSFER`. Transfers require a distinct same-currency destination. Generated input uses `{accountId, scenario, destinationId?}` with one of `NORMAL_DEPOSIT`, `NORMAL_PURCHASE`, `SUSPICIOUS_SPIKE` and `SUSPICIOUS_TRANSFER`. The last scenario requires a destination.
- The transaction response is 200 for both `POSTED` and `DECLINED`. Declines carry `INSUFFICIENT_FUNDS` and produce zero journal legs. The same key and normalized request replay the original result, including its generated amount or decline. A changed request under the key returns 409. A missing key or invalid value returns 400. Foreign or unknown virtual accounts return 404.
- The owner export includes a `simulation` object with the virtual accounts and complete transaction history.

## Fraud monitoring v1

`GET /api/v1/fraud/assessments?ledger=LEDGER&page=0` requires a user access token.
Use `LEDGER` for manual and imported transactions or `SIMULATION` for synthetic
attempts. Each page returns up to 25 `items` and `hasMore`. Results are newest
queued first, with stable ID and revision tie-breakers. The endpoint derives
the owner from the token and does not accept an owner identifier.

Each item contains `id`, `source` (`MANUAL`, `STATEMENT`, or `SIMULATION`),
`description`, decimal string `amount`, `currency`, `activityDate`,
`method`, `classification`, `score`, `modelVersion`, `evaluatedAt`, and
`reasons`. Pending rows have null evaluation fields. Completed rows have
`MODEL_AND_RULES`, `RULES_ONLY`, or `UNABLE` as the method and
`REVIEW`, `REGULAR`, or `UNABLE` as the classification. Only model results
have a score and model version. The score is the supervised ranking signal
in [0, 1]. A rule or the Isolation Forest can suggest review independently.
The endpoint returns the current active ledger revision and omits deleted records.

`POST /internal/v1/fraud/score` is private and requires the internal ML bearer
token. It accepts the three numeric fields `amount_inr`,
`amount_vs_prior_mean`, and integer `history_count`. Amount and ratio must be
positive and at most 10¹², and history must be between 3 and 10¹². The response
contains `contractVersion` (`"1"`), `modelVersion`, `score`,
`supervisedFlag`, and `isolationFlag`. Invalid input returns 422 and a missing
model returns 503. Java uses rules on an unavailable, timed out, or invalid
response when history supports them. The public endpoint never exposes raw
internal errors or inference payloads.

### Fraud explanations and feedback

The Phase 9 assessment list and private scoring response keep their existing
fields. The following endpoints also require an active user session. Use
`ledger=LEDGER` for financial records or `ledger=SIMULATION` for simulator
attempts. Cross-owner IDs, deleted transactions, and IDs in the other ledger
return 404.

- `GET /api/v1/fraud/assessments/{id}/history?ledger=LEDGER&page=0` returns
  `{items,hasMore}` with up to 25 revisions, newest first. Each item supplies
  the revision, current flag, evaluation method, classification, score,
  model version, evaluation timestamp, reasons, fired rules, and any feedback.
  `explanationStatus` is `PENDING`, `ATTRIBUTED`, `RULES_ONLY`, or
  `UNAVAILABLE`. Only `ATTRIBUTED` includes `attribution`. It contains the
  model and explanation versions and two components, `SUPERVISED` and
  `ISOLATION`, each with `baseValue`, `output`, and three signed
  `{feature,value}` contributions on that component's output scale.
- `PUT /api/v1/fraud/assessments/{id}/feedback?ledger=LEDGER` accepts the exact
  body `{revision,verdict}` and returns `{verdict,reportedAt}`. Supported
  verdicts are `GENUINE` for any current record, `CONFIRMED_FRAUD` and
  `FALSE_POSITIVE` for a review alert, and `MISSED_FRAUD` for a record with
  no review alert at submission. Feedback can be saved for a pending or
  unevaluable record. An identical replay returns the original timestamp.
  A conflicting verdict or new submission for a stale revision returns 409.
  Malformed or incompatible feedback returns 400.

`POST /internal/v1/fraud/explain` is private and accepts the same authenticated
three-feature payload as the scoring endpoint. Missing explanation support
returns 503. Java validates the response structure, model version, signed
additivity and agreement with the supervised score before saving a snapshot.
It preserves a valid assessment when attribution is unavailable.

## Phase 11 financial forecasting

- `POST /api/v1/forecasts` accepts `{target, categoryId?, currency, cutoff, horizon}`.
  Use `MONTHLY` for all expenses or `CATEGORY` with an owner expense category ID.
  Pick an ISO currency present in the owner's accounts, a first-of-month ISO date
  up to the current UTC month, and an integer horizon of 1–3 months. The cutoff
  is exclusive for actuals and inclusive for estimates. Invalid input returns
  400 and a foreign or missing category returns 404. The initial response is
  202 with a run summary. A second request while that owner has a queued run
  returns 409.
- `GET /api/v1/forecasts?page=0` returns `{items, hasMore}` with up to 25
  summaries sorted by cutoff, creation date and ID, newest first.
- `GET /api/v1/forecasts/{id}` returns `{run, actuals, recurring, modelVersion,
  points, evaluation}`; unknown or cross-owner IDs return 404. All three routes
  require a user session and derive the owner from it. Run statuses are
  `queued`, `complete`, `insufficient_data`, and `unavailable`. Actuals and
  recurring estimates are available as soon as the run is queued. Generate a new
  run to retry an unavailable inference dependency.

Actuals are nonnegative decimal strings at the selected currency's scale. They
cover at most 36 completed months, starting with the first active posting in the
lookback and filling internal and trailing gaps with zero. Only active expenses
in the requested currency and target contribute spending. Manual and confirmed
statement transactions are included. Each run needs at least 12 observed months
and spending in at least three of them. Opening balances, income, simulations,
unconfirmed previews, deleted rows and postings at or after the cutoff do not
contribute spending. Ledger corrections after submission are reflected in new
runs. Estimates and bounds appear only for complete runs.

`recurring` contains up to 25 currency-wide recurring expense estimates even
for category runs. It uses the Phase 6 repeated-charge cadence rules on up to
38 months of pre-cutoff ledger entries, omits stale candidates and annualizes
cost into a monthly equivalent. Each item contains `name`, `cadence`,
`lastPayment`, `nextPayment`, and `monthlyCost`. Subscription reviews do not
change historical estimates. Recurring estimates already contribute to spending
where there are matching past charges.

The private service-bearer-only `POST /internal/v1/forecasts` accepts
`{start, amounts, horizon, scale}`. `start` is the first actual month, and
`amounts` is its contiguous series of at most 36 decimal strings. No owner,
account, transaction, category, or merchant identifiers are sent. Each output
point includes `month`, `model`, `estimate`, `lower`, and `upper`. Java
validates response size, version, state, coverage, dates, horizon and monetary bounds
before saving. Each evaluation supplies `horizon`, `samples`, `firstMonth`,
`lastMonth`, `mae` for the three candidates and adaptive selection, and the
number `covered` by the nominal 80% interval. Coverage is `covered / samples`.

Rolling origins compare last-month spending, a three-month mean, and a damped
six-month linear trend anchored to the last month. At each scored origin, only
same-horizon errors already observable at that date can select the lowest-MAE
model and calibrate the empirical 80th absolute-residual percentile. All candidates
and the adaptive procedure are evaluated on the same dates for each horizon.
Bounds are clipped at zero. Coverage is empirical and may differ from 80%,
especially when few observations exist or spending changes.

## Phase 12 financial assistant

The authenticated collection at `/api/v1/assistant/conversations` accepts
`GET` and `POST`. Create a conversation with `{"title":"Monthly review"}`
(maximum 100 characters) and receive 201 with `id`, `title`, and `createdAt`.
Use `GET` and `POST` on `/{id}/messages` to list or create complete
question-and-answer entries. Both lists return `{items, nextCursor}` newest
first, using stable scoped cursors and a limit between 1 and 100. A message is
created with status 201. Delete a conversation with `DELETE /{id}` (204).
Deletion removes its messages in the same database transaction. Unowned and
unknown conversation IDs return 404.

Send a nonblank `question` of up to 500 characters with optional ISO dates
`from` and `to`, ISO `currency`, and `ledger` (`FINANCIAL` or `SIMULATOR`).
Dates are inclusive/exclusive and either both supplied or both omitted. The
default is the current UTC calendar month. The maximum range is 366 days.
Financial queries default to the first ISO currency from the owner's accounts
in sort order. Simulator alerts require a currency. The assistant accepts a
fixed set of whole-question phrases including `Spending`, `Category changes`,
`Budgets`, `Savings`, `Savings goals`, `Subscriptions`, `Fraud alerts`,
and `Forecasts`.

The message contains `id`, `question`, `createdAt` and `answer`. Answers
have an `intent`, `status` (`ANSWERED`, `INSUFFICIENT_DATA`, or
`UNSUPPORTED`), `summary`, `source`, labeled string `facts`, and nullable
`interpretation`. Provenance includes source name, ledger, currency, effective
date bounds, comparison start where applicable, and snapshot/cutoff date
where applicable. Monetary values are decimal strings at the source currency
scale. Counts are displayed as integer strings.

| Intent | Verified scope |
|---|---|
| Spending and category changes | Active posted financial records including confirmed imports. Compare against the preceding period of equal length. Category results show up to 25 largest absolute changes. |
| Budgets | Existing utilization for the calendar month containing the query start, up to 25 budgets. |
| Savings | Net ledger savings for the window, or current goal progress for `Savings goals`, up to 25 goals. |
| Subscriptions | Confirmed recurring estimates with a next payment inside the requested window, up to 25 items. |
| Fraud alerts | Counts of current assessment classifications by activity date and currency. The selected ledger determines whether activity is financial or simulated. |
| Forecasts | Latest saved monthly run with a cutoff in the requested window. Provenance uses its forecast horizon and cutoff. |

The private service-bearer-only `POST /internal/v1/assistant/explain` accepts
only `current` and `previous` validated decimal aggregates. It returns an
optional `trend` from a closed set. Java checks the selected trend against
those aggregates before rendering a fixed interpretation sentence. FastAPI
bounds the local Ollama call to 1.25 seconds and Java bounds the total
interpretation request to two seconds. Missing, malformed, contradictory,
and timed-out responses leave the verified answer intact.

## Phase 13 notifications and administration

All notification resources are scoped to the authenticated owner. Notification
IDs are UUIDs. Delivery sequences are owner-local decimal strings, kept as
strings to preserve integer precision in the browser.

| Route | Request and result |
|---|---|
| `GET /notifications` | Optional `unread`, sequence `cursor`, and `limit` from 1 to 100. Returns `{items,nextCursor,unreadCount,lastEventId}` from one snapshot, newest first. |
| `PATCH /notifications/{id}` | `{"read":true}` or `{"read":false}`. Returns the updated item. Repeat writes of the same value are idempotent. Unknown and foreign UUIDs return 404. |
| `GET /notification-preferences` | `{items}` lists all four kinds and their effective enabled values. Missing preferences default to enabled. |
| `PATCH /notification-preferences` | `{"kind":"FRAUD","enabled":false}` updates one kind. Kinds are `FRAUD`, `BUDGET`, `IMPORT`, and `RECURRING`. |
| `GET /notifications/stream` | Authenticated fetch with optional `Last-Event-ID`. Sends SSE `notification` events in increasing owner sequence, heartbeat comments, and `resync` on a stale cursor. |

A notification item contains `id`, `sequence`, `kind`, `eventCode`, `sourceId`,
`dueOn`, `createdAt`, and `read`. The stream accepts a canonical nonnegative
decimal sequence, replays up to the newest 250 deliveries, and closes after
about 17 seconds for reauthentication. A cursor ahead of the owner head or
more than 250 deliveries behind it yields `event: resync` with
`{"lastEventId":"..."}`. Clients load a fresh inbox snapshot and reconnect
using its head. An omitted cursor starts at the owner head. Capacity is
three concurrent streams per owner and 32 per application instance. Capacity
rejections return 429 with `Retry-After`.

Budget events follow upward transitions into threshold or overspent levels.
A budget that falls below a level can cross it again. Import events describe
persisted preview, failure, confirmation, or expiry. Fraud review events
distinguish financial and simulator activity. A confirmed recurring
subscription sends one reminder for each due date as it enters the configured
reminder window. The reminder scan can catch up through seven days after
the due date. Preferences apply when the worker processes an event. Skipped
events stay processed, and previously delivered items remain in the inbox.

All administration routes require the current ADMIN role. Ordinary USER
sessions receive 403. No credentials or profile names or emails are returned.

| Route | Request and result |
|---|---|
| `GET /admin/health` | Application liveness, database readiness, and internal ML readiness. |
| `GET /admin/statistics` | Counts of fraud assessment rows, including stored revisions, by ledger, classification, method and model version, and import counts by current status. |
| `GET /admin/users` | `{items,nextCursor}` with UUID, creation time, suspension and ADMIN flags. Supports exact `id`, UUID `cursor`, and `limit`. |
| `PATCH /admin/users/{id}/status` | `{"suspended":true,"reason":"..."}` or `suspended:false`. Reason is a nonblank string up to 300 characters. Each effective transition is audited and suspension revokes all sessions and pending reset tokens. Existing ADMIN accounts are protected from this operation. |
| `GET /admin/audit` | `{items,nextCursor}` with action, actor and subject UUIDs, reason, trace ID and timestamp. Deleted accounts have null references. Supports sequence `cursor` and `limit`. |
