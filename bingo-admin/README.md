# Bingo Admin

React 18, TypeScript, and Vite console for authorized administration and
support workflows.

## Configuration and development

Use the Node.js version in the repository `.node-version` file (22.23.4) and npm. Set `VITE_API_BASE_URL` to the public API origin
(not an API path); Vite embeds it in the frontend bundle, so it is configuration
and never a secret. For local development, set it in ignored `.env.local`:

```bash
VITE_API_BASE_URL=http://localhost:8080
```

Set `VITE_DEPLOY_ENVIRONMENT=qa` in `.env.local` when a local admin build
should be visibly marked as the test environment (for example, when using a
local API URL). The deployment workflow sets this automatically for each lane.

The DEV server listens on `http://localhost:5173` with a strict port; it
fails instead of moving to another port. Its `/api` and `/ws` proxies target
the configured backend, normally `http://localhost:8080`. Guarded QA uses
its separately specified `127.0.0.1:5174` endpoint.

Run:

```bash
npm ci
npm run dev
npm test
npm run lint
npm run build
npm run e2e -- --list
```

To build and serve the Admin locally against the test or production API, run
from the repository root:

```bash
./frontend-local.sh qa
./frontend-local.sh prod
```

The script installs dependencies, builds with the selected API URL, and serves
the bundle locally (Vite prints the URL, normally `http://localhost:4173`).
The test build displays the **TESTING Environment** banner; the production
build does not. Production mode connects to the live production API.

`npm run e2e -- --list` discovers browser tests without running them or needing
QA credentials. Actual browser tests require the isolated QA environment
settings described in the [E2E runbook](../docs/qa/platform-e2e-runbook.md).

The same-origin production Nginx deployment serves the SPA and proxies `/api/`
and `/ws`. Production configuration uses the public HTTPS API origin.

## Security and API contract

The client uses bearer tokens in `localStorage` under the current API
contract; an XSS flaw could expose the active token. Keep dependencies patched,
avoid unsafe HTML rendering, follow the deployment Content Security Policy,
and never log tokens. Switching to `HttpOnly` cookies requires coordinated
backend session and CSRF changes.

Admin account creation uses a single-use email activation link that expires
after 24 hours; the recipient chooses the password. The raw activation token is
in the URL fragment and is not sent to the web server in HTTP requests.

Player verification is an Admin-only manual review tracker. It stores review
outcomes and an append-only history, but does not collect identity documents,
call a verification provider, or restrict play, deposits, or withdrawals.
Perform identity checks through an approved external process and do not enter
document numbers or other sensitive identity data in this console. Support
accounts do not have access to the verification queue.

The checked-in backend [OpenAPI contract](../bingo-backend/openapi.json) is the
authoritative route reference. See the [backend guide](../bingo-backend/README.md)
for API and WebSocket details and the [guarded E2E runbook](../docs/qa/platform-e2e-runbook.md)
for real Chromium execution. Component tests alone are not browser E2E.

## Validation gates

| Stage | Admin checks |
| --- | --- |
| Local pre-commit | ESLint on staged Admin source files |
| Local pre-push | `npm ci`, ESLint, Vitest coverage suite, TypeScript build check, production Vite build, and Playwright test discovery for changed components |
| Pull request CI | Same Admin suite on Node `.node-version`; backend MySQL validation runs separately. Flutter PR validation runs Player localization generation, analyze, tests, and Android app bundle checks. |
| Production promotion | Required PR CI status checks must be enforced in GitHub branch protection. The deployment workflow repeats Admin `npm ci` and production build; it is not a replacement for PR CI. |
| Browser E2E | Manual `Admin Browser E2E` workflow in the protected `admin-e2e` GitHub Environment when the disposable test API and credentials are configured. |

The Admin route tree already lazy-loads each page. The production build still
has a large shared entry, so Vite now emits the shared React Router runtime as
a separately cacheable chunk. Keep route-level imports lazy; avoid splitting
shared UI or API state across routes unless build evidence shows a smaller
initial download without duplicated dependencies.

