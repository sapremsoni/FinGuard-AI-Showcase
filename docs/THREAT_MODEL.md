# Threat model

Assets include credentials and sessions, private transaction and document contents, simulation ledger integrity, audit records, model metadata and availability. Actors include unauthenticated abuse, a malicious signed-in user, a compromised worker or model, and misconfigured administrative access. Trust boundaries occur at browser ingress, Java resource authorization, SQL and file stores, asynchronous processing and authenticated Java-to-Python requests.

| Threat | Controls | Evidence required |
|---|---|---|
| Account takeover and replay | BCrypt, scoped rate limits, short JWT lifetime, transactional rotation, revocation, reset expiry | Expiry, logout, concurrent rotation and reset integration checks |
| IDOR and cross-user inference | Principal-scoped resources and joins, tenant-tagged caches, scoped SSE replay and minimal ML fields | Two users plus ADMIN against reads, mutations, lists, exports and notifications |
| Injection, CSRF and XSS | Bound statements, query allowlists, Origin/CSRF checks, CSP, escaped renderers and CSV export handling | Validation and regression assertions on authorized isolated fixtures |
| Malformed document or storage access | Signature validation, bounded parsing, generated keys, constrained worker, retention and attachment-only serving | Unsupported and malformed fixture rejection, cleanup and ownership checks |
| Ledger tampering and retries | Idempotency digest, stable lock order, currency-aware balance invariants and audit | Parallel transfer and interrupted-request consistency assertions |
| Model misuse and misleading alerts | Minimal features, strict schema, version and uncertainty disclosure, independent feedback and degraded status | Missing features, outage and advisory response assertions |
| Prompt injection and disclosure | Deterministic retrieval and totals, intent allowlist, untrusted document content kept outside instruction channel, no direct database tools | Factual/cross-user regression fixtures and operation with Ollama disabled |
| Denial of service | Quotas, bounded streams/queues, processing deadlines and backoff | Load and dependency outage exercises |
| Privileged misuse and audit disclosure | Least privilege, data-minimized aggregates, append-oriented operational audit with restricted retention | Verify ADMIN route denial and absence of raw user finance data |
| Secret or backup exposure | Managed secret files, encryption, rotation, deployment scans and isolated recovery drills | Secret scan, restore checksum and deletion replay checks |

Residual risks include parser-library defects, synthetic-to-real model drift, stolen browser sessions and privileged infrastructure compromise. Review threats when adding a file parser, external service or AI retrieval capability.

### Phase 12 assistant trust boundaries

The authenticated owner scopes every conversation, message and calculation.
A full-question allowlist selects read-only calculations. Imported document
text, user questions, merchant names and categories stay outside the optional
model request. Java sends only the two verified spending totals through the
authenticated private inference service. A bounded local Ollama response
selects a trend from a fixed set. Java checks it against the totals and
renders the sentence itself. History stores answer snapshots, including past
aggregates and the owner's original question, until conversation or account
deletion.
