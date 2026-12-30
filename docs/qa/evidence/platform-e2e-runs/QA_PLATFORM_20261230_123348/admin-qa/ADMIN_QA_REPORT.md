# Admin QA Report

**Run:** `QA_PLATFORM_20261230_123348`

**Source commit:** `e58d792cdad724f8dc8723b3d6c58360ae14073d`

**Source fingerprint:** `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C`

**Scope:** Local Admin application only; safe read-only UI/API checks and guarded runner preflight.
**Module result:** **PARTIAL — substantial coverage blocked.** This is not a platform release decision.

## Summary

- Initial Admin preflight was blocked because port `5174` had no listener. The guarded Admin startup then bound only to loopback, and post-start preflight was `READY`; the existing backend was reused and not started, restarted, or modified. Admin was accessed only at `http://127.0.0.1:5174`, with backend `http://127.0.0.1:8080`, profile `android-test`, database `bingo_qa_test` V172.
- Local in-process Playwright loaded the approved ignored synthetic credential file; no credential or token was submitted through MCP or written to reviewable evidence. Login succeeded; one synthetic invalid login returned HTTP 401. Logout returned to login, and a protected route redirected after logout.
- Dashboard APIs returned HTTP 200. Player and report searches displayed no-match/empty states. Forty-nine Admin routes were directly checked; some showed Access denied for this identity. This did not verify every navigation click, every permission, or every page workflow.
- Password short-input validation exposed `aria-invalid`, associated helper text, and a disabled Save action; no password change was submitted. `ADMIN-DEF-001` passes this narrow UI retest.
- The guarded scheduling runner completed its read-only identity/grant check and before snapshot, then stopped at `ADMIN_NO_ACTIVE_ROOM_FIXTURE`. No game, financial, or other scenario fixture was created. `ADMIN-RUNNER-RAW-001` passes its narrow database-helper regression retest; the scheduling scenario remains blocked.
- **Environment safety discrepancy:** read-only audit aggregation found 1,358 new audit rows, including recurring scheduled-operation actions. The backend identity records the draw scheduler as disabled, but does not establish that every background job is disabled. Attribution is unresolved. No further state-changing scenarios were attempted after this observation.
- No Gateway enrollment invitation was created. The current Admin identity lacks gateway-route access, required enrollment prerequisites and a secure ignored-file handoff were not established, and same-run Gateway readiness is blocked.

## Test execution and coverage

The CSV records the 38 stable Admin scenario IDs carried forward from the existing 125-case matrix, plus four explicit defect/dependency retest records. Counts across the 42 execution records are **5 PASS, 36 BLOCKED, 1 NOT_EXECUTED**. PASS results are limited to the exact checks described below; they do not imply full workflow acceptance.

| Area | Actual result | Status boundary |
|---|---|---|
| Local readiness | Post-start Admin preflight READY; backend/source/schema identity matched the parent run. | PASS for the scoped preflight fields only; see scheduler discrepancy. |
| Authentication | Valid synthetic login succeeded (HTTP 200); one synthetic invalid pair was rejected (HTTP 401); required fields were enforced. Logout returned to login and `/players` redirected after logout. No `role=alert` was detected for invalid-login feedback. | Broad authentication, account restrictions, visible error feedback, and expiry remain BLOCKED/incomplete. No session-expiry test was run. |
| Navigation and RBAC | 49 direct route checks rendered a page heading or Access denied. Current identity was denied access to several finance/gateway routes. | No full role matrix; every visible navigation item was not clicked. |
| Dashboard | Metrics, analytics, game-operations and system-health API requests returned HTTP 200; dashboard heading rendered on a later check. | Displayed totals were not reconciled against API payloads and database values. |
| Player/report search | Synthetic no-match player search and report-catalog search produced empty states; associated local GET requests returned HTTP 200. The report search term appeared in its URL. | Details, filters, sorting, pagination, report execution/export, and full result accuracy were not verified. |
| Password validation | Short synthetic input had `aria-invalid=true`, associated helper text, and disabled Save. No password mutation request was submitted. | Narrow `ADMIN-DEF-001` retest PASS; no actual password change was attempted. |
| Game scheduling | Guarded runner stopped at active-room fixture validation with `ADMIN_NO_ACTIVE_ROOM_FIXTURE`; before snapshot showed zero rooms, sessions, tickets, draws, claims, and wallet transactions. | `GAME-02` BLOCKED; no fixture creation or UI scheduling occurred. |
| Financial and Gateway administration | Read-only route checks only; finance/gateway routes were Access denied for the current identity. | Posting, payout, settlement, invitation, provider calls, and reprocessing were not performed. |

