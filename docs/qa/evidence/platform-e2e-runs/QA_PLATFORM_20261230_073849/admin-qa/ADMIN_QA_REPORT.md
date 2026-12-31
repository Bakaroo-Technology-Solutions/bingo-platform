# Admin QA Report — `QA_PLATFORM_20261230_073849`

**Disposition: BLOCKED — no Admin browser session was started.**

## Executive summary

A fresh local-only preflight was run first, as required. Protected read-only MySQL credentials were imported by the repository DPAPI importer into that same PowerShell process; no credential values were printed or passed through MCP. The preflight verified the functional QA infrastructure, the loopback MySQL service, the read-only `bingo_qa_test` identity/grants and Flyway V172, and the notification-routing safeguards. It did **not** accept the current backend listener as a fully identified guarded runtime. It also found no Admin listener at `127.0.0.1:5174`.

The current listener on `127.0.0.1:8080` was PID 14368 (`java.exe`). The fresh guard returned `Backend runtime: BLOCKED`: it could not establish the listener's complete run-specific process, artifact, source, log, and database-health identity. The current backend source fingerprint was captured as `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C`; the checkout commit is `6be7dffd363ed872f4268292ca8292efe17bcc35`. The prior-run source commit is known to differ, even though its backend-source fingerprint was reported to match this checkout. That does not override the fresh guard. No attempt was made to stop, restart, replace, relabel, or bypass the existing backend.

Because backend identity was not accepted, the Admin UI was not opened, Admin was not started, no authentication was attempted, and no UI/API/database-dependent Admin scenario was executed. This is the required stop condition, not an application test failure. No credentials were submitted. No screenshots were captured. No current-run Admin artifact/build identity exists.

The full-platform preflight scope returned **FAIL** (the Maven integration schema also did not match its expected source version); the independent `FunctionalInfrastructure` scope was **READY**. Neither result authorizes bypassing the backend identity gate. No application login credentials were submitted. Financial actions, external provider calls, outbound notifications, invitation creation, destructive changes, and settlement/posting remain unexecuted and/or blocked by policy.

## Run and source identity

| Field | Current-run evidence |
|---|---|
| Run ID / branch | `QA_PLATFORM_20261230_073849` / `functional-review` |
| Git commit | `6be7dffd363ed872f4268292ca8292efe17bcc35` |
| Backend source fingerprint | `2E509856E4E03B8864D435C871D9A045B7B91BE073FC69846B457EB63F5A933C` |
| Worktree at start | Dirty. Existing modifications were in QA documentation/policy and `scripts/qa`; no application source was changed by this execution. |
| Admin artifact | Not built or started for this run; identity/hash unavailable. |
| Backend artifact | Not accepted by the fresh run-specific guard; artifact identity/hash unavailable to this run. |
| Requested Admin origin | `http://127.0.0.1:5174` only |
| Requested backend origin | `http://127.0.0.1:8080` only |
| Current-run startup | Backend: not started (existing PID preserved). Admin: not started. |
| Fresh preflight | FullPlatformAcceptance **FAIL**; FunctionalInfrastructure **READY**. |
| Credential handling | Protected read-only DB importer succeeded in-process. App credential configuration was detected by preflight, but no app credential was submitted. |
| Financial / notification guard | Preflight: financial posting approval remains BLOCKED; Android-test mail loopback-only and external/push delivery disabled. |

Preflight reports: [`../readiness.json`](../readiness.json) and [`../remediation-report.md`](../remediation-report.md). The preflight's raw outputs remain in the run root; no credentials or unredacted screenshots were copied into this specialist folder.

## Preflight decision and stop rationale

| Gate | Result | Meaning for this run |
|---|---|---|
| Functional infrastructure / local DB identity and Flyway | READY / PASS | The exact local functional schema was verified read-only at V172 with scoped read-only grants. This alone does not establish backend process identity. |
| Notification routing and android-test profile safeguards | PASS | Test mail is loopback-only and external/push delivery is disabled. |
| Backend listener identity | BLOCKED | The fresh guard did not accept the current listener's complete run-specific process/artifact/source/log/database-health proof. No guard was bypassed. |
| Admin listener | BLOCKED | No process was listening on port 5174. Admin startup requires successful backend verification and was therefore withheld. |
| Admin login | BLOCKED | Preflight explicitly withheld login because backend runtime and other required gates were not all established. |
| FullPlatformAcceptance | FAIL | The overall scope was not ready; it includes the backend/Admin blocks and a separate Maven schema-version mismatch. |
| Financial posting / external providers | BLOCKED | No separate financial posting approval or authorized local provider simulator was available. |

This execution did not follow redirects or contact a remote service. It did not use an unguarded Playwright suite. It did not start or stop any service, perform mutations, or use database writes.

## Static route discovery (not UI verification)

The checked-out `bingo-admin/src/routes/AppRouter.tsx` was inspected to map implemented routes before reporting coverage. Static source discovery is not evidence that pages rendered, that navigation controls work, or that API data is correct.

Route families found:

