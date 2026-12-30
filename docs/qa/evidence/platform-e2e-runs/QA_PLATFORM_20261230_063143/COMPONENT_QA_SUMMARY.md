# Component QA Summary

- Run: `QA_PLATFORM_20261230_063143`
- Updated: 2026-12-30T11:54:07Z
- Source commit: `a86011a85523a2a59ba547b6cf0ac68dca4bb034`
- Application testing was restricted to the approved local origins and local emulators.
- Overall full-platform acceptance: **FAIL**

## Results

| Component | Status | Result |
|---|---|---|
| Functional infrastructure | **PASS** | Guarded readiness was READY: `android-test`, isolated `bingo_qa_test`, Flyway V172/checksum compatibility, loopback MySQL identity, required toolchain, and notification isolation. |
| Maven integration tests | **FAIL** | `bingo_qa_maven_test` is V18; the current guarded reward integration runner requires V172 (V52 was a historical contract). No migration, repair, reset, or test run against this schema was performed. |
| Backend | **PASS** | Guarded backend PID 14368 was verified on `127.0.0.1:8080` with the `android-test` profile and functional database health. Financial posting and schedulers remained disabled. |
| Admin | **PASS (limited auth smoke)** | Six of six checks passed: invalid credentials rejected, valid credentials accepted, dashboard rendered, session persisted after reload, logout returned to sign-in, and protected `/players` navigation redirected to sign-in. |
| Player | **BLOCKED** | 23 cases: 4 PASS, 12 BLOCKED, 7 NOT_EXECUTED, 0 FAIL. The unauthenticated sign-in UI rendered. The previously configured Player PIN was rejected and was not retried or changed. Emulator-to-backend reachability and the app's actual runtime API/WebSocket origins remain unverified. |
| Payment Gateway | **BLOCKED** | Three limited checks passed: localDebug package/UI verification and emulator-to-local-backend health (HTTP 200 / UP). Enrollment/authentication, SMS simulation, provider workflow, and financial acceptance remain blocked because no approved synthetic enrollment fixture or SMS simulator was available. |
| Website | **FAIL (local smoke passed)** | Local pages, responsive/navigation/keyboard smoke, `npm run check`, link validation, and build passed. Public-content review found availability wording inconsistent with unavailable store cards and account-deletion instructions without a published support contact. |
| Financial | **BLOCKED for posting acceptance** | No financial posting or settlement was attempted. Financial controls stayed disabled; no financial or database business-state mutation was made. These safeguards passed, but they do not establish financial workflow acceptance. |
| Full platform | **FAIL** | Maven schema mismatch, blocked Player authentication/runtime destination, missing Gateway enrollment fixture, Website content findings, and absent financial-posting approval prevent acceptance. |

## Readiness snapshot and later component evidence

The original [readiness report](./readiness.json) was generated at
2026-12-30 06:32:45 -05:00, before the Admin and Website local listeners were
started. Its Admin and Website `BLOCKED` results describe that pre-start
snapshot. The later component checks in this summary supersede only those
limited listener/UI checks; they do not change the overall full-platform
result, which remains **FAIL**.

## Component evidence

- [Admin authentication report](./admin-qa/ADMIN_AUTH_REPORT.md) and redacted logged-out screenshot.
- [Player Mobile QA report](./mobile-qa/MOBILE_QA_REPORT.md), test-case inventory, and redacted UI evidence.
- [Payment Gateway QA report](./gateway-qa/GATEWAY_QA_REPORT.md).
- [Website QA report](./website-qa/WEBSITE_QA_REPORT.md), content review, and local-only screenshots.

## Safety and limitations

- No database migration, Flyway repair, reset, account/PIN reset, credential-file edit, financial posting, or provider call occurred.
- Admin credentials were loaded in-process from an ignored local file; no credential or token values were logged, written to evidence, or passed through MCP arguments.
- Player authentication was not retried after the rejected PIN. Its current account remains unchanged.
- Gateway enrollment and SMS/provider flows were not attempted without approved synthetic fixtures and a local simulator.
- Website production approval remains blocked; this local smoke is not legal or release certification.
- No commit or push was made.