## Environment and data-integrity observation

The guarded runner's before/after snapshots reported unchanged core game/session/ticket/draw/claim/wallet-transaction counts and hashes. However, the read-only audit check showed:

- Audit row count: **77,333 → 78,691** (**+1,358**); maximum ID: **77,341 → 78,700**.
- The delta included `ACTIVATE_DUE_POLICIES` (419), `START_DUE_SCHEDULED_SESSIONS` (419), and `RECORD_AUTOMATIC_CLAIM_SWEEP` (424), along with other audit actions.
- `GameScheduledJobs` is conditionally enabled by `app.jobs.enabled`, whose source default is `true` when the property is absent. This static fact does not prove the live effective setting. The runtime identity's `drawScheduler=disabled` flag is narrower than proof that all background jobs are disabled.

The Admin module did not create these rows and cannot attribute them to a particular process or actor. Treat them as unexplained background activity; do not infer that the full environment was write-free. Preserve the discrepancy and have the Backend/QA owner verify the effective runtime settings and audit the delta before any further state-changing test. Static source reviewed: `bingo-backend/src/main/java/com/bakaroo/bingo/backend/feature/game/service/GameScheduledJobs.java`; its `app.jobs.enabled` condition defaults to enabled when absent. The read-only aggregate is `redacted-evidence/admin-audit-action-delta.json`.

## Blockers and owner actions

1. **Background-job isolation (Backend/QA owner):** establish whether all scheduled jobs were expected to run in this parent run, identify the source of the audit delta, and provide same-run evidence that every relevant state-changing job is isolated/disabled before further stateful QA. Do not change runtime flags as part of this Admin module.
2. **Admin RBAC (Admin owner):** provide approved synthetic identities/permission assignments for gateway, finance, player, settings, and other restricted screens; keep credentials in approved ignored local storage.
3. **Scheduling fixture (Backend/QA owner):** provide an approved active synthetic room via a guarded workflow only after scheduler isolation is verified. Do not insert or edit rows directly.
4. **Gateway enrollment dependency (Gateway/Admin owners):** provide an enrollment-capable synthetic Admin identity, eligible active Telebirr receiving-account fixture, authorized SIM mode, Gateway runtime/API readiness, and a documented secure ignored-file handoff. Until then `GATEWAY-ENROLL-001` stays BLOCKED; no invitation/token was issued.
5. **Financial scenarios (Finance/QA owners):** separately authorize the exact non-production financial operation and provide approved fixtures/reconciliation gates. No financial posting or payout was attempted.
6. **Authentication/accessibility follow-up (Admin owner):** verify invalid-login user-visible feedback and session-expiry behavior using a safe local assertion; the role-alert locator miss is inconclusive, not a confirmed product defect.

## Evidence

Reviewable, redacted evidence:

- `admin-poststart-preflight-01/readiness.json`
- `redacted-evidence/admin-login-blank.png`
- `redacted-evidence/admin-password-form-blank.png` (account header masked; original retained only under ignored `test-results/`)
- `redacted-evidence/admin-audit-action-delta.json`

Ignored local evidence (contains raw runner/UI observations; do not publish or copy into reports):

- `test-results/qa-runs/QA_PLATFORM_20261230_123348/admin-qa/admin-ui-01/admin-ui-01-summary.json`
- `test-results/qa-runs/QA_PLATFORM_20261230_123348/admin-qa/admin-ui-02/admin-ui-02-summary.json`
- `test-results/qa-runs/QA_PLATFORM_20261230_123348/admin-qa/admin-readonly-filters/admin-readonly-filters-summary.json`
- `test-results/qa-runs/QA_PLATFORM_20261230_123348/admin-qa/admin-scheduling-01/checkpoint.json`
- `test-results/qa-runs/QA_PLATFORM_20261230_123348/admin-qa/admin-scheduling-01/QA_M06A5_20261230_124149_442-database-before.json`
- `../payment-gateway-qa/preflight-gateway-01/readiness.json`

No external network requests were observed in the local UI run. No financial transaction, enrollment token, provider call, direct database modification, or business fixture creation occurred. The invalid-login error-feedback assertion, session expiration, broad RBAC, financial totals, and full page workflows remain unverified.

After evidence capture, only the verified Admin Vite listener PID `32992` was stopped. Port `5174` had no remaining listener; backend PID `41432` remained present and was not stopped or modified.