- Authentication/account: `/login`, `/activate-account`, `/reset-password`, `/profile`, `/change-password`.
- Dashboard and player operations: `/dashboard`, `/players`, `/players/:playerId`, `/player-verifications`, `/community`.
- Game: `/rooms`, `/sessions`, `/sessions/new`, `/sessions/:sessionId`, `/sessions/:sessionId/edit`, `/session-tickets`, `/claims`, `/claims/:claimId`, `/game-policy/draw`, `/game-policy/private-games`, `/game-policy/scheduled-start`.
- Finance: `/deposits`, `/deposits/:depositId`, `/wallet/withdrawals`, `/wallet/withdrawals/:withdrawalId`, `/finance/ledger`, `/finance/prize-credit-control`, `/wallet/deposit-policy`, `/wallet/transfer-policy`, `/wallet/transfers`, `/wallet/transfers/:transferId`, `/wallet/withdrawal-policy`.
- Payment Gateway and accounts: `/payment-gateways/overview`, `/payments`, `/unmatched`, `/exceptions`, `/reconciliation`, `/settings`, `/providers`, `/providers/:providerCode`, `/devices`, `/devices/new`, `/devices/:deviceIdentifier`, `/receiving-accounts`, `/receiving-accounts/new`, `/receiving-accounts/:accountId`.
- Rewards, users, and access: `/wallet/promotional-reward`, `/wallet/promotional-reward/new`, `/wallet/promotional-reward/grants`, `/admin-users`, `/admin-users/new`, `/admin-users/:userId`, `/staff-roles`, `/staff-role-access-requests`, `/staff-role-access-requests/:requestId`.
- Reporting, notifications, and operations: `/reports`, `/reports/history`, `/reports/saved`, `/reports/scheduled`, `/notifications`, `/notifications/history`, `/notifications/failed`, `/notifications/templates`, `/notifications/rules`, `/notifications/reminders`, `/notifications/settings`, `/notifications/broadcasts`, `/scheduled-processes`, `/audit-logs`, `/support/tickets`, `/support/tickets/:ticketId`.
- Player app administration: `/player-app`, `/player-app/:tab`, `/player-app/apk`.
- Redirect/compatibility routes include `/management`, `/wallet`, `/prize-entitlements`, legacy signup-reward paths, and legacy Telebirr paths. They were not navigated.

No separate Admin route for standalone refunds/reversals was identified in the checked-in domain inventory. Its absence is recorded as NOT_EXECUTED, not as a tested failure.

## Coverage and limitations

The CSV contains the test-level expected/actual/status/evidence record. It maps the requested 20 topic areas and additional implemented routes to scenarios. Apart from static source/preflight checks, actual Admin UI cases remain BLOCKED or NOT_EXECUTED; none is represented as a UI PASS.

**Unique current-run cases:** 38 (no retries/double-counted delegated tests). **Statuses:** 2 PASS, 1 FAIL (full-platform readiness gate), 34 BLOCKED, 1 NOT_EXECUTED. Evidence-level coverage: preflight/read-only environment checks only, static source route discovery only, and 34 UI cases requiring `REAL_UI_E2E` blocked before opening the app. No `REAL_UI_E2E` case passed or was executed. `ADMIN-REFUND-01` is a static implementation lookup and remains NOT_EXECUTED as a runtime scenario.

| Coverage family | Current-run status |
|---|---|
| Authentication, session expiry, account/password restrictions | BLOCKED — no local Admin session or accepted backend identity. |
| Dashboard, players, player details, wallet/transaction history, verification and community | BLOCKED — no UI/API interaction. |
| Rooms, sessions, tickets, lifecycle, game policy, claims and settlement configuration | BLOCKED — no UI/API interaction; no ticket purchase, draw, claim approval, or settlement attempted. |
| Deposit/withdrawal views, financial ledger, reconciliation, prize controls | BLOCKED — no UI/API interaction; posting/execution prohibited absent separate approval. |
| Gateway health, devices, providers, receiving accounts, exceptions and reprocessing | BLOCKED — no UI/API interaction; no provider/device calls. |
| Campaigns, rewards and referrals | BLOCKED — no UI/API interaction; no reward policy changes or grants. |
| Reports/export, notifications, scheduled processes/batch, audit | BLOCKED — no UI/API interaction; no exports, sends, or job execution. |
| Admin users, roles/RBAC, settings/policies | BLOCKED — no UI/API interaction; no role or policy mutations. |
| Localization, calendar, timezone, search, pagination, loading/errors, responsive/accessibility/navigation | BLOCKED — no browser available after gate; not inferred from source tests. |
| Negative values, backend failures, duplicate submission, authorization | BLOCKED — no safe connected UI session. No fault injection or unauthorized mutations performed. |

## Safety and evidence

- Existing backend PID 14368 was left untouched. Admin port 5174 remained unoccupied.
- No local UI navigation, application credentials, or app requests were sent. The read-only DB verifier credentials were used only in-process by the preflight importer/checks.
- The exact application build/artifact identity, route rendering, real API responses, logs, persisted UI effects, screenshots, and browser network behavior are unavailable for this run.
- `redacted-evidence/` contains no screenshots because no application page was opened. See its README.
- No application-source files, QA policy files, historical evidence, registries, or scenario matrices were modified.

## Recommendation

Do not interpret this run as Admin acceptance. Preserve the current backend process. Request an authorized normal-user guarded re-verification of PID 14368 using the exact process/profile/schema/source fingerprint and financial/notification safeguards. If the guard still rejects it, keep Admin UI coverage BLOCKED until an authorized backend startup is possible through `Start-AndroidTestBackend.ps1`; do not launch Admin against an unverified backend. Then rerun the blocked UI coverage under the same approved synthetic data and financial restrictions.
