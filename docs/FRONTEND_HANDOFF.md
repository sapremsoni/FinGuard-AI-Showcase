# Frontend handoff

## Phase 16 interface

`frontend/src/main.tsx` owns the React Router layouts, navigation groups, title, skip link and theme control. The signed-in sidebar shows the active route and groups links by task. Below 60rem, a Menu button expands the same links in the header. Escape closes the mobile menu and restores focus to its trigger. Route changes focus the main landmark.

`frontend/src/styles.css` defines surface, text, border, focus, chart and feedback tokens. The theme starts with the system setting. Explicit Light and Dark selections persist as the `finguard-theme` preference. Feature styles retain their layouts and use shared controls, cards, status colors and spacing. Wide tables scroll inside labelled, keyboard-focusable regions. Charts retain their textual labels, exact totals and table alternatives.

`SessionProvider` and `RequireSession` own identity and route authorization. Feature pages manage their local form and resource state. Typed feature API modules use the existing authenticated HTTP client. `ResourceState` renders loading and retryable errors. Feature pages own their task-specific empty states. Notification streaming retains its authenticated fetch, replay cursor and reconnect logic.

| Routes | Primary API groups |
|---|---|
| `/`, `/login`, `/register`, `/reset-password` | Health and authentication |
| `/dashboard`, `/analytics` | Owner-scoped analytics. The alias redirects to the dashboard. |
| `/accounts`, `/categories`, `/transactions` | Accounts, categories, transaction history and owner export |
| `/imports`, `/imports/:id` | Statement upload, history, preview and confirmation |
| `/budgets`, `/savings-goals`, `/subscriptions` | Plans and recurring payments |
| `/simulator` | Virtual accounts, scenarios and transactions |
| `/fraud`, `/forecasts`, `/assistant` | Advisory assessments, explanations, forecasts and conversations |
| `/documents`, `/documents/:id` | Document library, upload and extraction |
| `/notifications` | Inbox, preferences and live updates |
| `/profile`, `/security` | Profile, owner export, deletion and session management |
| `/admin` | ADMIN-gated monitoring and audited account actions |

Imports and documents use UUID detail URLs. The Nginx route allowlist returns HTTP 404 for unknown direct URLs. Signed-out protected requests go to sign-in, and the admin gate presents an access-denied screen to non-admin users.

## Verification

The isolated Phase 16 build passed 18 desktop and 18 mobile Chromium
cases. The suite checked keyboard and focus behavior, light and dark contrast
with axe, reduced motion, a 320-pixel public viewport, and populated
dashboard charts with exact ledger totals. The generated OpenAPI document
was byte-identical to the verified baseline. Manual assistive technology
and browser engines other than Chromium were outside the verified scope.
See the [Phase 16 verification log](TEST_REPORT.md#phase-16-verification-log).

Use the [API contracts](API_CONTRACTS.md) for integrations.

### Identity integration

`src/auth/api.ts` owns same-origin requests and refresh coordination. `src/auth/session.tsx` restores in-memory state and protects routes. The account and form components handle profile revisions, download, session revocation and password-confirmed deletion. The password reset screen captures the emailed token from the fragment and removes it from the address bar. Regression tests exercise these paths on desktop and mobile. Keep tokens out of persistent JavaScript storage and preserve the HttpOnly, CSRF, origin and ETag contracts during redesign.

### Financial ledger

Phase 3 adds protected account, category and transaction pages. Components under `src/finance/` use the shared authorized HTTP client. The forms preserve decimal amounts as strings, send ETags on changes, and reuse a transaction creation key when retrying the same payload. The transaction table provides filters, sort, pagination, deletion visibility and revision history. Browser tests cover creating an account and category, recording and editing an expense, balance reconciliation, history, export and deletion.

### Statements and documents

Phase 4 adds protected routes `/imports`, `/imports/:id`, `/documents`, and `/documents/:id`. The import flow supports file and account selection, layout selection, row review, partial confirmation, error download and history. The document library shows extracted text, heading and field evidence, corrections and deletion. The shared HTTP client lets the browser set multipart content boundaries. The screens render file names and extracted text as text. Contract and browser tests verify the upload, review, confirmation, and document correction flows.

### Analytics

The protected dashboard lives in `src/analytics/` and reads one snapshot through the existing authenticated API client. Users choose inclusive dates in the browser. The client converts the end date to the API's exclusive bound. Recharts plots the supplied values. Axis coordinates may use JavaScript numbers, while financial labels, tooltips and monthly table values use the original decimal strings. Keep the charts and exact alternatives together during redesign, and retain the browser regressions for totals, period filters, account filters and empty views.

Phase 6 adds protected `/budgets`, `/savings-goals` and `/subscriptions` pages and dashboard budget and upcoming-payment panels. Planning forms use the same-origin authenticated client and record revisions. Money is formatted from exact decimal strings.
