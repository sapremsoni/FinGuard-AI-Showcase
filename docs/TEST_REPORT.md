# Phase 0 verification log

Date: 7 December 2026. Environment: Debian GNU/Linux 13.7 (trixie), x86_64, managed Cloud workspace.

| Command | Exit | Observed result |
|---|---:|---|
| `cat /etc/os-release`; `uname -m` | 0 each | Debian 13.7, x86_64 |
| `git --version` | 0 | 2.56.1 |
| `git status --short --branch` in /workspace | 128 | No repository at workspace root |
| `java --version` | 0 | OpenJDK runtime 21.0.13 |
| `javac --version` | 127 | Command unavailable |
| `mvn --version` | 127 | Command unavailable |
| `python3 --version` | 0 | 3.12.14 |
| `python3 -m pip --version` | 0 | 26.2.2 |
| `node --version`; `npm --version` | 0 each | 24.22.3 and 11.19.1 |
| `docker --version`; `docker compose version` | 0 each | Docker 29.9.2 and Compose 2.40.3 |
| `timeout 8 env -u DOCKER_HOST -u DOCKER_CONTEXT -u DOCKER_TLS -u DOCKER_TLS_VERIFY -u DOCKER_CERT_PATH docker --host=unix:///var/run/docker.sock info --format '{{.ServerVersion}}'` | 0 | Daemon 29.9.2, same result with /run/codex-docker/docker.sock |
| `git init -b main` in FinGuard-AI; `git status --short --branch` | 0 each | Dedicated local main, no commits, Phase 0 files untracked |

The toolkit probe passed as an inventory. Missing host Java build tools are recorded as a Phase 1 setup dependency. No dependency resolver, build, unit/integration/E2E/regression, migration, Compose application config, service startup or runtime security suite was run. Zero application tests executed because Phase 0 defines their requirements before implementing the application.

| Documentation check | Exit | Result |
|---|---:|---|
| `python3 /workspace/work/verify_finguard_docs.py` | 0 | PASS. Validated 20 Markdown files, 29 relative links, 11 Mermaid block structures, 14 module rows, 18 ordered phase gates and 22 numbered report fields. Diagram rendering and syntax parsing were outside this static check. |
| `git status --short --branch --untracked-files=all` | 0 | PASS. 22 new project files on local main. |
| `mkdir -p` for the projectless output path | 1 | BLOCKED by a read-only filesystem at /codex. The workspace copy remains available. |

# Phase 1 verification log

Date: 7 December 2026. Tests used the managed Debian 13.7 Cloud computer, Docker 29.9.2, Compose 2.40.3 and Chromium 156. The production frontend image built under Node 24.11.1. Frontend host checks used Node 24.22.3 and npm 11.19.1. Java ran under Java 21 and Maven 3.9.11. Python host checks used Python 3.12.14 and the service image used Python 3.12.12.

| Check and command | Exit | Result |
|---|---:|---|
| Phase 0 baseline: `python3 /workspace/work/verify_finguard_docs.py` | 0 | PASS. Documentation links, Mermaid block structure, 14 modules and 18 phase gates. Updated file discovery to exclude installed dependencies on the Phase 1 rerun. |
| `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` in frontend | 0 each | PASS. Four Vitest tests, successful type check, lint and production bundle. Suite discovery initially picked up the Playwright spec. Restricted Vitest discovery to source tests and reran. |
| `npm audit --audit-level=high` | 0 | PASS. The initial audit reported ten findings including one high and one critical. Updated Vite, Vitest and typescript-eslint to compatible fixed versions. Rerun reported zero findings. |
| `./mvnw -B -ntp verify` with workspace-local JDK and Maven settings/cache | 0 | PASS. Compiled, tested and packaged Spring Boot 3.5.16. Four JUnit tests, zero failures, errors or skipped tests. The same four passed in the container build. |
| `python -m pip install --require-hashes -r requirements-test.txt` and `python -m pytest -q` | 0 each | PASS. Hash-checked dependencies, five tests passed. Starlette reported an AnyIO TestClient deprecation warning. |
| `docker compose config --quiet` | 0 | PASS. Compose configuration validated with generated local credentials. |
| `docker build` for backend, ML and frontend with temporary Cloud registry settings | 0 each | PASS. Used Dockerfiles with temporary BuildKit CA mounts for npm/pip and an offline Maven cache populated through the configured proxy. Used the pinned Maven Wrapper inside the backend build. No Cloud CA, settings or cache was added to the repository or final runtime images. |
| `FINGUARD_BIND_ADDRESS=0.0.0.0 docker compose up -d --no-build --wait --wait-timeout 100` | 0 | PASS. All four services healthy. Flyway logs from the initial fresh volume show migration V1 applied to an empty schema. |
| `python3 tests/integration/verify-foundation.py` | 0 | PASS. Three scenarios covering ingress, database migration, Java-to-ML health, private route and port isolation, denial without a credential, correlation and response headers, live ML outage and recovery, and live PostgreSQL outage and recovery. |
| `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/usr/bin/chromium npm run test:e2e` | 0 | PASS. Two browser checks on desktop and dark-theme mobile. Both exercised the real readiness API and refresh action. |
| Headless Chromium screenshot and overflow check at 360px | 0 | PASS. Status page loaded and fit within the viewport. |
| `git check-ignore .env` and `stat -c '%a' .env` | 0 each | PASS. Credentials ignored by Git and protected by mode 600. |
| Workflow YAML structure and upstream tag-to-commit resolution | 0 | PASS. Read-only workflow permissions, required triggers and pinned action references verified. GitHub-hosted execution NOT RUN. |

Recovery details: the initial container build exceeded the Cloud disk capacity with VFS layer copies. Removed images and cache generated for this phase and chose smaller pinned base variants where applicable. Registry TLS required the Cloud CA for npm and pip. Alpine wget could not download Maven through the session proxy, and the proxy alias used by the host was unresolved inside the Java builder. Verified the Wrapper with a workspace-local JDK and replayed the container build offline with the resolved dependencies. Captured build transcripts in the workspace's `work/` directory. The first Compose startup also exposed the inherited proxy routing BusyBox loopback probes to a 403. Local health probes now use direct requests, and startup passed on rerun. The stock one-command build with registry access through a standard network and GitHub-hosted CI remain unverified on this managed executor.

Runtime acceptance is PASS. Domain, identity, financial, production-hardening, model and load checks are NOT RUN and belong to later phases.

# Phase 2 verification log

Date: 8 December 2026 (Asia/Kolkata). The checks used the existing Phase 1 PostgreSQL volume and the real nginx, Spring Boot, PostgreSQL, FastAPI and Mailpit services.

| Command or check | Exit | Result |
|---|---:|---|
| Phase 1 baseline and regression: `python3 /workspace/work/verify_finguard_docs.py`, `python3 tests/integration/verify-foundation.py`, status Playwright checks, and `python -m pytest -q` in ml-service | 0 each | PASS. Phase 1 contract, private services, dependency outage and recovery, status page and five Python tests. |
| `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` in frontend | 0 each | PASS. Seven Vitest tests, including a pending-write guard for a browser that switched accounts in another tab. |
| `npm audit --audit-level=high` | 0 | PASS. Zero findings in the locked frontend dependencies. |
| Workspace Java 21 `./mvnw -B -ntp ... clean verify` with the configured registry proxy | 0 | PASS. Compiled and packaged Spring Boot. Eight JUnit tests passed, including signed claims, JWT expiry, tamper rejection and BCrypt byte bounds. |
| `./scripts/init-dev-env.sh`, `docker compose config --quiet`, `git check-ignore .env`, `stat -c '%a' .env` | 0 each | PASS. Existing local database credentials preserved, signing key generated, configuration valid, local secrets ignored with mode 600. |
| `docker build` using the verified production JAR and React bundle and pinned production-stage images | 0 each | PASS. Rebuilt Java and nginx runtime images using temporary local contexts for the managed Cloud disk and registry constraints. The standard multi-stage build over a standard network remains unverified in Phase 2. |
| `FINGUARD_BIND_ADDRESS=0.0.0.0 docker compose up -d --no-build --wait` and PostgreSQL Flyway history query | 0 each | PASS. All five services healthy. V2 migrated the existing V1 schema. Flyway history reports both V1 and V2 successful. |
| `python3 tests/integration/verify-identity.py` | 0 | PASS. Four scenario groups covering normalized registration and duplicate prevention, invalid credentials, profile revisions and export, account isolation, USER/ADMIN authorization, Origin and CSRF, concurrent rotation and replay, logout and revocation, real reset email, expiry and single use, account deletion, rate limits and generated OpenAPI. |
| `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/usr/bin/chromium npm run test:e2e` | 0 | PASS. Six desktop/mobile tests covering the protected route, signup, sign-in, session restore, profile, export, USER denial, deletion, reset link and logout as well as live service status. |
| GitHub Actions YAML structure | 0 | PASS. CI wired to run identity integration and browser workflows. GitHub-hosted execution NOT RUN. |

Resolved an initial TypeScript Web Locks return-type error, an ambiguous Playwright locator, a same-tab reset fragment navigation bug and competing redirects after deletion. A run overlapped the PostgreSQL outage regression and was repeated sequentially. Repeated development runs reached the shared registration quota. The single test-ingress rate bucket was expired between independent runs on this local stack, leaving the application policy and rate-limit assertions in place.

Payment, financial transaction, document, production SMTP, full admin dashboard and deployment-security workflows belong to later phases. Test reset emails stayed in the local catcher.

The Compose stack was restarted with the hosted HTTPS preview origin. The first recreation hit the Cloud disk limit. Cleared unused task build cache and replaced only the stateless backend container, preserving PostgreSQL. Startup, the /login route, readiness and all four live identity integration groups passed again. The HTTPS-origin run verified the Secure refresh cookie while sending the configured Origin through local ingress.

