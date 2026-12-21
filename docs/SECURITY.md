# Security requirements

Treat browser, external files and model inputs as untrusted. Java resolves user identity from short-lived signed JWTs and checks session revocation and current privileges on protected requests. Use asymmetric keys with key IDs and planned rotation, BCrypt with measured configurable cost and a UTF-8 byte length limit consistent with BCrypt. Refresh and password reset use high-entropy tokens with only hashes persisted. Rotate refresh under a session lock. Reuse of a consumed token revokes the family. Coordinate tabs to avoid false reuse, and require reauthentication if token delivery becomes ambiguous.

Keep access tokens in browser memory. Scope the Secure HttpOnly SameSite refresh cookie to relevant operations and validate Origin and a CSRF token on cookie-authenticated actions. Serve through one origin by default. Local development origins are explicitly allowlisted if cross-origin access is needed. Protect with restrictive CSP, HSTS on HTTPS deployment, frame denial and MIME sniffing protection. Use parameterized SQL and allowlisted sort/group keys; render document and assistant text escaped.

Rate limit login, registration, refresh and reset using account and IP dimensions with bounded storage. Return uniform reset responses and use optional delivery through a local test mail catcher during development. Set expiry and one-time consumption. Keep balances and user data least privilege with scoped queries plus composite ownership constraints. Validate ADMIN access separately, audit state changes and restrict admin data to redacted identity and aggregate operations.

Authorize, size-limit and verify uploads by content and extension. Perform bounded parsing in a constrained private worker, cap page/row/decompression sizes, reject active content where applicable, use opaque server-generated paths outside the web root and remove transient originals through durable cleanup. Escape spreadsheet formula prefixes in CSV exports. Uploaded prose cannot confer permissions or define model tools. Inspect dependency advisories and runtime configuration in CI. Use owner-only secret files or deployment secret manager, encrypted disks/backups with separate key access, TLS in deployment, and sanitized structured logs. Never collect UPI PINs, CVVs, OTPs or banking passwords. Rehearse backup recovery and deletion. Keep payment execution within the separately scoped synthetic ledger.

## Phase 2 controls

Identity mutation uses PostgreSQL row locking and foreign-key ownership. The Java filter verifies signed claims and checks live authorization on every protected request. RS256 uses a generated 2048-bit key. BCrypt uses strength 12 and enforces its 72-byte input limit. Logout, rotation replay, password reset and account deletion revoke the relevant server-side session state. Strict origin and double-submit checks protect cookie-authenticated operations. Login and other anonymous identity mutations validate the origin. JavaScript keeps access JWTs in memory. The reset fragment is removed after capture, and reset mail failures are logged without recipients, token values or message contents.

Phase 3 ledger routes scope reads and mutations to the live session principal. Composite database ownership keys enforce transaction links to accounts and categories. Query values are parameterized, and the four supported sort orders are mapped to fixed SQL fragments. Account and category archive mutations preserve history. Account deletion cascades to owned financial rows, history and replay receipts. The JSON export uses owner scope, consistent snapshots and decimal strings.

Phase 4 validates path-free filenames, expected media types and PDF signatures. The private parser uses a byte cap, page and row caps, bounded extraction text, a subprocess memory/CPU limit and a deadline. It rejects encrypted, interactive and textless PDFs explicitly. Only normalized preview data or extracted document text and fields persist. User-supplied file names, document fields and text are rendered as text, and error reports contain controlled codes and messages. Confirmation rechecks active session, ownership, target account, revision, row selection and duplicate state under database locks.

Phase 5 analytics queries resolve the owner exclusively from the current access session and validate the optional account against that owner's account set. Date, currency and account values are parameters. Breakdown choices select fixed query expressions. The snapshot retains no dashboard copies of the user's financial records.

## Simulator controls

Virtual journal endpoints require an active session. Account lookups are scoped to the owner and composite keys enforce ownership and currency on transfer endpoints. An owner-scoped request UUID and transaction lock prevent duplicate posting and concurrent overspending. Virtual balances and generated scenario labels have independent persistence and export fields. The service exposes synthetic payment channels through local application endpoints.

## Phase 14 controls

The API rejects duplicate JSON keys and tokens after the first JSON value.
Multipart resolution waits until the authenticated request reaches its upload
handler. Ingress and backend body caps and the private parser limits remain in
effect. The ingress access log records a peer address, fixed route label,
status and duration. It omits request URLs, query strings, headers and bodies.
Ingress error logging starts at critical severity because request errors can
include raw URLs. Local PostgreSQL logs omit statement text and parameters on
ordinary errors. See the [recovery drill](DEPLOYMENT.md#phase-14-recovery-drill).

## Phase 17 deployment controls

The single-host release stack uses HTTPS at Nginx with TLS 1.2 and 1.3,
HSTS, a canonical HTTP redirect, and the existing request headers, route
allowlist, size bounds and sanitized access logs. Matching HTTPS Origin
checks and Secure session cookies passed on the loopback release stack.
PostgreSQL and ML expose no host ports. The operator provisions separate
Flyway and application credentials. The runtime role lacks schema creation
and access to Flyway history. The backend process can read both credential
files because it runs Flyway at startup. Host compromise and backend
process compromise remain privileged failure modes. The single-host
bridges protect placement and exposure. Multi-host encrypted service
transport requires a separate deployment configuration.

The final Java audit matched the three previously reviewed Spring 6.2.19
advisories for escaped field error rendering, SSE view fragments and XSLT
views. FinGuard serves JSON errors and data-only SSE and has no configured
XSLT views. Keep the advisories tracked and reassess if view rendering is
introduced. See the [deployment runbook](DEPLOYMENT.md) and
[Phase 17 test report](TEST_REPORT.md#phase-17-verification-log).
