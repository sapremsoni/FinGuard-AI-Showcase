# FinGuard AI contributor instructions

## Before every phase

1. Read this file and relevant project documentation, especially [development status](docs/DEVELOPMENT_STATUS.md).
2. Inspect the repository and Git status. Preserve existing changes.
3. Review prior decisions, current dependencies and the phase's risks.
4. Confirm the previous phase passed its mandatory checks and that the user approved this phase.
5. Run applicable baseline tests and prepare a concise implementation plan.

## During every phase

1. Complete the approved phase and connect all required layers through their normal entry points.
2. Preserve working behavior, versioned API contracts and backward-compatible database changes. Use forward Flyway migrations and document any breaking change.
3. Add unit and integration tests and end-to-end tests where applicable. Exercise invalid inputs, edge cases and unavailable dependencies.
4. Keep architecture changes proportional. Handle errors explicitly, preserve consistency across retries and concurrency, and use documented degraded states.
5. Keep user data isolated and secrets out of source, logs and test fixtures. Use synthetic or appropriately anonymized data in development.
6. Preserve unrelated work. Obtain approval for destructive operations, pushes, protected merges, paid resources and the next phase.
7. Run and preserve failing tests during diagnosis. Record actual results and use real implementations with clearly labelled simulations and test fixtures.

## After every phase

Run applicable frontend build, type check, lint and unit tests, backend compile, unit and integration tests, Python tests, API contract validation, Flyway migration tests, Compose validation, service startup and health checks, browser end-to-end tests, prior-phase regression tests and security checks. Investigate recurring failures at their cause, fix defects and rerun affected checks. Record commands, exit codes, counts, failures and execution outcomes in [test report](docs/TEST_REPORT.md) and update [development status](docs/DEVELOPMENT_STATUS.md).

Use PASS for verified requirements, FAIL for failed mandatory checks, BLOCKED for mandatory checks prevented by a dependency, and NOT RUN for checks outside the executed scope. Keep a phase open when mandatory checks fail or are blocked. Include the 22 completion report fields in the development status. Stop at each phase gate and request approval before starting the next phase.