# Phase 3 verification log

Date: 8 December 2026 (Asia/Kolkata). Tests ran against Compose with nginx, Spring Boot, PostgreSQL, FastAPI and Mailpit and used synthetic, owner-scoped records.

| Command or check | Exit | Result |
|---|---:|---|
| `python3 /workspace/work/verify_finguard_docs.py` | 0 | PASS. Validated 20 Markdown files, 32 relative links, 11 Mermaid block structures, 14 modules, 18 phase gates and 22 fields per completed phase report. |
| Baseline and regression `python3 tests/integration/verify-identity.py` | 0 on rerun | PASS. Identity registration, sessions, reset delivery, role enforcement and account deletion. The initial baseline reached the existing test-ingress password-reset quota and returned 429. Expired that development-only bucket between independent runs. |
| Workspace Java 21 `./mvnw -B -ntp -o -Dmaven.repo.local=/workspace/work/finguard-maven/repository clean verify` | 0 | PASS. Compiled and packaged the API. Thirteen JUnit tests passed, including five new money and cursor unit tests. |
| `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 each | PASS. Seven frontend tests passed and the production bundle built. |
| `npm audit --audit-level=high` | 0 | PASS. Zero available audit findings for the locked frontend dependencies. |
| `docker build` for the runtime API and web images, `docker compose config --quiet`, `docker compose up -d --no-build --wait` | 0 each | PASS. Used pinned runtime images with the verified JAR and frontend bundle in temporary Cloud build contexts. Five Compose services healthy. GitHub-hosted CI and a stock source-image build over a standard network remain unverified. |
| PostgreSQL `SELECT version, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank` | 0 | PASS. V1, V2 and V3 reported successful. V3 applied to the existing database volume. |
| `python3 tests/integration/verify-ledger.py` | 0 | PASS. Four live scenario groups. Account and category writes, foreign-resource isolation, revision checks, concurrent idempotency, explicit duplicate confirmation, amount and scale validation, exact multi-currency balances, search and pagination, delete history, archival, owner export, identity deletion cascade and generated OpenAPI. |
| `python3 tests/integration/verify-foundation.py` and `python -m pytest -q` in ml-service | 0 each | PASS. Foundation contract and live dependency stop/restart checks. Five FastAPI regression tests passed. |
| `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/usr/bin/chromium npm run test:e2e` | 0 on rerun | PASS. Eight tests on desktop and mobile. The first ledger runs timed out on a select-label query. Changed the test to use the select's accessible combobox name, verified both ledger journeys, and reran the full suite. |
| Workflow YAML structure, `git check-ignore .env` | 0 each | PASS. Ledger integration configured in CI and local secrets ignored. |

Statement import, AI risk, budgeting and production deployment checks are outside this phase. All financial test records and test account identifiers were generated for verification.

The backend was restarted with the configured HTTPS preview origin after the final browser run. The account route, readiness and all four live ledger checks passed again through the local ingress with that origin.

# Phase 4 verification log

Date: 8 December 2026 (Asia/Kolkata). Document fixtures are generated and synthetic. All integration assertions used the running PostgreSQL, nginx, Spring Boot and private FastAPI parser.

| Command or check | Exit | Result |
|---|---:|---|
| Phase 3 baseline `python3 tests/integration/verify-ledger.py` and documentation verifier | 0 each | PASS. Actual ledger API, exact balances, source security, owner isolation and documentation structure verified before editing. |
| Workspace Java 21 `./mvnw -B -ntp -o -Dmaven.repo.local=/workspace/work/finguard-maven/repository clean verify` | 0 | PASS. Sixteen Java tests, including three upload validation, path safety and digest tests. |
| `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` in frontend | 0 each | PASS. Seven frontend tests and a successful production bundle. |
| `npm audit --audit-level=high` | 0 | PASS. Zero available findings for the locked frontend dependencies. |
| `pip download --require-hashes --only-binary=:all: -r ml-service/requirements.txt` and `python -m pytest -q` in ml-service | 0 each | PASS. Offline hashed wheels verified, 18 Python tests passed. Coverage includes CSV/PDF layouts, HDFC, malformed or textless PDFs, worker limits, and authenticated private routing. |
| `docker build` for runtime images, `docker run --rm --entrypoint nginx finguard-ai-frontend -t`, `docker compose config --quiet` and `docker compose up -d --no-build --wait` | 0 on rerun | PASS. Three pinned runtime images built. The browser and Java images reused host-built artifacts because of the Cloud disk limits. The Python image used verified offline wheels. Five services healthy. Raw file upload and protected detail routes exercised. |
| PostgreSQL Flyway history query | 0 | PASS. V1 through V5 successful on the existing volume. |
| `FINGUARD_TEST_PARSER_OUTAGE=true python3 tests/integration/verify-documents.py` | 0 on rerun | PASS. Normalized preview and error report, foreign-user exclusion, actual CSV and PDF imports, partial selection, duplicate rechecks and parallel replays. A scoped PostgreSQL fixture triggered a failure on the second row and proved the first row, ledger history and confirmation status rolled back. Also verified limits, parser outage recovery, document evidence, corrections, deletion and owner export. |
| `python3 tests/integration/verify-ledger.py`, `python3 tests/integration/verify-identity.py`, `python3 tests/integration/verify-foundation.py` | 0 each | PASS. Prior phase ledger, identity, Mailpit reset, health and dependency outage checks. |
| `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/usr/bin/chromium npm run test:e2e` | 0 | PASS. Ten desktop and mobile runs, including file upload, choose rows, error report, confirmed ledger activity, PDF extraction, correction and deletion. |
| CI workflow parse, documentation checks and `git check-ignore .env` | 0 each | PASS. Doc integration and worker outage configured in CI. Ignored local credentials. GitHub-hosted execution NOT RUN. |

The first web container launch exposed an nginx regex syntax error on the UUID detail routes. Quoted the pattern, verified nginx configuration, rebuilt and reran. The initial document integration also found that immediate import foreign keys prevented account deletion when data spanned categories, statements and transactions. Added forward migration V5 to defer those three checks until the cascade completes. Reran account deletion successfully against live PostgreSQL.

Scanned-image OCR, unsupported PDF layouts, external bank feeds, production hardening and an unadapted registry-based image build on this Cloud executor remain outside the verified Phase 4 scope.

After the browser run, the backend was restarted with the hosted HTTPS preview origin. Both protected page routes, readiness and the four main live document integration groups passed again through local ingress using the preview origin.

# Phase 5 verification log

Date: 8 December 2026 (Asia/Kolkata). Analytics tests used synthetic owner-scoped transactions against the running PostgreSQL, Spring Boot and nginx services.

| Command or check | Exit | Result |
|---|---:|---|
| Phase 4 document integration baseline and documentation verifier | 0 on rerun | PASS. The initial baseline reached the development ingress registration quota. Expired only the saturated test-ingress bucket and reran against the Phase 4 stack. |
| Workspace Java 21 `./mvnw -B -ntp -o -Dmaven.repo.local=/workspace/work/finguard-maven/repository clean verify` | 0 | PASS. Twenty Java tests, including four new analytics tests for period boundaries, percentage arithmetic and cash flow state. |
| Frontend lint, typecheck, Vitest and production build | 0 each | PASS. Ten frontend tests, including three new date and precision tests. The Recharts bundle loads with the dashboard route. |
| `npm audit --audit-level=high` | 0 | PASS. Zero reported findings for the locked frontend dependencies at verification time. |
| Two `docker build` runtime images, `nginx -t`, `docker compose config --quiet`, and `docker compose up -d --no-build --wait` | 0 each | PASS. Java and web runtime images use tested host artifacts and pinned base images because of the Cloud disk and registry constraints. All five services healthy. |
| PostgreSQL Flyway history query | 0 | PASS. V1 through V5 remain successful. Analytics is read-only and does not introduce a migration. |
| `python3 tests/integration/verify-analytics.py` | 0 | PASS. Four live scenario groups verify authentication, ownership, exact ledger reconciliation, boundary dates, monthly totals, income and expense, balances, prior-period calculations, empty views, currency isolation, grouping remainder, focused endpoints and generated OpenAPI. |
| Identity, ledger, document and foundation integration scripts, and `python -m pytest -q` in ml-service | 0 each | PASS. Prior protected workflows and live parser/database outage regressions. Eighteen Python tests passed. |
| `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/usr/bin/chromium npm run test:e2e` | 0 on rerun | PASS. Twelve desktop and mobile runs, including actual chart rendering, the exact monthly table, date and account selectors, balance reconciliation and empty range behavior. |
| CI workflow parse, documentation verifier and `git check-ignore .env` | 0 each | PASS. Analytics checks included in CI and local credentials ignored. GitHub-hosted execution NOT RUN. |

The first browser run used an exact text selector that did not account for the category nested in each recent-transaction heading. Switched to the accessible row heading and reran. Repeated integration and browser runs also reached the existing registration quota. Expired the same local synthetic test-ingress bucket between runs and left the application's rate policy unchanged.

Budget progress, recurring payment forecasts and fraud alerts depend on later phases. Cloud verification used locally built runtime artifacts. A stock registry-based source build on this Cloud executor remains unverified.

After the browser suite passed, the backend was restarted with the hosted HTTPS preview origin. The dashboard route, readiness and all four live analytics integration groups passed again through local ingress using that origin.

# Phase 6 verification log

Date: 8 December 2026 (Asia/Kolkata).

| Check | Result |
|---|---|
| Phase 5 analytics integration and documentation verifier | PASS. Baseline checks completed against the existing stack. |
| Workspace Java 21 Maven Wrapper clean verify | PASS. Exit 0, 23 Java tests including three cadence tests. |
| Frontend lint, type checking, Vitest and production build | PASS. Exit 0, 10 frontend unit tests. |
| Python pytest regression and npm audit | PASS. Exit 0, 18 Python tests. npm audit reported zero findings. |
| Runtime images, nginx configuration and Compose startup | PASS. Exit 0, validated host-built artifacts in the pinned runtime images and started all five services. |
| Flyway installed versions query | PASS. V1 through V6 successful. |
| `python3 tests/integration/verify-planning.py` | PASS. Monthly/category budget CRUD, ownership and threshold states, savings allocations and ledger edits, recurring detection, confirmation/correction, reminders, export and deletion. |
| Identity, ledger, documents, analytics and foundation integration scripts | PASS. Exit 0 alongside the parser and PostgreSQL outage regressions. |
| Chromium Playwright suite | First run reached the shared registration quota at the last new synthetic enrolment. Expired the test-ingress bucket between integration and browser runs. The complete rerun passed all 14 desktop/mobile tests with exit 0. |
| CI workflow parse and documentation validation | PASS. Planning integration and a scoped registration fixture reset are configured. GitHub-hosted execution remains unverified. |

The Cloud stack uses pinned runtime images with locally built application artifacts. Full asynchronous notifications, external delivery and production capacity checks belong to later phases.

# Phase 7 verification log

Date 8 December 2026 (Asia/Kolkata).

| Command or check | Exit | Result |
|---|---:|---|
| Workspace Java 21 Maven Wrapper clean verify | 0 | PASS. 24 tests including the seeded normal and suspicious scenario range test. |
| Frontend lint, typecheck, Vitest and production build | 0 each | PASS. 10 unit tests and a production bundle. |
| `npm audit --audit-level=high` and Python `pytest -q` | 0 each | PASS. Zero reported npm vulnerabilities and 18 Python tests. |
| Compose config, application runtime builds, nginx config and Compose health | 0 each | PASS. Pinned runtime images used verified host artifacts. Five services healthy. |
| PostgreSQL Flyway history query | 0 | PASS. V1 through V7 successful on the existing development volume. |
| `python3 tests/integration/verify-simulator.py` | 0 on rerun | PASS. Payment types, decimal validation, insufficient funds, idempotent replay, concurrent overspend, same-key race, forced rollback and retry, scenarios, paging, owner scope, export, deletion and OpenAPI. |
| `FINGUARD_TEST_PARSER_OUTAGE=true python3 tests/integration/verify-documents.py` | 0 | PASS. Confirmed statement entries and their recorded account balance were unchanged by a virtual credit. Import, parser outage and document recovery checks passed. |
| Foundation, identity, ledger, analytics and planning integration scripts | 0 each on completed runs | PASS. Prior live workflows. The first identity run reached an existing password-reset quota on the local test ingress. |
| `PLAYWRIGHT_CHROMIUM_EXECUTABLE=/usr/bin/chromium npm run test:e2e` | 0 | PASS. 16 desktop and mobile runs, including simulator sign-in redirect, balances, transfer, declined scenario and journal checks. |
| CI YAML, repository document verifier and staged secret check | 0 each | PASS. Simulator verification is configured in CI. GitHub-hosted execution remains unverified. Local credentials and build artifacts are ignored. |

The first simulator integration run exposed a missing default random generator provider in the pinned runtime. The service now uses Java's ThreadLocalRandom for synthetic amounts. The full simulator integration run passed with that runtime. The identity rerun expired only the affected development test-ingress bucket before verifying password reset and session revocation.

## Phase 8 verification log

Validated on 8 December 2026 on WSL2 x86-64, starting from clean commit `2ae8ab72ce43d595b86270fb699097d7d1d19e7f`. The existing migration stack owned ports 3000 and 8025. Live checks used the isolated `finguard-phase8` project with ingress port 13000 and Mailpit port 18025.

| Command or check | Exit | Result |
|---|---:|---|
| Frontend baseline `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 | PASS. 10 unit tests and production Vite bundle. |
| `npm audit --audit-level=high` | 0 | PASS. Zero reported vulnerabilities. |
| `python -m pytest -q` from `ml-service` with the hashed test requirements | 0 | PASS. All 18 service tests. One existing Starlette/AnyIO deprecation warning. |
| `PYTHONPATH=ml-service python -m pytest -q tests/training` | 0 | PASS. Six tests, including 50,000-row determinism, temporal and account isolation, prior-only features, reproduction on a smaller training fixture, scoring round-trip, malformed inputs and unavailable artifacts. |
| `python -m pip check` | 0 | PASS. Dependency consistency. |
| `pip-audit --no-deps --disable-pip -r ml-service/fraud_training/requirements.txt` | 0 | PASS. No known vulnerabilities in the five pinned training dependencies. |
| `/usr/bin/time -v python -m fraud_training --output …` from `ml-service` | 0 each | PASS. Two full 50,000-row runs, 13.57 s and 8.33 s, with 214,040 and 216,428 KiB peak RSS respectively. |
| Byte comparison and SHA-256 across full runs | 0 | PASS. Three split CSVs, manifest and serialized model matched. Test metrics matched for every candidate. Per-model latency and other timing measurements are in the [model card](ML_MODEL_CARD.md#resource-measurements-and-scale-decision). |
| Pinned Java 21 build image, `./mvnw -B -ntp -o verify` from empty target directory | 0 | PASS. Fresh compile and Spring Boot packaging. 24 tests, zero failures, errors or skips. |
| `docker compose config --quiet` and `docker compose up --build --wait` | 0 each | PASS. Cached pinned images built and services started. Fresh PostgreSQL applied all seven Flyway migrations. |
| `python3 tests/integration/verify-foundation.py` | 0 | PASS. Health, Flyway, private service isolation, ML outage/recovery, database outage/recovery. |
| `python3 tests/integration/verify-identity.py` | 0 | PASS. Registration, authentication, roles, reset, isolation, rate limits and OpenAPI. |
| `python3 tests/integration/verify-ledger.py` | 0 | PASS. Exact amounts, revision and replay behavior, ownership and OpenAPI. |
| `FINGUARD_TEST_PARSER_OUTAGE=true python3 tests/integration/verify-documents.py` | 0 | PASS. Parser outage recovery, invalid files, import transaction safety and real/virtual ledger isolation. |
| `python3 tests/integration/verify-analytics.py` | 0 | PASS. Reconciliation, date bounds, multi-currency and account scope, and OpenAPI. |
| `python3 tests/integration/verify-planning.py` | 0 | PASS. Budgeting, goals, allocation limits and recurring reviews. |
| `python3 tests/integration/verify-simulator.py` | 0 | PASS. Concurrent posting, replay, rollback and retry, synthetic ledger isolation and OpenAPI. |
| `python3 tests/integration/reset-registration-fixture.py` then `npm run test:e2e` | 0 each | PASS. Reset the isolated fixture and passed all 16 desktop/mobile Chromium checks. |
| `git diff --check` | 0 | PASS. |

Initial startup exited 1 on a port bind conflict and passed after assigning isolated ports. The initial offline Java `clean verify` exited 1 because Maven Clean was absent from the image cache. Moving the ephemeral build output aside allowed a fresh compile and test run using cached dependencies. The first Python baseline command exited 127 because the old temporary environment lacked its executable, and the first dependency installation exited 1 on sandbox DNS. A fresh environment installed the pinned dependencies with permitted network access and both Python suites passed. Hosted CI and live model integration were NOT RUN.

## Phase 9 verification log

Validated on 9 December 2026 from `b0691f359e95b66e7e09be30b28c0bfed0465bec`.
The baseline Compose project used ingress 13009 and Mailpit 18029. The separate
Phase 9 project used ingress 13019 and Mailpit 18039. Tests used disposable
PostgreSQL volumes and synthetic fixtures.

| Command or check | Exit | Observed result |
|---|---:|---|
| Phase 8 baseline frontend lint, types, unit and build | 0 each | PASS. 10 unit tests and a Vite production bundle. |
| Baseline `docker compose config --quiet`, `up --build --wait`, and `verify-{foundation,identity,ledger,documents,analytics,planning,simulator}.py` | 0 each | PASS. Five healthy services and seven live suites, with parser and service outages enabled. |
| Baseline `reset-registration-fixture.py` and `npm run test:e2e -- --workers=2 --grep-invert 'fraud monitoring'` | 0 each on rerun | PASS. 16 desktop/mobile Chromium cases. |
| Phase 9 `npm run lint`, `npm run typecheck`, `npm test`, and `npm run build` | 0 each | PASS. 10 unit tests and a Vite production bundle. |
| Cached Java 21 build image, `./mvnw -B -ntp -o verify` with a fresh build directory | 0 | PASS. 25 tests, including malformed inference response validation, with zero failures, errors or skips. Packaged the executable API JAR. |
| `python -m pytest -q tests ../tests/training` from `ml-service` | 0 | PASS. 20 service tests and six Phase 8 training tests. The test client emitted one dependency deprecation warning. |
| Two `python -m fraud_training --output …` runs, then `cmp` and `sha256sum` | 0 each | PASS. Both full 50,000-record runs produced identical split CSVs, manifests and serialized models. The model hash matched the Phase 8 model card. |
| `npm audit --audit-level=high`, `pip check`, and separate `pip-audit --no-deps --disable-pip -r …` runs for service, test and training lockfiles | 0 each on rerun | PASS. No reported vulnerabilities in those lockfiles. |
| `docker compose build ml frontend`, pinned Java runtime image, Compose config and startup health | 0 each on rerun | PASS. Five healthy services. The Python source image generated the model bundle with the pinned training recipe. The Java runtime image used the verified offline build JAR. |
| PostgreSQL Flyway history on the fresh stack and V7-to-V8 upgrade in the baseline stack | 0 each | PASS. All eight fresh migrations applied. V8 upgraded the existing V7 volume in place and queued nine existing records. |
| Final Phase 9 `verify-{foundation,identity,ledger,documents,analytics,planning,simulator}.py` | 0 each | PASS. Seven prior live suites against the patched stack, including real PostgreSQL, ML and parser outage/recovery. |
| `FINGUARD_TEST_FRAUD_FAULTS=true python3 tests/integration/verify-fraud.py` | 0 on rerun | PASS. Real model scores, regular and suspicious cases, statement and simulator separation, advisory status, ownership, edits/deletes and concurrent idempotent replay. Tested real outage and an authenticated fixture for malformed and stalled HTTP responses. Validated authenticated OpenAPI and rules-only fallback. |
| Final `reset-registration-fixture.py` and `npm run test:e2e -- --workers=2` | 0 each | PASS. 18 Chromium cases, nine each on desktop and mobile. The new case creates a transaction through the UI and checks the resulting risk assessment and activity filter. |
| Static documentation and `git diff --check` | 0 each | PASS. Relative links, Mermaid declarations, ordered roadmap gates and clean diffs. |

The initial Java source-image build exited 1 because the Maven wrapper download
failed with a TLS error. The cached Java 21 environment built the same backend
source offline. Initial baseline browser testing used the default Mailpit port
and a registration bucket shared with integration fixtures. Eight cases failed
before switching to the isolated Mailpit port and expiring the fixture bucket.
An initial Python invocation from the repository root exited 2 on import
collection. A combined audit of hashed and unhashed lockfiles exited 1, so the
files were audited separately. Audit failures identified Starlette 0.50.0 and
pytest 9.0.1. FastAPI 0.166.0 resolves to Starlette 1.10.0, and pytest was
updated to 9.0.3. The patched audits passed.

The initial fault fixture exited 1 because its HTTP handler required
Content-Length. The Java client now supplies the JSON byte length, and the
fixture verified authenticated requests for both injected faults. The first
Phase 9 browser run passed all 16 prior cases and timed out in both new cases
when selecting the activity filter by exact label text. The tests now use
the select's accessible combobox name.

## Phase 10 verification log

Validated on 9 December 2026 from `b3ae342aadcafecf59d6b50f23037524eb5af527`.
The baseline Compose project used ingress 13109 and Mailpit 18109. The separate
Phase 10 project used ingress 13119 and Mailpit 18119. Both used isolated
PostgreSQL volumes and synthetic test records.

| Command or check | Exit | Observed result |
|---|---:|---|
| Phase 9 baseline frontend lint, types, unit and build | 0 each | PASS. 10 unit tests and a Vite production bundle. |
| Baseline Compose config/startup and `verify-{foundation,identity,ledger,documents,analytics,planning,simulator,fraud}.py` | 0 each | PASS. Five healthy services and eight live baseline suites, including the parser and fraud fault fixtures. |
| Baseline `reset-registration-fixture.py` and `npm run test:e2e -- --workers=2` | 0 each | PASS. All 18 Phase 9 Chromium cases ran on the verified baseline images. |
| Phase 10 `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 each | PASS. 10 unit tests and a production bundle. |
| Cached Java 21 build image, `./mvnw -B -ntp -o verify` | 0 | PASS. 26 tests with zero failures, errors or skips. The test checks signed additivity, response version matching and agreement with the reference score. Packaged the verified JAR in the pinned runtime image. |
| Phase 10 `docker compose build ml frontend` | 0 | PASS. Both source images built. The ML build regenerated the synthetic training and reference bundle. |
| `npm audit --audit-level=high`, `pip check` and three separate `pip-audit` lockfile audits | 0 each | PASS. No known vulnerabilities reported in the audited frontend, Python runtime, test or training lockfiles. |
| Two `python -m fraud_training --output …` runs followed by `cmp` and `sha256sum` | 0 each | PASS. Two 50,000-record runs matched byte for byte for split datasets, manifests and supervised pipelines. The model SHA-256 matches Phase 8. |
| Flyway V8-to-V9 upgrade plus `FINGUARD_TEST_PHASE9_ML=true python3 tests/integration/verify-explanations.py` | 0 | PASS. V9 preserved 29 existing assessment rows and their scores, versions, timestamps and reasons. The genuine Phase 9 ML image still scored new records while the Java API reported their explanations unavailable. |
| `python -m pytest -q tests ../tests/training` from `ml-service` | 0 on rerun | PASS. 21 service tests and seven training/attribution tests. Both model scales reconstructed from signed contributions. One existing Starlette test-client deprecation warning. |
| Phase 10 `docker compose config --quiet` and `up --no-build -d --wait --wait-timeout 120` | 0 each | PASS. Five healthy services with a fresh PostgreSQL volume. |
| Final `verify-{foundation,identity,ledger,documents,analytics,planning,simulator,fraud}.py` | 0 each | PASS. Eight prior live suites on the Phase 10 stack, including malformed response, timeout, real service outages and recovery. |
| `FINGUARD_TEST_EXPLANATION_OUTAGE=true python3 tests/integration/verify-explanations.py` | 0 | PASS. Live signed attributions for both models, preserved Phase 9 response fields, explanation history and versions, four feedback verdicts, invalid submissions, concurrent replays, cross-owner and cross-ledger denial, authenticated OpenAPI, Flyway V1–V9, and genuine outage with specific fired-rule explanations. |
| Final frontend rebuild, `nginx -t` and ingress probes | 0 each | PASS. Direct fraud navigation serves the app. The internal explanation endpoint remains private. |
| `npm run test:e2e -- --workers=2 tests/fraud-explanations.spec.ts` | 0 on rerun | PASS. Desktop and mobile rendered visible signed bars, saved alerted and no-alert feedback, and displayed the historical verdict after revision. |
| Final `npm run test:e2e -- --workers=2` | 0 on rerun | PASS. All 20 Chromium cases passed, 10 each on desktop and mobile. |
| Static documentation and `git diff --check` | 0 each | PASS. Relative links, Mermaid declarations, ordered roadmap gates and diff whitespace. |

The first sandboxed Python test run stalled and was cancelled with exit 130.
The rerun in the approved local environment passed. The initial attribution
test fixture fitted its scaler to entirely missing columns, which generated
three scikit-learn warnings. The fixture now fits on observed training
columns and still passes missing values at inference, matching the live
pipeline. The full Python rerun passed.

The initial Phase 10 browser run passed all 18 prior cases and timed out in
both new cases. A direct request to `/fraud` returned an Nginx 404 before the
client router could load. The frontend now explicitly serves the app at
that path. The failure snapshots were retained for diagnosis.

Recreating the frontend emptied its ingress log, so the fixture reset exited
1 until an invalid registration request recorded the test peer. The next
browser run passed all 18 prior cases and exposed a second direct-entry
issue in both new cases. The sign-in redirect allowlist sent users to their
profile after authenticating from the fraud page. The allowlist now accepts
the fraud route, and the browser test asserts the return URL.

With the return route fixed, both browser cases reached the charts and found
the correct signed values, but the original bars rendered with zero width.
SVG geometry now provides visible signed bars under the existing content
security policy. The browser assertion checks rendered bar width.

## Phase 11 verification log

Validated from `d1a2f69bba4f0f8d1e3afc505d76e4fbb8fcb4a0` on 10 December 2026.
The isolated `finguard-phase11` Compose project used port 3111 for ingress,
8111 for Mailpit and its own PostgreSQL volume. That volume started with the
verified Phase 10 code and was migrated in place to V10.

| Command or check | Exit | Observed result |
|---|---:|---|
| Baseline `npm test`, archive build and `FINGUARD_TEST_EXPLANATION_OUTAGE=true python3 tests/integration/verify-explanations.py` | 0 each | PASS. Ten frontend baseline tests, five healthy Phase 10 services, Flyway V1–V9, and three live explanation groups. |
| Frontend `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 each | PASS. Ten Vitest tests and production bundle. |
| `docker compose -p finguard-phase11 config --quiet`, source `up --build --wait`, and final backend `docker compose build backend` | 0 each | PASS. Source images built, five services healthy, Java 21 Maven `verify` compiled and packaged with 29 tests, zero failures, errors or skips. |
| Locked Python environment, `python -m pytest -q` from `ml-service` and `PYTHONPATH=ml-service python -m pytest -q tests/training` | 0 each | PASS. 28 service tests (seven new forecast cases) and seven offline training and attribution tests. Existing Starlette test-client deprecation warning. |
| Two full `python -m fraud_training --output …` runs, canonical comparison and `sha256sum` | 0 each | PASS. Same 50,000-record datasets, manifests, model bytes and non-timing evaluation results. Pipeline SHA-256 `f45c000893d951c2267f6069d47f9754ea6f512ef60a0fd6b095feecc4ee0165`. |
| `verify-{foundation,identity,ledger,documents,analytics,planning,simulator,fraud,explanations,forecasts}.py` | 0 each | PASS. Ten suites. Real PostgreSQL and ML outages, parser outage, scoring malformed-response and timeout fixtures, authenticated OpenAPI, owner isolation, forecast history and interval metrics, and forecast outage/recovery. |
| `npm run test:e2e -- --workers=2` | 0 | PASS. All 22 cases, 11 desktop and 11 mobile. Forecast cases covered direct entry, chart, monetary ranges, historical metrics and insufficient history. |
| `npm audit --audit-level=high`; `pip-audit --no-deps --disable-pip -r …` on the runtime, test and training lockfiles | 0 each | PASS. Zero known vulnerabilities reported. `.env` is ignored and has mode 600. |
| Final `docker compose up -d --no-build --wait`, `nginx -t`, migration and preservation SQL, forecast integration and targeted Chromium reruns | 0 each | PASS. V1–V10 successful; 12 baseline fraud evaluations and four feedback records remained after the migration. Fractional and string horizons rejected. All forecast integration groups and both browser cases passed again. |
| Static documentation verifier and `git diff --check` | 0 each | PASS. Relative paths, Mermaid block declarations, phase gates and 22 fields per completion report. |

Docker Desktop initially had no Linux engine socket. Starting it restored WSL
daemon access. Sandboxed Python dependency installation failed with DNS
resolution and the sandboxed test invocation stalled. The approved host
invocations installed the hash-locked packages and passed. A fixture-bucket
reset returned exit 1 immediately after recreating Nginx, whose new log had no
registration requests. The forecast suite itself passed and subsequent resets
passed once synthetic registration appeared in the new ingress log. A
full-directory byte comparison exited 1 because the training report contains
wall-clock fit and latency timings and machine usage. Comparing stable
artifacts and non-timing metrics passed. The Phase 10 migration assertion now
checks its migration prefix so it can run against V10.

### Forecast backtest

Synthetic 24-month INR fixtures. MAE is in INR. The adaptive model chose the
damped trend at each scored cutoff in these cases. Nominal interval coverage
is 80%; the table shows observed hits at each horizon.

| Target | Months ahead | Cutoffs | Selected MAE | Last-month MAE | Three-month mean MAE | Damped trend MAE | Observed coverage |
|---|---:|---:|---:|---:|---:|---:|---:|
| Monthly | 1 | 17 | 7.25 | 10.53 | 17.29 | 7.25 | 15/17 (88.2%) |
| Monthly | 2 | 15 | 10.54 | 17.20 | 25.80 | 10.54 | 13/15 (86.7%) |
| Monthly | 3 | 13 | 16.00 | 27.00 | 34.62 | 16.00 | 9/13 (69.2%) |
| Category | 1 | 17 | 6.63 | 9.35 | 13.76 | 6.63 | 16/17 (94.1%) |
| Category | 2 | 15 | 7.99 | 13.20 | 20.47 | 7.99 | 15/15 (100.0%) |
| Category | 3 | 13 | 10.00 | 20.08 | 27.69 | 10.00 | 12/13 (92.3%) |

## Phase 12 verification log

Validated on 10 December 2026 from verified Phase 11 commit
`63396dec75820f293f431ba2a35858ba0ea7ffef`. Its push workflow completed
successfully. The isolated `finguard-phase12` Compose project used ingress
3112, Mailpit 8112 and a dedicated PostgreSQL volume. The volume started
under Phase 11 and was upgraded in place.

| Command or check | Exit | Observed result |
|---|---:|---|
| Phase 11 source Compose build, startup and `verify-forecasts.py` | 0 on rerun | PASS. Five healthy services, Flyway V1–V10 and the expected monthly and category backtest results. |
| Frontend `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 each | PASS. Ten unit tests and a production bundle. |
| Source Compose build and Java 21 `./mvnw -B -ntp verify` | 0 | PASS. All three source images and 32 Java tests, including exact fallback for disabled, contradictory and stalled interpretation responses. |
| `python -m pytest -q` in the locked Python environment and `PYTHONPATH=ml-service python -m pytest -q tests/training` | 0 each | PASS. 33 service tests and seven training and attribution tests. The existing Starlette test-client deprecation warning remains. |
| `docker compose config --quiet`, `up --no-build -d --wait`, and `nginx -t` | 0 each | PASS. All five services healthy and Nginx config valid. |
| Flyway V11 and preservation SQL | 0 | PASS. Flyway V1–V11 successful. Three forecast records created before V11 remained after the upgrade. |
| `verify-{foundation,identity,ledger,documents,analytics,planning,simulator,fraud,explanations,forecasts}.py` | 0 each | PASS. Ten prior live suites, including actual database, ML and parser outages and recovery, malformed scoring fixtures, and historical forecast results. |
| `python3 tests/integration/verify-assistant.py` | 0 on rerun | PASS. Known answers, provenance, insufficient data, simulator separation, strict requests, owner denial on all protected conversation actions, scoped cursors, prompt and real PDF text isolation, authenticated OpenAPI and message deletion cascade. |
| `python3 tests/integration/verify-assistant-ollama.py` | 0 | PASS. The connected synthetic local HTTP fixture produced a valid interpretation. Contradictory and stalled responses returned exactly the disabled-mode facts. The stalled-body fallback took 1.29 seconds. The script restored disabled mode. |
| `npm run test:e2e -- --workers=2 --project=desktop` and the equivalent mobile run | 0 each | PASS. 12 desktop and 12 mobile Chromium checks, including direct assistant navigation, create, ask, reload, fallback displays, delete and viewport fit. |
| `npm audit --audit-level=high`, `pip check`, and three `pip-audit --no-deps --disable-pip -r` runs | 0 each | PASS. No known vulnerabilities in audited npm or Python lockfiles. `.env` is ignored and mode 600. |
| Static documentation verifier and `git diff --check` | 0 each | PASS. Local links, Mermaid declarations, phase gates, completion report fields and diff whitespace. |

The first baseline startup exhausted Docker's default address pools. An
isolated override supplied unused subnets. The first sandboxed forecast
check could not access Docker and passed with approved daemon access.
The first frontend build lacked cancellation support in the shared request
type. The next build exposed a duplicate abort signal. The client now combines
caller cancellation with its existing timeout. The initial assistant live
fixture attempted to create two accounts with the same name and received the
expected duplicate-name rejection. The fixture now includes the currency in
the name. The first combined browser run passed 22 cases, with two existing
mobile cases returning registration HTTP 429. Separate browser projects
with a test fixture reset both passed without changing production limits.

Running real Ollama model weights, production load testing and external
deployment testing were NOT RUN. The connected fixture verifies the Ollama
HTTP envelope, payload isolation, response validation and timeouts.

## Phase 13 verification log

Validated on 10 December 2026 from the published Phase 12 commit
`fdd2c5e552341b44a830956b730018c3bc0cb1a5`. The isolated
`finguard-phase13` Compose project used ingress 3113, Mailpit 8113,
four explicit private subnets and a dedicated PostgreSQL volume.

| Command or check | Exit | Observed result |
|---|---:|---|
| Phase 12 Compose build and startup and both assistant integration scripts | 0 each | PASS. Five healthy services, Flyway V1–V11 and the prior assistant contract, isolation and degraded-state checks. The initial registration fixture reset exited 1 before the new ingress had logged a registration and the subsequent reset exited 0. |
| Frontend `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 each | PASS. Twelve tests and a production bundle. |
| Source builds and Maven Java 21 `./mvnw -B -ntp verify` | 0 | PASS. All three images built and 34 Java tests passed with zero failures, errors or skips. |
| `python -m pytest -q` and `PYTHONPATH=ml-service python -m pytest -q tests/training` | 0 each | PASS. 33 service tests and seven offline training and attribution tests. One existing Starlette test-client deprecation warning. |
| `docker compose config --quiet`, `up --build -d --wait`, `nginx -t`, migration SQL | 0 each | PASS. Five healthy services and Flyway V1–V12. The in-place upgrade preserved two existing assistant conversations, six corresponding messages, and three active Phase 12 users. |
| `npm audit --audit-level=high`, `pip check`, and three `pip-audit --no-deps --disable-pip -r` runs | 0 each | PASS. No known vulnerabilities in audited lockfiles. The local `.env` is ignored and mode 600. |
| Targeted reruns of `verify-notifications-admin.py` and `verify-simulator.py` | 0 each | PASS. Four event sources, deduplication, rollback and retry, replay and resync, preferences, read state, owner and USER denial, audited status changes, account deletion and OpenAPI authorization. |
| Final connected regressions, from `verify-foundation.py` through `verify-notifications-admin.py` | 0 each after fixture reset | PASS. Thirteen live suites, including earlier authenticated APIs, real service outages and recovery, and the Phase 12 synthetic Ollama HTTP regression. |
| `npm run test:e2e -- --workers=2 --project=desktop` and the equivalent mobile run | 0 each on rerun | PASS. 14 desktop and 14 mobile Chromium cases. New browser flows covered live budget delivery, preferences, read state, admin health and aggregate views, and audited suspension/reactivation. |
| Static documentation verifier and `git diff --check` | 0 each | PASS. Relative links, Mermaid declarations, all phase gates, completion report fields and whitespace. |

The first simulator run returned HTTP 503 during synthetic account deletion.
PostgreSQL identified lock cycles between account deletion and a fraud or
notification delivery worker. Delivery now obtains the owner key lock before
locking an event. Fraud review persistence skips a busy owner without blocking
so the assessment stays pending. Scheduled import expiry also locks eligible
owners before updating their imports. The first inbox queries concatenated
SQL tokens, causing the initial Phase 13 API and desktop/mobile inbox tests
to exit 1. The corrected query separates the column list and FROM clause.

A full rerun on the reused stack exhausted the synthetic peer's
registration bucket. Documents, analytics, planning and simulator exited 1
on HTTP 429. All four exited 0 after resetting that fixture bucket on the
final image. The remaining live suites passed on the first final-image run.

The first browser rerun reached delivery and read state but checked a
server-controlled preference before its save returned. Waiting for the
saved state passed on both desktop and mobile.

The phase used synthetic data and in-app delivery. Production throughput,
external channels and external deployment were NOT RUN.

## Phase 14 verification log

Validated on 11 December 2026 from Phase 13 commit
`4875476a93fd0474906c38d7602d9cb584a0f2b3`. The source project
`finguard-phase14` used ingress 3114 and Mailpit 8114. Two independent
restore projects used ports 3115/8115 and 3116/8116. Each project used its
own private subnets and PostgreSQL volume.

| Command or check | Exit | Observed result |
|---|---:|---|
| Frontend `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 each | PASS. Twelve unit tests and a production bundle. |
| `docker compose config --quiet`, isolated builds and `up --build -d --wait` | 0 on rerun | PASS. Five healthy services. Final Maven Java 21 `verify` compiled and packaged the application and passed all 34 tests. |
| Locked `python -m pytest -q tests ../tests/training` in `ml-service` | 0 on rerun | PASS. 33 service and seven training and attribution tests. One existing Starlette test-client deprecation warning. |
| `npm audit --audit-level=high`, three `pip-audit --no-deps --disable-pip -r` runs and `pip check` | 0 on rerun | PASS. Zero known npm or Python lockfile findings. |
| `python3 scripts/audit-java-dependencies.py` on the original and rebuilt application JARs | 1 each | PASS after applicability review. OSV reported 24 matches across 79 dependencies initially and three after patching. The three remaining matches require Spring view or escaped-error rendering paths absent from FinGuard. |
| Targeted code, configuration and secret scans | 0 | PASS. Reviewed live role and session checks, owner-scoped SQL and SSE, request validation and parser bounds, React HTML sinks, worker subprocess arguments, network exposure, pinned images, runtime users and logging. Tracked files and Git history had no matches for the tested credential signatures. The ignored local environment file had mode 600. |
| `verify-foundation.py` through `verify-notifications-admin.py`, including the prior synthetic Ollama fixture | 0 each | PASS. All 13 prior connected suites on the final stack, including generated API contract, Flyway, dependency outages, authorization, replay and cross-user denial. |
| `verify-hardening.py` | 0 | PASS. Duplicate keys and trailing JSON rejected, query tokens denied on the stream, anonymous malformed multipart denied before parsing, both upload and ordinary request caps enforced, synthetic sensitive values absent from logs. |
| `npm run test:e2e -- --project=desktop --workers=2` and equivalent mobile run | 0 each | PASS. 28 Chromium cases, 14 each on desktop and mobile. |
| `verify-recovery.py` against two new restore projects | 0 each | PASS. Recovery took 25.80 seconds and 36.74 seconds respectively. Archive digest, catalog, and Flyway versions and checksums V1–V12 matched. Replayed a post-snapshot account deletion and cleared sessions, refresh digests and reset tokens before ingress. Verified new sign-in, old bearer denial, exact restored ledger value and assistant history through the API. |
| Documentation links and `git diff --check` | 0 | PASS. Phase gate, report fields, referenced files and diff whitespace checked. |

The initial baseline Compose startup exhausted Docker's default network
address pool. Explicit unused subnets allowed startup. npm advisory access
initially failed DNS and succeeded after retry. The initial Python environment
lacked model packages. The container fallback could not import its mounted
test runner, and a sandboxed native run stalled. The approved local run in a
temporary environment with the locked dependencies completed all 40 tests.

The Java fix pins Jackson 2.21.7, Log4j 2.25.5, Tomcat 10.1.59, Commons Lang
3.18.0 and PostgreSQL JDBC 42.7.12. The remaining Spring 6.2.19 OSV records
cover [escaped field error rendering](https://spring.io/security/cve-2026-59281/),
[SSE view fragments](https://spring.io/security/cve-2026-47890/) and
[XSLT views](https://spring.io/security/cve-2026-47884/). The current API
returns JSON errors and JSON notification events and has no XSLT view
configuration. Spring's patched 6.2 release requires enterprise support.
Reassess the advisories if server-side rendering is introduced.

The restore measurement starts from target PostgreSQL startup and ends
after authenticated smoke checks. Backup creation and image builds precede
the timer. The final synthetic archive was 236,783 bytes with SHA-256
`d8d7dcbc3a4007e972fd7f439731ec478c78c3d7ad8752f3b19f767d545354fa`.
Production data volume, encrypted off-host retrieval, WAL
point-in-time recovery, base OS package advisory scanning and external
deployment were NOT RUN. The deletion replay used a synthetic UUID record
held outside the archive and does not provide a production deletion journal.

## Phase 15 verification log

Base commit `d2a923ed3dd670ac8eea8bfe876770973bdf2597` passed
[Foundation CI](https://github.com/sapremsoni/fingaurdAI/actions/runs/48758297203).
Functional verification ran on `finguard-phase15` with ingress on 3115 and
Mailpit on 8115. The benchmark used `finguard-phase15-load` on 3125/8125.
Both projects started with fresh PostgreSQL volumes and private subnets.

### End-to-end evidence

Browser specifications ran on desktop Chromium and mobile Chromium. The
connected scripts exercised the same ingress with independent synthetic
accounts and real services. Rows refer to the workflow numbers in
[TEST_STRATEGY.md](TEST_STRATEGY.md).

| # | Workflow | Observed evidence |
|---:|---|---|
| 1 | Register and sign in | PASS. `identity.spec.ts` registers from the browser, signs in and restores a session. `verify-identity.py` verifies rotation, revocation and password-reset boundaries. |
| 2 | Create account | PASS. `ledger.spec.ts` creates a wallet and displays its exact opening amount. |
| 3 | Manual entry | PASS. `ledger.spec.ts` creates an expense, revises its amount, reconciles the balance and inspects its deletion history. |
| 4 | Upload | PASS. `documents.spec.ts` stages a statement and extracts a real synthetic invoice PDF. `verify-documents.py` covers invalid and oversized inputs. |
| 5 | Confirm import | PASS. `documents.spec.ts` confirms selected rows, then checks the refreshed transaction ledger. The API suite verifies duplicate and concurrent confirmation. |
| 6 | Analytics | PASS. `dashboard.spec.ts` checks totals, charts, scoped accounts and the empty range. `verify-analytics.py` reconciles dates and currencies. |
| 7 | Create budget | PASS. `planning.spec.ts` creates a budget and verifies reported progress. |
| 8 | Trigger alert | PASS. `notifications-admin.spec.ts` shows a live budget crossing. `verify-notifications-admin.py` also confirms a fraud alert and duplicate suppression. |
| 9 | Simulate payment | PASS. `simulator.spec.ts` posts a synthetic transfer and observes declined scenarios. The connected suite checks conservation under concurrent attempts. |
| 10 | Score | PASS. `fraud.spec.ts` shows a persisted assessment. `verify-fraud.py` verifies model versions and rules-only fallback. |
| 11 | Explain | PASS. `fraud-explanations.spec.ts` checks visible signed contributions for both models and the explanation version. |
| 12 | Submit feedback | PASS. `fraud-explanations.spec.ts` records alert and missed-fraud feedback and verifies history after revision. |
| 13 | Forecast | PASS. `forecast.spec.ts` checks forecast ranges, accuracy and insufficient history. The connected suite verifies real ML outage and recovery. |
| 14 | Assistant question | PASS. `assistant.spec.ts` submits a scoped question, reloads the saved answer and deletes the conversation. The connected suite verifies known totals and input isolation. |
| 15 | Read notification | PASS. `notifications-admin.spec.ts` receives an event through the stream, marks it read and verifies read state and preferences after reload. |
| 16 | Admin permissions | PASS. `identity.spec.ts` shows access denial. `notifications-admin.spec.ts` verifies redacted ADMIN views and reasoned status changes. |
| 17 | Export and delete | PASS. `ledger.spec.ts` validates exported values and history. `identity.spec.ts` deletes an account and returns to sign-in. |
| 18 | Restart persistence | PASS. `lifecycle.spec.ts` reloads the retained ledger row and session after restart. `verify-restart.py` checks account, transaction, import, assistant and inbox records, foreign owner denial and a new write. |
| 19 | Outage and recovery | PASS. `lifecycle.spec.ts` shows both outage states and recovery in the browser. `verify-foundation.py` independently checks readiness and liveness with ML and PostgreSQL stopped. |

### Integration chain evidence

| # | Chain | Observed evidence |
|---:|---|---|
| 1 | UI → auth → DB | PASS. `identity.spec.ts` and `verify-identity.py` verify persisted login, refresh rotation, reuse rejection and revocation. |
| 2 | UI → transaction API → DB | PASS. `ledger.spec.ts` and `verify-ledger.py` verify exact decimals, revision history, pagination and cross-owner denial. |
| 3 | Upload → parser → import → DB | PASS. `documents.spec.ts` and `verify-documents.py` verify parsed rows, owner-only confirmation, deduplication and durable imported rows. |
| 4 | Transactions → analytics → UI | PASS. `dashboard.spec.ts` and `verify-analytics.py` reconcile known totals, date endpoints and multiple currencies. |
| 5 | Transactions → budgets → notifications | PASS. `notifications-admin.spec.ts` and `verify-notifications-admin.py` verify one persisted crossing under retry and suppress disabled events. |
| 6 | Transactions → subscriptions → reminders | PASS. `verify-planning.py` and `verify-notifications-admin.py` verify recurring candidates, explicit confirmation and reminders with deduplication. |
| 7 | Payment → ledger → balance | PASS. `simulator.spec.ts` and `verify-simulator.py` verify both posting legs, concurrent overspend denial and conserved balances. |
| 8 | Transaction → model → score → alert | PASS. `fraud.spec.ts`, `verify-fraud.py` and `verify-notifications-admin.py` verify persisted versions and reasons, live alert delivery and malformed, stalled and unavailable inference fallback. |
| 9 | Alert → explanation → feedback | PASS. `fraud-explanations.spec.ts` and `verify-explanations.py` verify attribution, its history and owner/ledger boundaries. |
| 10 | History → forecast → UI | PASS. `forecast.spec.ts` and `verify-forecasts.py` verify intervals, insufficient data and scoped history. |
| 11 | Assistant → retrieval → response | PASS. `assistant.spec.ts`, `verify-assistant.py` and the existing Ollama fixture verify deterministic ledger facts and exact fallback. |
| 12 | Events → notifications → UI | PASS. `notifications-admin.spec.ts` and `verify-notifications-admin.py` verify deduplication, durable retry, reconnect/replay, stale resync, owner isolation and saved inbox state. |
| 13 | Admin UI → aggregates | PASS. `notifications-admin.spec.ts`, `identity.spec.ts` and `verify-notifications-admin.py` verify USER denial, live ADMIN checks, redacted aggregate responses and audit history. |
| 14 | Compose → health → application | PASS. `status.spec.ts`, `verify-foundation.py` and `verify-restart.py` verify fresh Flyway startup, real dependency outages and the same data after restart. |

Frontend lint, type checks, Vitest and production build exited 0 (12 tests).
The verified Java 21 source-image build was reused from the Docker cache.
The locked Python run exited 0 (33 service and seven training and attribution
tests, with the existing Starlette deprecation warning). The 15 connected
scripts and both 14-case browser projects exited 0. The baseline Docker
start first reported a missing Linux engine pipe. Starting Docker Desktop
and retrying resolved it. The first benchmark invocation exposed a Python
format-string error before starting the load stack. The revised runner
passed Python compilation before the full-duration retry.

### Performance method

The load generator and application shared an Intel Core i5-12500H machine
under WSL2 on Linux 6.18.58.1, with 16 logical CPUs and 8,164,069,376 bytes
of memory reported by Docker Desktop 4.101.0. Docker Engine was 29.10.1 and
Compose 5.8.1. Runtime versions were Temurin 21.0.9+10, Spring Boot 3.5.16,
PostgreSQL 17.7, Nginx 1.28.0, Python 3.12.12 and FastAPI 0.166.0. The
load driver used Python 3.12.3. Frontend build tooling used Node 24.11.1.
The functional project was stopped before the load project started.
All traffic used the local Nginx ingress over loopback HTTP.

Run `python3 tests/performance/phase15.py <network-override.yml> <output.json>`
from the repository root. Supply an override with dedicated available subnets.
The runner starts the isolated load project, refuses a populated database,
and seeds 500 synthetic users, one USD account per user and 500 transactions
per account. The 250,000 opening records cover dates in 2024, with synthetic
merchants, both income and expenses, and no category assignments. USD is
outside the fraud model input scope, so the mixed load measures the rules-only
worker path. A separate quiet INR probe covers the model path. Their fraud
rows are marked as historical rules-only fixture results to avoid measuring a
bulk historical backlog. New writes use the public transaction API and its
normal fraud queue. The load-only signing key is generated in a private
temporary directory. Authentication still verifies signatures and
server-side sessions for every API request. Login and refresh traffic are
outside this mix and were covered by the functional suite.

Twenty-five closed-loop clients used persistent HTTP connections, with
one request outstanding per client. Each client rotates through its own
20-user partition. The request cycles schedule 50% lists, 30% summaries,
and 20% writes. List calls return up to 25 records from the account. Summary
calls cover the full calendar year. Writes use distinct idempotency keys and
merchant references. Partial cycles at the measurement boundaries can
slightly change the observed mix. The 120-second warm-up is excluded
from the 600-second latency and throughput denominator. Percentiles use
successful responses, and unsuccessful responses are counted separately.
Ten-second queue samples track pending depth and oldest age. Completed
jobs are measured from enqueue to durable completion for the measurement
cohort, through the final snapshot. Jobs still pending are reported
separately.

A separate authenticated stream probe connects to ten individual owner
inboxes after synchronous measurement. It records time to the initial SSE
frame and time from a labelled SQL fixture enqueue through the real worker,
persistent inbox and SSE notification. It includes the local Compose/SQL
enqueue overhead. It measures sequential streams and does not establish
multi-stream capacity.

### Measured performance

The full run exited 0 on 11 December 2026 after 120 seconds of warm-up and
600 seconds of measurement. It issued 983,878 requests, with 983,845
successful responses and 33 errors (0.00335%). Throughput was **1,639.797
requests/s attempted** and **1,639.742 requests/s successful**. The observed
request mix rounded to 50% lists, 30% summaries, and 20% writes.

| Operation | Attempts | Failed responses | p50 ms | p95 ms | p99 ms |
|---|---:|---|---:|---:|---:|
| Transaction list | 491,937 | 20 HTTP 503 | 11.554 | 25.659 | 39.820 |
| Analytics summary | 295,164 | 7 HTTP 401, 4 HTTP 503 | 10.040 | 22.003 | 34.009 |
| Transaction write | 196,777 | 2 HTTP 503 | 19.836 | 40.502 | 93.859 |
| Combined | 983,878 | 33 | 12.458 | **29.354** | 49.927 |

The combined and individual p95 figures passed the 500 ms synchronous
target. Storage held 485,101 transactions after the workload, including
the seed and warm-up writes. The foreground figures are from the full
run that exposed the error handling issues below.

| Asynchronous check | Observed result |
|---|---|
| Fraud queue under load | 70 queue samples. At the final snapshot 215,241 jobs were pending and the oldest was 613.873 s old. No measurement-window fraud job had finished by that snapshot. |
| Notification queue under load | Sampled depth and oldest age were zero. The mixed requests did not create a notification workload. |
| Quiet INR fraud completion | 10 writes. Seven model-and-rules and three unavailable due to insufficient history. Enqueue-to-completion p50/p95/p99 were 630.162/781.889/781.889 ms. |
| Separate SSE connection | 10 authenticated sequential connections. First frame p50/p95/p99 were 7.222/165.425/165.425 ms. |
| Separate SSE notification delivery | 10 confirmed frames. Fixture enqueue-to-frame p50/p95/p99 were 1,005.637/1,008.973/1,008.973 ms. |

The run exposed several bursts of PostgreSQL connection-pool saturation.
Hikari reported all 10 connections busy and acquisition timing out at about
one second, with up to 15 waiters. The seven authorization-shaped summary
failures matched unhandled transaction-start exceptions in the analytics
controller. A targeted mapping now returns the existing sanitized
`DEPENDENCY_UNAVAILABLE` HTTP 503 response. The load's 503 responses
remain part of the recorded error rate. SSE probes also exposed an internal
asynchronous completion dispatch receiving a second authorization decision
after the stream response was committed. Only the servlet completion
dispatch for the stream can now proceed without another request-level
check. Initial stream authentication and live session verification remain
covered by the owner isolation, revocation and replay checks.

The fraud worker takes up to 20 jobs per batch with a 500 ms delay after
each batch. It could not keep up with approximately 328 accepted ledger
writes per second. This is a capacity limitation despite the synchronous
p95 result. A finite backlog drain time, sustained INR full-model capacity,
multiple simultaneous streams, production hardware and external network
latency were NOT RUN.

### Verification after the fixes

The independent stream regression first exited 1 against the original image
and found an `AuthorizationDeniedException` after resync. After rebuilding,
`verify-stream-completion.py` exited 0 and confirmed anonymous denial,
authenticated resync, clean EOF, and no authorization exception at completion.
Maven `verify` reran and passed 35 tests, including a protected analytics
controller test that injects the same transaction-start exception and checks
the sanitized HTTP 503 response. The scope of the performance rerun was the
affected error and stream paths. The full-duration figures above describe
the workload that exposed the issues.

The final connected rerun repeated all 15 scripts and both 14-case browser
projects with the patched backend. The quiet model probe rerun recorded
638.113 / 811.184 / 811.184 ms p50/p95/p99 across ten completed cases.
The benchmark and functional datasets remained in separate volumes.

The two isolated browser lifecycle tests also exited 0 in each Chromium
project, bringing the final total to 16 desktop and 16 mobile cases.
Run them separately with `FINGUARD_PHASE15_LIFECYCLE=true` and the
functional Compose project settings, using
`npm run test:e2e -- --project=desktop --workers=1 lifecycle.spec.ts`
and its mobile equivalent. The tests observed restart persistence,
degraded ML, unavailable PostgreSQL and recovery on both platforms.
No mandatory checks were blocked at the phase gate.

## Phase 16 verification log

The redesign started from verified commit
`7e10e009e1119b8c600d597b8f8c137003c87021` on `phase16/ui-redesign`.
Verification on 17 December 2026 used the isolated `finguard-phase16`
Compose project, its own PostgreSQL volume and four private subnets.
The ingress was bound to `http://127.0.0.1:3116` and Mailpit to
`http://127.0.0.1:8116`. Accounts and records were synthetic.

| Command or check | Exit | Observed result |
|---|---:|---|
| `npm ci`, `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 each on rerun | PASS. Baseline and redesigned frontend passed. Vitest reported 12 tests in four files. The final frontend source image compiled the production bundle. |
| `docker build --no-cache --target build -t finguard-phase16-java-verify backend` | 0 | PASS. Java 21 Maven `verify` compiled, tested and packaged the source. 35 tests passed with zero failures, errors or skips. |
| `python -m pytest -q tests ../tests/training` in `ml-service` | 0 on rerun | PASS. 33 service and seven offline training and attribution tests. One Starlette test-client deprecation warning. |
| `docker compose config --quiet`, `docker compose up --build -d --wait`, `docker compose exec -T frontend nginx -t` | 0 each on rerun | PASS. All five services healthy and Nginx configuration valid. Ingress readiness reported the API, PostgreSQL and ML ready. |
| Live `/api/v1/openapi` baseline and redesign comparison, plus scoped `git diff --exit-code` | 0 | PASS. Byte-identical OpenAPI documents with SHA-256 `a1228b7d69122064a5aa1d9a044e12a7222b0a2cf9c38e1fbe86f6de67b4bf42`. Backend, ML, Compose, Nginx, documented contracts and typed frontend API clients had zero diffs. |
| `npm audit --audit-level=high`, `pip check` and `pip-audit --no-deps --disable-pip -r` for the three Python requirement files | 0 each | PASS. No known frontend or Python vulnerability matches. |
| `python3 scripts/audit-java-dependencies.py` on the running image's packaged JAR | 1 | PASS after applicability review. 79 dependencies, three previously reviewed Spring view-rendering advisories. The packaged versions and findings match the Phase 14 review and the API continues to use JSON and data-only SSE. |
| `npm run test:e2e -- --project=desktop --workers=1` and mobile equivalent | 0 each on final rerun | PASS. 18 desktop and 18 mobile Chromium cases, including route, axe, keyboard, theme, populated chart and lifecycle coverage. |
| `npm run test:e2e -- --project=mobile --workers=1 notifications-admin.spec.ts` | 0 | PASS. Both mobile cases passed with the added axe scan of populated ADMIN content. The desktop scan passed in the full desktop run. |
| 15 connected `tests/integration/verify-*.py` scripts | 0 each | PASS. Foundation, identity, ledger, documents, analytics, planning, simulator, fraud, explanations, forecasts, assistant, assistant Ollama fixture, notifications/admin, hardening and stream completion. The parser, fraud, explanation and forecasting fault scenarios were enabled. Fresh Flyway V1–V12 passed. |
| `python3 tests/integration/verify-restart.py` | 0 | PASS. Restart retained sessions, accounts, exact ledger values, imports, assistant and inbox records. Foreign owner access stayed denied and new writes succeeded. |
| Route pattern comparison, contract path diff, documentation link check and `git diff --check` | 0 each | PASS. All 23 explicit React Router patterns matched the baseline. The local environment file is ignored and mode 600. |

The first baseline startup exited 1 at Docker network allocation. Explicit
private subnets let all services start. The first sandboxed npm install
exited 1 on an esbuild spawn error. The inherited Python test environment
exited 2 during collection because it lacked NumPy and joblib. Its replacement
passed outside the sandbox. The stalled sandboxed run was interrupted
with exit 130. A registration fixture reset exited 1 after frontend container
recreation removed the earlier ingress logs. The rerun reset the synthetic
rate-limit bucket after a registration appeared in the new ingress log.

The initial desktop smoke test incorrectly treated unknown direct URLs and
`/imports/new` as served pages. The baseline ingress already returns 404 for
these paths. The verified smoke scenarios cover the preserved allowlisted
routes, including UUID import and document paths, and the existing unknown
URL response. The first mobile password-reset test reached the signed-in
profile, then timed out at sign-out because the mobile menu was closed.
The updated test opens the menu before signing out.

The first 320-pixel public smoke found 345 pixels of page scroll width.
Chromium identified the navigation row as the overflow source. The revised
header wraps its controls below the brand at narrow widths and keeps the
theme label visible. The final Chromium measurement was 320 pixels of
scroll width on a 320-pixel viewport. Shared state styles were also applied to the remaining
feature-specific loading and empty views.

### Reproduction

Set `COMPOSE_PROJECT_NAME=finguard-phase16`, `FINGUARD_PORT=3116`,
`MAILPIT_PORT=8116`, `APP_PUBLIC_ORIGIN=http://127.0.0.1:3116`,
`FINGUARD_BASE_URL=http://127.0.0.1:3116`, and
`FINGUARD_MAILPIT_URL=http://127.0.0.1:8116`. If Docker's automatic address
pools are exhausted, pass a Compose override for the four networks with
known available private subnets. Start the stack with
`docker compose up --build -d --wait`. Set `FINGUARD_PHASE16_LIFECYCLE=true`
to enable the two browser cases that stop and restart this isolated project.
Run `npm run test:e2e -- --project=desktop --workers=1` in `frontend`, then
run the mobile project with the same options. Between projects, run
`python3 tests/integration/reset-registration-fixture.py` from the repository
root against this synthetic stack.

Axe checks cover the scanned WCAG 2.0 and 2.1 A/AA rules. The keyboard tests
check the skip link, visible focus, route focus, mobile menu activation and
Escape focus restoration. The populated dashboard checks both charts and
the original decimal totals, including the monthly totals table. The route
suite uses an intercepted temporary accounts error to verify loading,
error announcement, retry and the real empty response. Separate lifecycle
tests use real ML and PostgreSQL outages. Browser engines other than Chromium,
manual assistive-technology runs, deployment, full load benchmarking and
the independent backup restore drill were NOT RUN for this UI phase.

## Phase 17 verification log

Base `d4adbb560e8ab30538aa7a51896ad69f3049be40` passed Phase 16. Phase 17
ran on `phase17/deployment` on 17 December 2026. Each of the three test
projects had its own private subnets and PostgreSQL volume. The development
regression stack used `finguard-phase17` on 3117/8117, with Mailpit. The
release stack used `finguard-phase17-prod` on HTTP 3080 and HTTPS 3443.
The restore stack used `finguard-phase17-restore` on HTTP 3180 and HTTPS
3543. All host bindings were loopback. The production-shaped stacks used
local release images, generated synthetic credentials and a short-lived
self-signed certificate whose IP SAN was verified with an explicit trust
anchor. The production SMTP settings pointed to a placeholder relay.
HTTP, SMTP and data hosts outside the isolated environment received no
test traffic carrying application data.

| Command or check | Exit | Observed result |
|---|---:|---|
| Frontend `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` | 0 each | PASS. 12 Vitest cases in four files and a production bundle. The frontend container also rebuilt from source. |
| Source Docker build and Java 21 `./mvnw -B -ntp verify` | 0 | PASS. 35 tests, zero failures, errors or skips. |
| Locked `python -m pytest -q tests ../tests/training` in `ml-service` | 0 | PASS. 33 service and seven training and attribution tests. One Starlette test-client deprecation warning. |
| Development and release `docker compose config --quiet`, service startup, PostgreSQL provisioning, `nginx -t` | 0 each | PASS. Development and production stacks became healthy. Release published only its two loopback ingress ports and excluded Mailpit. Fresh Flyway V1–V12 applied with migration-owned tables and restricted runtime DML. |
| `python3 tests/integration/verify-deployment.py` | 0 | PASS. TLS 1.2/1.3, canonical 308 with a mismatched HTTP Host, HTTPS security headers, Secure and SameSite cookies, insecure Origin rejection, non-ADMIN denial, private internal endpoints and exact ledger amounts. |
| `python3 tests/integration/verify-deployment-recovery.py` | 0 | PASS. Verified custom archive catalog and SHA-256, restored into a fresh target under the migration role, matched Flyway versions and checksums, reconciled a post-snapshot deletion, cleared old sessions and tokens, and checked exact ledger and assistant data over HTTPS. The elapsed time was 26.52 seconds from target startup to authenticated smoke, excluding backup creation and retrieval. |
| Backend image rollback and redeploy with `docker compose stop frontend backend` and staged `up --no-build -d --wait` | 0 | PASS. Verified the running image identity and reran HTTPS smoke with the Phase 16 image and again after returning to the Phase 17 image. The same compatible database volume was used throughout. |
| HTTPS `verify-hardening.py`, `verify-stream-completion.py`, OpenAPI `cmp` | 0 each | PASS. Sanitized logs, body limits, strict JSON and bearer-only streaming. Byte-identical OpenAPI at SHA-256 `a1228b7d69122064a5aa1d9a044e12a7222b0a2cf9c38e1fbe86f6de67b4bf42`. Shared Nginx application locations exactly match Phase 16. |
| Chromium smoke on the HTTPS release ingress | 0 on rerun | PASS. Browser used the synthetic certificate’s public-key pin. Registration, Secure refresh cookie, authenticated reload and sign-out passed. |
| 16 connected `tests/integration/verify-*.py` scripts on the development fixture stack | 0 each on rerun | PASS. Foundation, identity, ledger, documents, analytics, planning, simulator, fraud, explanations, forecasts, assistant, Ollama fixture, notifications/admin, hardening, stream completion and restart. Real dependency outage and recovery paths and the labelled malformed/stalled inference fixtures ran. |
| Desktop and mobile `npm run test:e2e -- --project=<project> --workers=1` | 0 each | PASS. 18 desktop and 18 mobile Chromium cases, including the Phase 16 a11y checks, password reset through Mailpit, complete restart and dependency outages. |
| `npm audit --audit-level=high`, `pip check` and three `pip-audit --no-deps --disable-pip -r` scans | 0 each | PASS. No known npm or Python vulnerability matches in the audited dependency sets. |
| `python3 scripts/audit-java-dependencies.py` | 1 | PASS after applicability review. 79 packaged libraries, three known Spring 6.2.19 view-rendering matches. No new matches from Phase 16. |
| `git diff --check`, shell and Python syntax, API and migration source comparison, documentation links | 0 each | PASS. No API or migration changes. |

The initial connected-run wrapper used an incorrect local environment
filename. Its API calls failed before reaching the intended project and the
restart guard rejected the unscoped run. The corrected wrapper required the
environment file and all 16 scripts exited 0. The first auxiliary HTTPS
browser check used the wrong registration button label and omitted password
confirmation. The corrected browser smoke exited 0. The HTTPS rollbacks used
synthetic workloads with compatible migration history. The restore
reused synthetic signing material so the old bearer denial and cleared
database sessions could be checked independently of signing-key rotation.

### Pending production checks and carried-forward limitations

- **NOT RUN** Public or paid deployment, real-domain DNS and CA renewal,
  real STARTTLS relay and reset-email deliverability, host and image OS
  CVE scanning, off-host encryption or retrieval, representative restore
  timing, WAL replay, multi-host availability and production monitoring.
  The tested result is a loopback deployment rehearsal.
- **NOT RUN** Phase 17 load benchmarking. Phase 15 observed 29.354 ms
  synchronous p95 alongside 215,241 pending fraud jobs and a 613.873-second
  oldest job. Sustained full-model throughput, drain time and simultaneous
  SSE capacity remain unknown.
- **NOT RUN** Representative real-world model validation. Fraud and forecast
  evidence is synthetic or fixture-based, and outputs are advisory.
- **Tracked** Spring advisory matches `GHSA-549f-4rpc-3rw9`,
  `GHSA-j9f9-w8pj-32f8` and `GHSA-pc63-qcmh-9cmg`. Their view-rendering
  prerequisites are absent from the reviewed API and stream paths.
