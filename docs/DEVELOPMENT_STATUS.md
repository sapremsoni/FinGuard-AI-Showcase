# Development status

## Phase 17 completion report

| Field | Result |
|---|---|
| 1. Phase | 17, Deployment and Final Report. |
| 2. Objectives completed | Prepared and validated a single-host release configuration, rollout and rollback runbook, and a synthetic HTTPS restore. |
| 3. Files created | Standalone release Compose file, release environment template, TLS configuration, database provisioning and Flyway callback, and deployment and recovery test scripts. |
| 4. Files modified | Shared Nginx routes and packaging, SMTP TLS hostname verification, ML file secret support, isolated restart test guards and release documentation. |
| 5. Features implemented | HTTPS, canonical redirect, file secrets, split Flyway and runtime database roles, service probes, bounded log retention and isolated backup and rollback procedures. |
| 6. Services connected | Tested Nginx, Java, PostgreSQL and FastAPI on the release and restore projects. The development regression project also used Mailpit. |
| 7. API endpoints implemented | Existing endpoints exercised. Live OpenAPI matched Phase 16 byte for byte. |
| 8. Database changes | Existing Flyway V1–V12 applied. Release-only provisioning and callback control ownership and history privileges. Restored versions, checksums and exact data matched. |
| 9. Security measures implemented | TLS 1.2/1.3, HSTS, Secure session cookies, file-mounted secrets, private data ports, restricted runtime roles, authenticated private inference and isolated restore before ingress. |
| 10. Commands executed | [Phase 17 verification log](TEST_REPORT.md#phase-17-verification-log). |
| 11. Build results | PASS. Frontend lint, types and bundle, Java source build, Compose validation, Nginx configuration and healthy local stacks. |
| 12. Unit results | PASS. 12 frontend, 35 Java, 33 Python service and seven offline training and attribution tests. |
| 13. Integration results | PASS. 16 connected scripts, release smoke, hardening and stream checks over HTTPS, recovery and same-schema rollback and redeploy. |
| 14. End-to-end results | PASS. 18 desktop and 18 mobile Chromium cases, including route, accessibility, restart and outage scenarios. |
| 15. Regression results | PASS. Access, exact values, application workflows, migration integrity, security boundaries and preserved API contracts. |
| 16. Errors discovered | The initial connected wrapper referenced a missing fixture environment and tested the wrong local origin. |
| 17. Errors fixed | Corrected the environment source and reran the complete connected suite against the isolated target. |
| 18. Remaining issues | Fraud queue capacity and drain time, synthetic-only model evidence, three reviewed Spring advisories and one Starlette test-client warning. |
| 19. Untested functionality | Public domain and CA renewal, provider SMTP, off-host storage, OS image advisory scan, production-volume recovery, WAL replay and high availability were NOT RUN. |
| 20. Security concerns | Backend mounts the Flyway credential at startup. Internal bridges assume a trusted single host. Review host security and operational release gates before public traffic. |
| 21. Dependencies for next phase | Public deployment or paid infrastructure requires separate approval. |
| 22. Final status | Mandatory local verification PASS. Isolated deployment and restore verified. |

## Phase 16 completion report

| Field | Result |
|---|---|
| 1. Phase | 16, UI Redesign and Handoff. |
| 2. Objectives completed | Redesigned the existing public, account, finance, planning, risk and operations screens and verified the preserved UI and API behavior. |
| 3. Files created | Route, keyboard, theme and accessibility smoke specifications and a responsive Playwright navigation helper. |
| 4. Files modified | React shell, feature views and styles, browser fixtures, isolated restart test guard, test dependency locks and phase documentation. |
| 5. Features implemented | Grouped responsive navigation, active routes, page titles, skip link, theme selection, shared controls and feedback, chart styling and keyboard-scrollable tables. |
| 6. Services connected | Browser and connected tests used Nginx, Spring Boot, PostgreSQL, FastAPI and Mailpit in the isolated Phase 16 project. |
| 7. API endpoints implemented | Existing endpoints exercised. Live OpenAPI is byte-identical to the verified baseline. |
| 8. Database changes | Zero migration changes. Fresh Flyway V1–V12 and retained records after restart passed. |
| 9. Security measures implemented | Preserved the existing authentication and access gates. User and ADMIN browser paths, owner isolation, bearer-only streaming and ingress log redaction passed. |
| 10. Commands executed | [Phase 16 verification log](TEST_REPORT.md#phase-16-verification-log). |
| 11. Build results | PASS. Frontend lint, type checks and production build. Java 21 Maven verify, isolated Compose configuration and startup, and Nginx configuration validation. |
| 12. Unit results | PASS. 12 frontend, 35 Java, 33 Python service and seven offline training and attribution tests. |
| 13. Integration results | PASS. 16 connected scripts covering the prior integration chains, outage fixtures, stream completion and restart persistence. |
| 14. End-to-end results | PASS. 18 desktop and 18 mobile Chromium cases, including the route and accessibility smoke tests. |
| 15. Regression results | PASS. Existing route and authorization behavior, decimal values, data workflows, migrations, service health, restart, outage and API contract checks. |
| 16. Errors discovered | Narrow public navigation overflowed the 320-pixel viewport. The old mobile sign-out step assumed the navigation was expanded. The initial smoke test expected two direct paths outside the ingress allowlist. |
| 17. Errors fixed | Wrapped the narrow header controls, exercised mobile sign-out through the menu and aligned route assertions with verified ingress behavior. |
| 18. Remaining issues | Existing Starlette test-client deprecation warning. Java audit returned the three Spring view-rendering advisories reviewed in Phase 14. |
| 19. Untested functionality | Other browser engines, manual assistive technology, deployment, the full load benchmark and an independent database restore were NOT RUN. |
| 20. Security concerns | No new audit findings in the checked dependency sets. The theme preference is browser-local. The isolated tests used synthetic records. |
| 21. Dependencies for next phase | Phase 17 was approved from the verified Phase 16 commit. |
| 22. Final status | Mandatory local Phase 16 checks PASS. |

## Phase 15 completion report

| Field | Result |
|---|---|
| 1. Phase | 15, Integration and Performance. |
| 2. Objectives completed | Verified the 19 workflows and 14 integration chains, retained records through a full restart, and measured the documented workload and separate asynchronous timings. |
| 3. Files created | Synthetic load driver, restart and stream completion regressions, browser lifecycle coverage, quiet fraud probe and an analytics exception regression. |
| 4. Files modified | Analytics exception handling, notification stream dispatch authorization and verification documentation. |
| 5. Features implemented | A sanitized analytics dependency error and clean asynchronous stream completion. |
| 6. Services connected | Browser and load clients exercised the real ingress, Java API, PostgreSQL, Python inference and persistent notification delivery. |
| 7. API endpoints implemented | Existing endpoints exercised. Analytics returns the documented dependency error on transaction acquisition failure. |
| 8. Database changes | No schema changes. Fresh Flyway V1–V12, existing records across restart and a separate 250,000-transaction seed were verified. |
| 9. Security measures implemented | The internal stream completion dispatch can finish. The initial bearer check, live session checks and owner isolation were verified. |
| 10. Commands executed | [Phase 15 verification log](TEST_REPORT.md#phase-15-verification-log). |
| 11. Build results | PASS. Frontend lint, types and bundle, final Java verify and clean Compose service startup. |
| 12. Unit results | PASS. 35 Java, 12 frontend, 33 Python service and seven offline training and attribution tests. |
| 13. Integration results | PASS. All 14 documented integration chains, with direct restart and stream completion checks. |
| 14. End-to-end results | PASS. All 19 workflows, with 16 desktop and 16 mobile browser cases including lifecycle tests. |
| 15. Regression results | PASS. Applicable Phase 0–14 connected, migration, API, permission, restart, dependency outage and browser checks. |
| 16. Errors discovered | 33 failed load responses during database connection-pool pressure, including seven misleading analytics HTTP 401 responses. SSE completion also logged authorization failures after committing the response. |
| 17. Errors fixed | Analytics transaction acquisition now maps to HTTP 503. Internal notification completion dispatch finishes without reapplying the initial authorization rule. |
| 18. Remaining issues | Under the workload, 215,241 fraud jobs were pending at the final snapshot. The measured HTTP 503 responses remain part of the observed error rate. |
| 19. Untested functionality | Production hardware, external network latency, full-model mixed-load capacity, backlog drain time and concurrent SSE capacity were NOT RUN. |
| 20. Security concerns | The benchmark used synthetic profiles and its own signing key. Access and revocation were checked on the normal functional stack. |
| 21. Dependencies for next phase | Phase 16 was approved from the verified Phase 15 commit. |
| 22. Final status | Local mandatory checks PASS. The synchronous p95 was 29.354 ms against the 500 ms target at 1,639.797 requests/s. |

## Phase 14 completion report

| Field | Result |
|---|---|
| 1. Phase | 14, Hardening. |
| 2. Objectives completed | Reviewed security boundaries, patched confirmed findings, ran regressions and recovered synthetic data into fresh isolated stacks. |
| 3. Files created | Java artifact advisory scanner, hardening integration suite and synthetic recovery drill. |
| 4. Files modified | Maven dependency pins, Spring request parsing, Nginx and PostgreSQL logging, CI, fixture reset and security documentation. |
| 5. Features implemented | Strict JSON parsing, authenticated multipart resolution, limited ingress logs and repeatable backup verification. |
| 6. Services connected | Existing Nginx, Java, PostgreSQL, ML and Mailpit services exercised through normal ingress on source and restored stacks. |
| 7. API endpoints implemented | Existing API surface exercised. Ambiguous JSON now returns a validation error. |
| 8. Database changes | PostgreSQL logging configuration hardened. The clean migrations and restored Flyway V1–V12 history passed. |
| 9. Security measures implemented | Updated five Java dependency groups, redacted ingress URL logging and ordinary SQL statement logging, and verified access controls. |
| 10. Commands executed | [Phase 14 verification log](TEST_REPORT.md#phase-14-verification-log). |
| 11. Build results | PASS. Frontend checks, Java package, source images, Compose configuration and readiness. |
| 12. Unit results | PASS. 34 Java, 33 Python service, seven offline training and attribution, and 12 frontend tests. |
| 13. Integration results | PASS. 14 connected suites, including the Phase 14 ingress checks, plus two successful restore drills. |
| 14. End-to-end results | PASS. 28 Chromium cases, 14 each for desktop and mobile. |
| 15. Regression results | PASS. Applicable Phase 0–13 checks, including generated contracts and dependency failure and recovery. |
| 16. Errors discovered | Ambiguous JSON accepted, raw URLs logged, expired Docker network address pool, initial dependency tooling failures and 24 Java advisory matches. |
| 17. Errors fixed | Enforced JSON and upload parsing controls, reduced logging, supplied private subnets, restored audit tooling and cleared 21 Java matches. |
| 18. Remaining issues | Three Spring rendering advisories remain in the version inventory. FinGuard does not use the affected rendering paths. |
| 19. Untested functionality | Production-scale recovery, off-host backup retrieval, point-in-time restore, base OS advisory scanning and deployment were NOT RUN. |
| 20. Security concerns | Logical backups contain private records. Real recovery needs protected storage and reconciliation of post-snapshot deletions, credentials and privileges. |
| 21. Dependencies for next phase | Phase 15 was approved from the verified Phase 14 commit. |
| 22. Final status | Local mandatory checks PASS. Final measured synthetic recovery time was 36.74 seconds. |

## Phase 13 completion report

| Field | Result |
|---|---|
| 1. Phase | 13, Notifications and Administration. |
| 2. Objectives completed | Persistent owner inbox, preferences, authenticated live delivery, and ADMIN-only operational views and audited user status changes. |
| 3. Files created | Flyway V12, inbox, delivery worker, stream, admin APIs, responsive React views, and Java, frontend, live API and browser tests. |
| 4. Files modified | Identity/session validation, fraud and import workers, OpenAPI security, Nginx, React routing, CI and project documentation. |
| 5. Features implemented | Fraud, budget, import and reminder notifications, read/unread state, reconnect, replay, resync, redacted users, service health, statistics and audit history. |
| 6. Services connected | Existing source workflows and PostgreSQL outbox → delivery worker → authenticated Spring SSE and React inbox. Administration uses existing roles and health probes. |
| 7. API endpoints implemented | Notification list and update, preference list and update, SSE stream, admin health, statistics, users, status updates and audit. |
| 8. Database changes | V12 adds event, delivery, preference, inbox, budget severity and audit storage plus the suspension flag. The upgrade preserved prior assistant records. |
| 9. Security measures implemented | Principal-derived ownership, live ADMIN checks, explicit reason validation, session and reset-token revocation, bounded authenticated streams and nullable audit references on deletion. |
| 10. Commands executed | [Phase 13 verification log](TEST_REPORT.md#phase-13-verification-log). |
| 11. Build results | PASS. Frontend lint, type check and bundle, Java packaging, all source images, Compose and Nginx validation, and five healthy services. |
| 12. Unit results | PASS. 34 Java, 33 Python service, seven offline training and attribution, and 12 frontend tests. |
| 13. Integration results | PASS. 13 connected suites, including V12, four real event sources, duplicate and retry fixtures, replay, resync, isolation, ADMIN enforcement and audit. |
| 14. End-to-end results | PASS. 28 Chromium cases, 14 desktop and 14 mobile. |
| 15. Regression results | PASS. Applicable Phase 0–12 checks and prior dependency outage and recovery fixtures. |
| 16. Errors discovered | Initial registration fixture reset had no ingress traffic. Account deletion hit owner/child database lock cycles. Inbox SQL concatenation caused a 503. |
| 17. Errors fixed | Ran the fixture reset after registrations, removed lock cycles in delivery and producer paths, corrected SQL boundaries, and reran affected checks. |
| 18. Remaining issues | Live replay covers the latest 250 deliveries per owner and resync loads a fresh snapshot. Processed events are kept for deduplication until account deletion. |
| 19. Untested functionality | Production throughput, external notification channels and external deployment were NOT RUN. |
| 20. Security concerns | The reason is visible to administrators. Operational retention, restore and deployment hardening are future work. |
| 21. Dependencies for next phase | Phase 14 was approved and began from the verified Phase 13 commit. |
| 22. Final status | Local acceptance PASS. Hosted CI is tracked on the exact published commit. |

## Phase 12 completion report

| Field | Result |
|---|---|
| 1. Phase | 12, AI Financial Assistant. |
| 2. Objectives completed | Owner-scoped assistant history, deterministic financial answers with provenance, and optional local spending interpretation. |
| 3. Files created | Assistant controller, calculations, history, interpretation client, Flyway V11, responsive assistant page, and Java, Python, live API and browser tests. |
| 4. Files modified | Existing calculation services, OpenAPI security routing, frontend navigation and API client, Compose, CI and project documentation. |
| 5. Features implemented | Spending, category comparison, budgets, savings, confirmed subscriptions, fraud alerts, stored forecasts, saved answers and conversation deletion. |
| 6. Services connected | Protected React assistant → Spring API → owner-scoped finance services and PostgreSQL. Optional interpretation passes two verified aggregates to the private FastAPI endpoint and local Ollama. |
| 7. API endpoints implemented | Authenticated list and create for conversations and messages, conversation deletion, and the service-authenticated interpretation endpoint. |
| 8. Database changes | Forward Flyway V11 creates owner-scoped conversations and messages with composite cascading foreign keys and chronological indexes. |
| 9. Security measures implemented | Principal-derived ownership, closed intent selection, separate financial/simulator scopes, bounded optional calls, authoritative verified data and untrusted text excluded from inference. |
| 10. Commands executed | [Phase 12 verification log](TEST_REPORT.md#phase-12-verification-log). |
| 11. Build results | PASS. Frontend lint, types and bundle, Java packaging, three source images, Compose and Nginx configuration, five healthy services. |
| 12. Unit results | PASS. 32 Java, 33 Python service, seven Python training and attribution, and ten frontend tests. |
| 13. Integration results | PASS. Twelve live suites, including V11 preservation, known answers, ownership, deletion, prompt/document isolation and bounded inference fallback. |
| 14. End-to-end results | PASS. 24 Chromium cases, 12 desktop and 12 mobile. |
| 15. Regression results | PASS. Phase 0 documentation, Phase 1–11 live workflows and fault fixtures, offline training tests and browser checks. |
| 16. Errors discovered | Docker address pools exhausted, a shared request type and duplicate signal prevented frontend compilation, one fixture reused an account name, and a combined browser run hit registration limits. |
| 17. Errors fixed | Assigned isolated subnets, composed request cancellation with the existing timeout, made synthetic account names distinct, and reset the synthetic registration budget between browser projects. |
| 18. Remaining issues | Supported whole-question phrases use one currency at a time. Interpretation is optional and limited to spending comparisons. |
| 19. Untested functionality | Real Ollama model weights, production load and external deployment were NOT RUN. |
| 20. Security concerns | History retains original questions and verified snapshots until owner deletion. Self-managed Ollama should be reachable through a private endpoint. |
| 21. Dependencies for next phase | Phase 13 was subsequently approved and began from the published Phase 12 commit. |
| 22. Final status | Local acceptance PASS. Hosted CI is tracked on the exact published commit. |

## Phase 11 completion report

| Field | Result |
|---|---|
| 1. Phase | 11, Financial Forecasting. |
| 2. Objectives completed | Monthly and category spending forecasts, recurring expense estimates and rolling-origin accuracy measurement. |
| 3. Files created | Forecast controller, queue, inference client, worker, V10 migration, Python forecasting module, React page, and verification suites. |
| 4. Files modified | OpenAPI security scopes, recurring detection reuse, navigation and direct-route sign-in return, CI, and project documentation. |
| 5. Features implemented | Actuals, one- to three-month estimates, 80% ranges, forecast history, insufficient history and dependency failure states. |
| 6. Services connected | Financial ledger and PostgreSQL snapshots → Java worker → authenticated Python inference → protected forecast page. |
| 7. API endpoints implemented | Public authenticated `GET/POST /api/v1/forecasts` and `GET /api/v1/forecasts/{id}`; service-bearer-authenticated `POST /internal/v1/forecasts`. |
| 8. Database changes | Forward Flyway V10 creates owner-scoped run snapshots and per-horizon forecast points with ordered monetary bounds. |
| 9. Security measures implemented | Principal-derived ownership, owner/category foreign key, same-currency aggregation, private bearer authentication, and bounded model response validation. |
| 10. Commands executed | [Phase 11 verification log](TEST_REPORT.md#phase-11-verification-log). |
| 11. Build results | PASS. Frontend lint, types and bundle, Java 21 packaging, all source images, Nginx configuration and five healthy Compose services. |
| 12. Unit results | PASS. 29 Java, 28 Python service, seven Python training and attribution, and ten frontend tests. |
| 13. Integration results | PASS. Ten live suites including V9-to-V10, owner isolation, cutoff and currency scope, malformed requests, recurring estimates, outage, recovery and historical metrics. |
| 14. End-to-end results | PASS. 22 desktop and mobile Chromium cases, including two forecast cases. |
| 15. Regression results | PASS. Phase 0 documentation checks, prior live suites, frontend and backend checks, and reproducible Phase 8 training artifacts. |
| 16. Errors discovered | Docker Desktop was stopped, the sandbox blocked dependency lookup, a recreated Nginx had no registration fixture log, and the prior V9 check assumed it was the latest migration. |
| 17. Errors fixed | Started Docker Desktop, ran Python in the approved host environment, retried the fixture reset after traffic was recorded, preserved V9 prefix assertions and added V10 validation. Explicitly rejected fractional and string horizons. |
| 18. Remaining issues | Three-month monthly coverage was 69.2% on the synthetic fixture. Sparse data, unusual spending and incomplete ledger coverage limit accuracy. |
| 19. Untested functionality | Production workload and external validation on real household ledgers were NOT RUN. |
| 20. Security concerns | Snapshot history retains past aggregates until owner deletion. Usual service credential and TLS requirements apply outside isolated Compose. |
| 21. Dependencies for next phase | Phase 12 was subsequently approved and began from the published Phase 11 commit. |
| 22. Final status | Local acceptance PASS. Hosted CI result is tracked on the exact published commit. |

## Phase 10 completion report

| Field | Result |
|---|---|
| 1. Phase | 10, Fraud explanations and feedback. |
| 2. Objectives completed | Human-readable explanations, signed model contribution charts, revision history and owner feedback. |
| 3. Files created | V9 migration, fraud review service, exact SHAP implementation, history and chart UI, and integration and browser suites. |
| 4. Files modified | Private inference routes, Java fraud evaluation and API, Nginx routing, CI and project documentation. |
| 5. Features implemented | Versioned explanations on both scoring scales, rules-only and unavailable states, signed charts and four feedback verdicts. |
| 6. Services connected | Existing scoring queue → authenticated Python attribution → owner-scoped Java history and feedback API → fraud monitoring view. |
| 7. API endpoints implemented | `GET /api/v1/fraud/assessments/{id}/history`, `PUT /api/v1/fraud/assessments/{id}/feedback` and private `POST /internal/v1/fraud/explain`. The Phase 9 assessment and scoring contracts are preserved. |
| 8. Database changes | Forward Flyway V9 stores optional attribution snapshots and links one feedback verdict to each owner and assessment revision. |
| 9. Security measures implemented | Principal-derived access, ledger separation, authenticated inference, strict response and feedback validation, and replay-safe feedback. Training reads only synthetic inputs. |
| 10. Commands executed | [Phase 10 verification log](TEST_REPORT.md#phase-10-verification-log). |
| 11. Build results | PASS. Frontend lint, type check and production bundle, offline Java 21 verification and packaging, ML source image, Nginx config and five healthy Compose services. |
| 12. Unit results | PASS. 26 Java, 28 Python and 10 frontend tests. |
| 13. Integration results | PASS. Nine live suites, including SHAP additivity, failure states, explanation history, all verdicts, isolation, authenticated contracts and V8-to-V9 preservation of 29 existing assessments. |
| 14. End-to-end results | PASS. 20 desktop and mobile Chromium cases, including direct entry to fraud monitoring, signed charts, no-alert reporting and historical feedback. |
| 15. Regression results | PASS. Phase 9 baseline, all applicable Phase 0–9 live regressions, static documentation validation and two byte-matched Phase 8 training runs. |
| 16. Errors discovered | Sandboxed Python execution stalled. The small model test fixture emitted warnings. The first desktop/mobile fraud explanation cases found a missing Nginx route and sign-in return path for direct fraud monitoring navigation, followed by zero-width chart bars. |
| 17. Errors fixed | Reran Python in the approved environment with a fully observed training fixture. Registered the direct UI route and sign-in return path, used SVG geometry for visible bars, rebuilt the frontend, and reran browser verification. |
| 18. Remaining issues | Explanations use a synthetic reference and retain the Phase 9 model limitations. Earlier assessments without attribution snapshots remain unavailable. |
| 19. Untested functionality | Production workload, real-world explanatory validity and hosted CI were NOT RUN. |
| 20. Security concerns | Feedback is advisory and stored separately from inference and training. Existing local bundle trust requirements continue to apply. |
| 21. Dependencies for next phase | Explicit Phase 11 approval and existing Phase 10 verification evidence. |
| 22. Final status | PASS. Phase 11 remains on hold. |

## Phase 9 completion report

| Field | Result |
|---|---|
| 1. Phase | 9, Fraud risk integration. |
| 2. Objectives completed | Advisory inference connected from real transaction and virtual journal activity to the fraud monitoring view. |
| 3. Files created | Java inference client, queue worker and API, V8 migration, monitoring page, model build recipe and verification suites. |
| 4. Files modified | Frontend routing, private Python API and image, Python dependency locks, CI and project documentation. |
| 5. Features implemented | Past-only account evidence, labelled fallback, persisted score, classification, reasons, version and time, plus separate ledger and simulator views. |
| 6. Services connected | PostgreSQL queue → Java evaluator → authenticated Python scoring → PostgreSQL assessment → web interface. |
| 7. API endpoints implemented | `GET /api/v1/fraud/assessments` and private `POST /internal/v1/fraud/score`. |
| 8. Database changes | Forward Flyway V8 with owner-scoped keys, existing-record backfill and transactional enqueue triggers. |
| 9. Security measures implemented | Principal-derived scope, verified service bearer, bounded inputs and responses, one-second inference read timeout, no record identifiers sent to ML, and patched Python dependencies. |
| 10. Commands executed | [Phase 9 verification log](TEST_REPORT.md#phase-9-verification-log). |
| 11. Build results | PASS. Frontend lint, types and bundle, Java 21 verified JAR, ML source image and five healthy Compose services. |
| 12. Unit results | PASS. 25 Java, 10 frontend and 26 Python tests including training. |
| 13. Integration results | PASS. Seven prior live suites and the Phase 9 fraud suite. Fresh Flyway V1–V8 plus V7 upgrade with nine backfilled rows. |
| 14. End-to-end results | PASS. 18 desktop and mobile Chromium cases. |
| 15. Regression results | PASS. Baseline and Phase 9 live regressions, static documentation checks and two byte-matched Phase 8 training reproductions. |
| 16. Errors discovered | Maven download TLS failure, initial fixture configuration and response-framing failures, vulnerable Python transitive and test dependencies, and a browser selector timeout. |
| 17. Errors fixed | Rebuilt Java offline from cached dependencies, fixed fixture setup and request framing, upgraded dependency locks, selected the combobox by accessible role and reran affected checks. |
| 18. Remaining issues | Synthetic-only validation. The masked supervised model detected eight of 110 held-out synthetic fraud cases. Sparse history is unevaluable, non-INR inputs have rules-only coverage with adequate history, and completed fallback assessments are not automatically rescored. |
| 19. Untested functionality | Real-world model accuracy, production workload and hosted CI were NOT RUN. |
| 20. Security concerns | Load joblib only from the trusted ML image. Risk is advisory and does not control posting. Service and ownership checks passed in the isolated stack. |
| 21. Dependencies for next phase | Explicit Phase 10 approval and the versioned assessment contract. |
| 22. Final status | PASS. Phase 10 remains on hold. |

## Phase 8 completion report

| Field | Result |
|---|---|
| 1. Phase | 8, Synthetic Fraud Dataset and Model Training |
| 2. Objectives completed | Reproduced 50,000 synthetic transactions and evaluated four CPU-only fraud candidates. |
| 3. Files created | Offline generator, training CLI, scoring contract, pinned training dependencies and six tests. |
| 4. Files modified | Training CI step, ML Docker context exclusions, README, roadmap, dataset documentation, model card and verification records. |
| 5. Features implemented | Seeded chronological account cohorts, past-only features, training-only preprocessing and weighting, validation-based selection, benchmark reporting and versioned local artifacts. |
| 6. Services connected | Offline generator → feature extraction → training → persisted preprocessing and model → local scoring. |
| 7. API endpoints implemented | Offline Python scoring contract v1. |
| 8. Database changes | Zero. Existing Flyway V1–V7 verified on a fresh isolated database. |
| 9. Security measures implemented | Synthetic file separation, strict bounded scoring inputs, dependency and SHA-256 checks, trusted artifact loading and Docker context isolation. |
| 10. Commands executed | [Phase 8 verification log](TEST_REPORT.md#phase-8-verification-log). |
| 11. Build results | PASS. Frontend production bundle, Java 21/Spring Boot JAR and Compose runtime images. |
| 12. Unit results | PASS. 24 Java, 10 frontend, 18 existing Python and six Phase 8 Python tests. |
| 13. Integration results | PASS. All seven live suites, seven Flyway migrations and two full artifact reproduction runs. |
| 14. End-to-end results | PASS. All 16 desktop and mobile Chromium cases. |
| 15. Regression results | PASS. Prior service, identity, ledger, document, analytics, planning and simulator workflows. |
| 16. Errors discovered | Default Compose ports were occupied by the migration stack. The first offline Java rerun lacked the Maven Clean plugin. The pre-existing temporary Python environment had no executable. Initial sandboxed PyPI DNS access failed. |
| 17. Errors fixed | Ran an isolated stack on alternate ports. Recompiled from an empty target directory with cached Maven dependencies. Installed the pinned Python dependencies in a fresh environment and ran both suites. |
| 18. Remaining issues | The selected model missed 80 of 111 held-out fraud cases. The benchmark was retained at 50,000 rows. |
| 19. Untested functionality | Live financial scoring, real-world model performance, 100,000-row training and hosted CI execution. |
| 20. Security concerns | Joblib artifacts require trusted provenance. Live regression exercised owner isolation, authorization and dependency outages. |
| 21. Dependencies for next phase | Explicit approval and the tested offline inference contract. |
| 22. Final status | PASS. Phase 9 awaits explicit approval. |

## Phase 7 completion report

| Field | Result |
|---|---|
| 1. Phase | 7, Virtual Banking Simulator |
| 2. Objectives completed | Delivered an authenticated simulator over a dedicated synthetic journal. |
| 3. Files created | V7 migration, Java simulator service and controller, React simulator page, scenario unit test, integration and browser checks. |
| 4. Files modified | Navigation and protected routing, nginx, owner export, OpenAPI, CI, document isolation checks and project docs. |
| 5. Features implemented | Virtual accounts and exact balances, credits, debits, UPI and card payments, transfers, normal and suspicious scenarios, posted and declined status, paged history and consistency checks. |
| 6. Services connected | Browser → nginx → Spring Boot → PostgreSQL. |
| 7. API endpoints implemented | GET /api/v1/virtual, POST /api/v1/virtual/accounts, POST /api/v1/virtual/transactions. |
| 8. Database changes | V7 adds owned virtual accounts, journal operations and a derived double-entry view. |
| 9. Security measures implemented | Owner-scoped queries and keys, same-currency foreign keys, active-session write locking, exact money validation, owner export and cascading deletion. |
| 10. Commands executed | [Phase 7 verification log](TEST_REPORT.md#phase-7-verification-log) |
| 11. Build results | PASS. Java, frontend, nginx and pinned application runtime images. |
| 12. Unit results | PASS. 24 Java, 10 frontend and 18 Python tests. |
| 13. Integration results | PASS. Concurrent transfer, replay, forced rollback and retry, exact balances, owner isolation, imported record separation, history and export. |
| 14. End-to-end results | PASS. 16 desktop and mobile Chromium runs. |
| 15. Regression results | PASS. Earlier integration and browser workflows, including parser and database outage and recovery. |
| 16. Errors discovered | The pinned runtime lacked the default Java random algorithm. The reused test ingress reached the existing password-reset quota. |
| 17. Errors fixed | Used ThreadLocalRandom for synthetic amounts and reran the simulator. Expired the affected local test bucket and reran identity and the remaining checks. |
| 18. Remaining issues | GitHub-hosted CI and a full registry-based source image build on Cloud remain unverified. |
| 19. Untested functionality | Production capacity and later phase model training, scoring and explanations. |
| 20. Security concerns | The live suite verified independent synthetic owners and the owner-specific forced rollback. Production hardening and load checks have later gates. |
| 21. Dependencies for next phase | Explicit approval for reproducible datasets, feature engineering and model training. |
| 22. Final status | PASS. Phase 8 awaits explicit approval. |

## Phase 6 completion report

| Field | Result |
|---|---|
| 1. Phase | 6, Budget, Savings, and Subscription Management |
| 2. Objectives completed | Delivered linked planning workflows over the stored ledger. |
| 3. Files created | V6 migration, Java planning services and routes, React planning screens, cadence tests, browser and integration suites. |
| 4. Files modified | Dashboard, navigation and auth routes, nginx, owner export, OpenAPI, CI and project docs. |
| 5. Features implemented | Monthly and category budgets, threshold and overspend alerts, prior spending comparison, savings goals and income allocations, recurring candidates, review history and in-app reminders. |
| 6. Services connected | Browser → nginx → Spring Boot → PostgreSQL. |
| 7. API endpoints implemented | Budget list/create/edit/delete, goal list/create/edit/delete, allocations list/add/remove, subscription list/review. |
| 8. Database changes | V6 stores budget settings, goals and contributions, and confirmed/dismissed recurring reviews. |
| 9. Security measures implemented | Owner scopes, owned foreign keys, account locking, revision checks, authenticated export and strict decimal validation. |
| 10. Commands executed | [Phase 6 verification log](TEST_REPORT.md) |
| 11. Build results | PASS. Java, frontend, nginx and both application runtime images. |
| 12. Unit results | PASS. 23 Java, 10 frontend and 18 Python tests. |
| 13. Integration results | PASS. Budget reconciliation, shared income caps, recurring review and prior phase workflows. |
| 14. End-to-end results | PASS. 14 desktop and mobile Chromium tests. |
| 15. Regression results | PASS. Identity, ledger, statement, analytics, health and failure recovery tests. |
| 16. Errors discovered | Repeated browser and integration runs exhausted the existing development registration quota. |
| 17. Errors fixed | Added an explicit fixture boundary between integration and browser suites. Reran the full browser suite. |
| 18. Remaining issues | GitHub-hosted CI and stock registry-based image build remain unverified. Work is local and uncommitted. |
| 19. Untested functionality | Scheduled notification delivery and production capacity are later phase work. |
| 20. Security concerns | Live test coverage exercises independent synthetic owners and allocation caps. Production security audit is a later gate. |
| 21. Dependencies for next phase | Approval and an isolated virtual ledger for simulator transactions. |
| 22. Final status | PASS. Phase 7 awaits explicit approval. |

## Phase 5 completion report

| Field | Result |
|---|---|
| 1. Phase | 5, Financial Analytics Dashboard |
| 2. Objectives completed | Delivered owner-scoped analytics over stored manual and confirmed statement transactions |
| 3. Files created | Java analytics controller, aggregation service and tests, React dashboard and charts, API integration and browser checks |
| 4. Files modified | Recharts dependencies and lockfile, protected routing, nginx, OpenAPI policy, CI and project documentation |
| 5. Features implemented | Income, expenses, net savings, account balances, monthly cash flow, category and merchant breakdowns, prior-period comparisons, transparent savings rate and recent transactions |
| 6. Services connected | Browser → nginx → Spring Boot → PostgreSQL for repeatable-read dashboard data |
| 7. API endpoints implemented | GET /api/v1/analytics, /analytics/summary, /analytics/trends and /analytics/breakdown |
| 8. Database changes | None. Phase 5 reads existing ledger tables and indexes. Flyway history verified through V5. |
| 9. Security measures implemented | Principal-scoped aggregation, verified account filters, parameterized SQL, bounded date windows, fixed breakdown options and a read-only snapshot |
| 10. Commands executed | [Phase 5 verification log](TEST_REPORT.md) |
| 11. Build results | PASS. Java JAR, production frontend bundle, npm audit and both pinned runtime images. |
| 12. Unit results | PASS. Twenty Java, ten frontend and eighteen Python tests. |
| 13. Integration results | PASS. Four live dashboard scenario groups plus identity, ledger, document and foundation checks. |
| 14. End-to-end results | PASS. Twelve desktop and mobile Chromium runs. |
| 15. Regression results | PASS. Prior phase documentation, sign-in, statements, ledger, and service outage/recovery checks. |
| 16. Errors discovered | The initial baseline exhausted the existing test-ingress registration bucket. The initial dashboard browser check expected exact text from a compound row heading. |
| 17. Errors fixed | Expired the development test bucket between independent runs and used the accessible row heading. Reran both affected suites. |
| 18. Remaining issues | GitHub-hosted CI and a stock registry-based source build remain unverified. Work is local and uncommitted. |
| 19. Untested functionality | Budget, recurring payment and fraud panels, later phases and production load behavior. |
| 20. Security concerns | Scope and precision tested with independent synthetic users. Production capacity and security auditing are later gates. |
| 21. Dependencies for next phase | Explicit approval and the verified ledger and analytics contracts for budgets, savings goals and recurring payments. |
| 22. Final status | PASS. Phase 6 awaits explicit approval. |

## Phase 4 completion report

| Field | Result |
|---|---|
| 1. Phase | 4, Bank Statement and Document Processing |
| 2. Objectives completed | Connected secure upload, normalization, preview, manual confirmation, ledger writes, import history and private document review |
| 3. Files created | V4 and V5 migrations, Java document/import services, parser adapters and resource-limited worker, protected frontend screens, synthetic fixtures and integration/browser tests |
| 4. Files modified | Ledger insertion, shared upload/auth handling, export and OpenAPI, frontend routing, nginx, Python locks, CI, README, changelog and project docs |
| 5. Features implemented | CSV and text PDF statement parsing, row errors and category suggestions, explicit selected-row confirmation, duplicate checks, import history/report downloads, PDF classification and field evidence, correction and deletion |
| 6. Services connected | Browser → nginx → Java → private FastAPI for extraction; Java → PostgreSQL for previews, ownership, confirmation and ledger |
| 7. API endpoints implemented | Versioned owner-scoped imports, rows, error report, confirmation, documents and extraction routes, plus private parser and extraction endpoints |
| 8. Database changes | V4 adds import jobs, rows, document extractions and ledger provenance. V5 defers the three owner-scoped import links needed for complete deletion cascades. |
| 9. Security measures implemented | Multipart/media/signature and path validation, process resource limits, private authenticated parser, no raw payload persistence, ownership FKs, expiry, transactional replay and safe JSON error messages |
| 10. Commands executed | [Phase 4 verification log](TEST_REPORT.md) |
| 11. Build results | PASS. Spring Boot JAR, production React bundle and three verified runtime images. |
| 12. Unit results | PASS. Sixteen Java, seven frontend and eighteen Python tests. |
| 13. Integration results | PASS. Live import/document flow, duplicate/replay behavior, rollback, ownership, parser outage and ledger/identity regression. |
| 14. End-to-end results | PASS. Ten desktop/mobile Chromium runs. |
| 15. Regression results | PASS. Prior documentation checks, service startup, identity/roles, ledger and dependency outages. |
| 16. Errors discovered | nginx interpreted unquoted regex braces as syntax. Account deletion with imported links hit an immediate foreign-key check. |
| 17. Errors fixed | Quoted and tested nginx routes. Applied forward migration V5 and retested the complete deletion cascade. |
| 18. Remaining issues | GitHub-hosted CI and the stock multi-stage registry build remain unverified. Work is local and uncommitted. |
| 19. Untested functionality | Scanned-image OCR, unsupported bank templates, external bank integrations and later phases. |
| 20. Security concerns | Production parser deployment, external TLS controls, retention policy and high-volume upload load tests remain separate later work. |
| 21. Dependencies for next phase | Explicit approval and verified immutable ledger history and exact account balances for dashboard calculations. |
| 22. Final status | PASS. Phase 5 awaits explicit approval. |

## Phase 3 completion report

| Field | Result |
|---|---|
| 1. Phase | 3, Financial Accounts and Transactions |
| 2. Objectives completed | Connected financial accounts, transaction categories, income and expense recording, summaries, revision history and export across React, Java and PostgreSQL |
| 3. Files created | Flyway V3 ledger migration, Java ledger package and shared security/error types, finance pages and API client, money/cursor unit tests, ledger integration and browser tests |
| 4. Files modified | Identity export and category seeding, OpenAPI security, shared frontend authorization and navigation, nginx routes, CI, README, changelog and project documentation |
| 5. Features implemented | Account create/update/archive, category create/update/archive, transaction CRUD, duplicate confirmation, stable filter and sort pagination, revision history and financial JSON export |
| 6. Services connected | Browser → nginx → Spring Boot → PostgreSQL for owner-protected ledger workflows |
| 7. API endpoints implemented | Versioned account, category and transaction collection/detail routes, transaction history, and the additive financial section of the existing owner export |
| 8. Database changes | V3 creates owner-linked ledger tables, category templates, transaction snapshots, replay receipts and indexes |
| 9. Security measures implemented | Active-session checks on financial writes, principal-scoped queries and composite foreign keys, row-lock serialization, proven owner deletion cascade, strict decimal parsing, revision preconditions and bounded transaction pages |
| 10. Commands executed | [Phase 3 verification log](TEST_REPORT.md) |
| 11. Build results | PASS. Spring Boot JAR, production React bundle and two pinned runtime images. |
| 12. Unit results | PASS. Thirteen Java and seven frontend tests. Five Python tests passed as regression. |
| 13. Integration results | PASS. Four ledger scenario groups plus identity and foundation regression checks against actual local services. |
| 14. End-to-end results | PASS. Eight desktop and mobile Chromium checks. |
| 15. Regression results | PASS. Phase 0 documentation baseline, Phase 1 health and outage checks, Phase 2 identity and reset tests. |
| 16. Errors discovered | Initial baseline hit the existing test-ingress password reset quota, and an initial browser spec used an exact label query that did not select the account combobox. |
| 17. Errors fixed | Expired only the local test rate bucket between runs, corrected accessible select locators and reran affected checks. |
| 18. Remaining issues | GitHub-hosted CI and the stock multi-stage build over a standard network remain unverified. Work is local and uncommitted. |
| 19. Untested functionality | Statement import and import history, OCR, forecasting and production behavior belong to later phases. |
| 20. Security concerns | Reconcile ledger retention with later deployment policy and scaling targets. The current export collects the owner's snapshot in memory. |
| 21. Dependencies for next phase | Explicit approval, existing ledger and ownership contracts, parser dependencies and controlled upload storage |
| 22. Final status | PASS. Phase 4 awaits explicit approval. |

## Phase 2 completion report

| Field | Result |
|---|---|
| 1. Phase | 2, Authentication and User Management |
| 2. Objectives completed | Connected identity, role checks, profile management and session controls across React, nginx, Spring Boot and PostgreSQL |
| 3. Files created | V2 identity migration, Java auth module and JWT tests, React auth components and tests, identity integration and browser specs, administrator grant script |
| 4. Files modified | Service dependencies, Spring configuration, Compose, environment bootstrap, nginx, React entry and styles, CI, README, changelog and identity-related project docs |
| 5. Features implemented | Registration, login, logout, password reset, refresh rotation and revocation, profile edits, owner export and deletion, session management, USER/ADMIN and protected routes |
| 6. Services connected | React → nginx → Java → PostgreSQL for identity; Java → local Mailpit for reset delivery |
| 7. API endpoints implemented | Versioned auth, users/me, session, export and admin-access endpoints. Generated public OpenAPI contract. |
| 8. Database changes | Flyway V2 adds users, roles, user_roles, sessions, refresh and reset digests, and auth rate buckets to the existing V1 schema |
| 9. Security measures implemented | BCrypt, RS256 JWT verification, live session and role checks, atomic rotation, replay revocation, secure cookies on HTTPS, exact-origin and CSRF checks, scoped SQL, throttling and transactional deletion |
| 10. Commands executed | [Phase 2 verification log](TEST_REPORT.md) |
| 11. Build results | PASS. Production frontend bundle, Java JAR and both runtime images built. |
| 12. Unit results | PASS. Seven frontend and eight Java tests. Five FastAPI tests passed as regression. |
| 13. Integration results | PASS. Four identity groups on live services, plus Phase 1 dependency outage and recovery. |
| 14. End-to-end results | PASS. Six Chromium runs across desktop and mobile. |
| 15. Regression results | PASS. Phase 0 documentation verification and Phase 1 Java, Python, health, Compose and browser checks. |
| 16. Errors discovered | Web Locks type mismatch, ambiguous session locator, reset fragment handling on same-tab navigation and post-deletion redirect race. Repeated tests also reached the development ingress registration quota. |
| 17. Errors fixed | Corrected Lock Manager usage, made the locator exact, captured fragments on navigation, let the protected route redirect after deletion and separated test runs from the outage check |
| 18. Remaining issues | GitHub-hosted CI and the stock multi-stage network build remain unverified in this environment. Work is local and uncommitted. |
| 19. Untested functionality | Real SMTP relay, production key rotation and security audit, account/transaction logic and subsequent phases |
| 20. Security concerns | The Cloud ingress peer shares an IP rate budget. Configure trusted forwarding when deploying. Financial export expands as later data domains are added. Important production dependencies include a private SMTP relay and managed key storage. |
| 21. Dependencies for next phase | Explicit user approval and the verified identity and PostgreSQL baseline |
| 22. Final status | PASS. Phase 3 awaits explicit approval. |

## Phase 1 completion report

| Field | Result |
|---|---|
| 1. Phase | 1, Project Foundation and Service Connectivity |
| 2. Objectives completed | Initialized and built the service stack, validated Compose and clean-schema migration, and verified live frontend-to-database and authenticated backend-to-ML traffic |
| 3. Files created | Added Spring Boot service, Maven Wrapper and tests under backend/; React/Vite status page, nginx, lockfile and tests under frontend/; FastAPI, hashed locks and tests under ml-service/; root Compose, local credential generator, integration verifier and CI workflow |
| 4. Files modified | README.md, CHANGELOG.md, .env.example and existing architecture-support documentation for API, decisions, deployment, frontend handoff, known issues, user guide, status and verification |
| 5. Features implemented | Live health and readiness, advisory degradation, responsive system status with manual refresh, startup orchestration and CI checks |
| 6. Services connected | Browser → nginx → Spring Boot → PostgreSQL, plus Spring Boot → authenticated FastAPI |
| 7. API endpoints implemented | Public GET /api/v1/health/live and /api/v1/health/ready; private GET /internal/v1/health |
| 8. Database changes | V1 creates platform_schema_state with its readiness row and Flyway history |
| 9. Security measures implemented | Only ingress is published; split internal networks; scoped service bearer credential; least-privilege ML and Java runtime users; generated ignored 0600 environment file; ingress headers; no-store health responses |
| 10. Commands executed | [Phase 1 verification log](TEST_REPORT.md) |
| 11. Build results | PASS, production React bundle, Spring Boot JAR and three service images |
| 12. Unit results | PASS, four frontend, four Java and five Python tests |
| 13. Integration results | PASS, live ingress, migration, contract, isolation and dependency outage/recovery checks |
| 14. End-to-end results | PASS, two Chromium Playwright tests exercising the live service chain |
| 15. Regression results | PASS, Phase 0 documentation link and structure checks |
| 16. Errors discovered | Read-only default caches, constrained Docker disk space, Cloud registry CA and Maven proxy constraints, wrong Vitest suite discovery, frontend audit findings and proxied container loopback health probes |
| 17. Errors fixed | Workspace-local caches, smaller images and targeted cleanup, temporary trust/offline Maven build inputs, scoped Vitest discovery, updated package pins and direct loopback probes |
| 18. Remaining issues | GitHub-hosted run and stock one-command image build on a standard network remain unverified; phase files are local and uncommitted on main |
| 19. Untested functionality | Domain, user authentication, production deployment, ML performance and load behavior |
| 20. Security concerns | Local Compose shares the application/migration database role and uses private-network HTTP. Deployment TLS, distinct database roles, user authentication and full security audit belong to later phases. |
| 21. Dependencies for next phase | Explicit user approval, approval of the complete identity flow under Phase 2, and the passing Phase 1 baseline |
| 22. Final status | PASS. Phase 2 awaits explicit approval. |

## Phase 0 completion report

| Field | Result |
|---|---|
| 1. Phase | 0, Architecture and Environment Setup |
| 2. Objectives completed | Inspected the workspace and runtime, identified tool gaps, designed architecture, preliminary schema/API and security, defined 18 measurable phase gates, and established permanent instructions |
| 3. Files created | Root: AGENTS.md, README.md, ROADMAP.md, CHANGELOG.md, .env.example, .gitignore. Docs: ARCHITECTURE.md, API_CONTRACTS.md, DATABASE_SCHEMA.md, DATASET_DOCUMENTATION.md, DECISIONS.md, DEPLOYMENT.md, DEVELOPMENT_STATUS.md, FRONTEND_HANDOFF.md, KNOWN_ISSUES.md, ML_MODEL_CARD.md, REQUIREMENTS.md, SECURITY.md, TEST_REPORT.md, TEST_STRATEGY.md, THREAT_MODEL.md, USER_GUIDE.md |
| 4. Files modified | No preexisting files modified |
| 5. Features implemented | Design and local repository setup |
| 6. Services connected | Docker daemon inspected; application-level connectivity planned for Phase 1 |
| 7. API endpoints implemented | Zero; public and private API contracts drafted |
| 8. Database changes | Zero; preliminary ER diagram, ownership, indexes, constraints, concurrency, retention and migration design documented |
| 9. Security measures implemented | Ignore rules and an empty-value configuration inventory; runtime controls specified for later phases |
| 10. Commands executed | [Verification log](TEST_REPORT.md) |
| 11. Build results | NOT RUN, application scaffolds begin in Phase 1 |
| 12. Unit results | NOT RUN, zero tests |
| 13. Integration results | NOT RUN, zero tests |
| 14. End-to-end results | NOT RUN, zero tests |
| 15. Regression results | NOT RUN, no earlier implementation |
| 16. Errors discovered | Workspace root lacked Git metadata; javac and Maven commands absent; requested output path unavailable |
| 17. Errors resolved | Initialized a dedicated local main branch; identified reachable Docker daemon and documented Java build alternatives |
| 18. Remaining issues | Java compiler/Maven, exact package pins, parser samples and deployment-specific ownership and retention decisions |
| 19. Untested functionality | All runtime behavior, migration and integration chains, live security controls, ML evaluation and load targets |
| 20. Security concerns | Threats and residual risks tracked in [threat model](THREAT_MODEL.md); no runtime evidence yet |
| 21. Dependencies for next phase | User approval, a working JDK 21 build path, pinned Maven Wrapper, registry resolution and approved Phase 1 service scaffolds |
| 22. Final status | PASS for Phase 0 design and inventory. Phase 1 awaits explicit approval. |
