# Admin QA — Authenticated UI Smoke

- Run: `QA_PLATFORM_20261230_055416`
- Attempt: 2
- Status: **BLOCKED**
- Evidence level: `REAL_UI_E2E` not achieved; local login page only
- Execution: 2026-12-30 06:02 ET
- Branch / source: `functional-review` / `deb896b736d4d21de6654fc4933e5767a40291a6`
- Source fingerprint: `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`

## Result

The guarded local preflight and startup evidence verified the `android-test`
backend on `127.0.0.1:8080`, its `bingo_qa_test` database at Flyway V172, and
the authorized Admin login API. The Admin UI server was initially absent.
It was started with `Start-AdminAgainstIsolatedBackend.ps1`, bound only to
`127.0.0.1:5174`, and the Playwright MCP browser reached the local sign-in
page.

The MCP code sandbox does not expose local file access (`require` and
`process` are unavailable; dynamic import is unsupported). Therefore the
approved ignored `.env.qa` credentials could not be injected without putting
their values in a tool argument. No credential values were supplied to any
tool, and no UI login attempt was made. Authentication and dashboard behavior
remain untested.

The exact Admin Vite listener process started for this attempt was stopped;
port 5174 was verified no longer listening. Backend service was left running.
No application source or persistent business data was changed. No screenshot
was captured because the authenticated workflow was not reached.

## Evidence

- Existing guarded readiness: `../readiness.json`
- Existing startup/remediation evidence: `../remediation-report.md`
- Browser target reached: `http://127.0.0.1:5174/login`
- Admin dev server: exact started listener stopped; port 5174 clear
- Credentials: remained only in the approved ignored local configuration
- Business mutations: none

## Blocker / next action

**BLOCKED:** Playwright MCP cannot securely read the approved local credential
configuration, and filling credentials through a tool argument is prohibited.
Resume only when an approved secret-injection mechanism is available to the
Playwright MCP process; then repeat the authenticated smoke as a distinct
attempt. Do not use another environment or copy credentials into commands,
arguments, browser logs, screenshots, or reports.