To enable the optional browser workflow, configure an `admin-e2e` GitHub
Environment restricted to `main`, with required reviewer approval. Set the
environment variable `ADMIN_E2E_ENABLED=true` and `ADMIN_E2E_API_BASE_URL` to
the HTTPS API origin of a disposable, seeded test environment (never
`api.bingo.bakaroo.com`). Set
`ADMIN_E2E_ADMIN_EMAIL` and `ADMIN_E2E_ADMIN_PASSWORD` as environment secrets
for an account that exists only in that environment. Do not reuse QA or
production identities. The workflow is manually dispatched from `main`,
builds Admin against that API, and runs a login/dashboard smoke test in
Chromium; it does not create data or deploy the app.

## Navigation and interaction conventions

Dashboard remains the standalone landing link. The other sidebar sections are
Game Operations, Players & Support, Finance, Payment Gateways, Notifications,
Reports & Analytics, and Administration. Visible destinations are filtered by
the signed-in staff member's effective permissions; navigation visibility is
not an authorization boundary, and backend route/service checks remain
authoritative. Route metadata assigns contextual pages a single navigation
owner and supplies its page title and breadcrumb parent. Search includes only
visible destinations and their business keywords; allowlisted query context
is preserved on the same route, while gateway filters are not copied between
gateway sections. English, Amharic, and Tigrinya navigation labels are
maintained.

| Context | Convention |
| --- | --- |
| Navigation and page names | Use the route's staff-facing entity name consistently in the sidebar, page heading, breadcrumb, and browser title. Keep entity distinctions such as room, session, ticket, claim, deposit, and transfer. |
| Create and edit | Use **Create [entity]** for new records, **Save changes** for edits, and **Cancel** to abandon unsubmitted form changes. |
| Record navigation | Use links for destinations and buttons for actions. Detail pages link back to their parent list; nested routes keep the parent active in the sidebar. |
| Search and results | Keep search and filters with their result list; keep pagination below the table. Preserve server pagination and export semantics. |
| List state | Keep non-sensitive filters, page, and page size in the URL and carry them into detail/editor links when a record route exists. Keep free-text searches (which may contain names, email addresses, or phone numbers) and the controls for modal-based queues in tab session storage; clear both on sign-out. URL state is enabled for sessions, players, support tickets, rooms, and player verification. Audit logs, claims, deposits, prize entitlements, admin users, wallet transfers, and session tickets retain their controls in tab session storage. |
| Dialogs | Use **Close** for read-only dialogs and **Cancel** for an unsubmitted decision. Name consequential actions and affected records in confirmation copy. |
| Action wording | Use explicit business verbs such as approve, reject, suspend, activate, reconcile, and settle. Never show success until the API confirms the action. |
| Access | Hide unavailable actions according to the existing effective permissions. Backend authorization remains authoritative; do not infer or introduce permissions from UI visibility. |
| Language | Add shared labels and page-specific copy to `adminUiTranslations.ts` and `adminUiTigrinya.ts`; preserve equivalent meaning in English, Amharic, and Tigrinya. |

Review and verification dialogs are intentional exceptions to page-based detail/edit flows where the existing workflow must keep queue context visible. Financial actions retain their precise business names and confirmation steps instead of generic save or submit labels. List filters should be represented in URL query parameters when a page already supports deep links; never put credentials, tokens, or other sensitive data in a URL.

## Local previews of deployed APIs

From the repository root, run `bash frontend-local.sh test` or
`bash frontend-local.sh prod`. Production mode performs real production actions.
Test preview uses **http://127.0.0.1:4273** and production preview uses
**http://127.0.0.1:4274**. Ports are fixed with `--strictPort`; an occupied port
causes startup to fail rather than changing the browser origin. These origins
are separate from the old shared port 4173, so old preview sessions are not reused.

Each invocation builds into its own temporary directory and deletes that directory
when it exits. Previewing one environment cannot overwrite another preview or the
normal deployment build in `dist`.

The browser sends `/api` and `/ws` requests to its own preview origin. The
loopback-only preview proxy forwards them to the selected HTTPS API, verifies TLS,
and removes the local Origin header upstream. No deployed CORS allowlist changes
are needed. The proxy permits only the two fixed Bingo API targets and is enabled
only by `preview-local.config.ts`; production builds and ordinary Vite previews
are unaffected. Do not change a running preview's upstream target or reuse its
port for a different environment. Sign in separately in each environment.
