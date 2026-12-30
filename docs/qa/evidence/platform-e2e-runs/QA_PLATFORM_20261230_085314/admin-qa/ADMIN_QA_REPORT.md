# Admin QA Report

**Run:** `QA_PLATFORM_20261230_085314`  
**Attempt:** `admin-ui-01`  
**Execution date:** 2026-12-30  
**Target:** Local Admin `http://127.0.0.1:5174`; backend `http://127.0.0.1:8080`  
**Source:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`  
**Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`

## Result

**Overall: BLOCKED / PARTIAL — do not treat as Admin release acceptance.**

| Inventory scope | PASS | FAIL | BLOCKED | NOT_EXECUTED | Total |
|---|---:|---:|---:|---:|---:|
| Historical Admin UI cases | 1 | 0 | 31 | 1 | 33 |
| Current Admin preflight rows | 3 | 0 | 0 | 1 | 4 |
| Static inventory row | 1 | 0 | 0 | 0 | 1 |

These are inventory status counts, not a claim that 33 full workflows ran. Actual UI checks covered authentication/session behavior, selected password-form boundaries, a restricted route, responsive/accessibility spot checks, and 23 route targets. Most domain workflows were not fully exercised. `GAME-02` was blocked by the approved runner before the scenario started. No business-data writes, financial operations, provider calls, or database mutations were made.

The latest historical Admin report says “34 blocked Admin UI cases,” but its CSV has 33 UI IDs: 32 formerly BLOCKED and one NOT_EXECUTED. The number 34 appears to include two preflight rows, not 34 distinct UI cases. This attempt preserves the historical IDs and reports current status without inventing cases.

## Environment and safeguards

- Read shared QA instructions, Admin-specific instructions/runbook, relevant scenario/financial/approval policies and parent-run evidence before UI interaction.
- Fresh Admin preflight ran for the same parent run before interaction. Final Admin readiness was **READY** at `2026-12-30T14:03:52.9515835+00:00`.
- Backend identity matched parent run and current source: loopback `127.0.0.1:8080`, profile `android-test`, database `bingo_qa_test`, Flyway V172. Existing orchestrator-owned backend PID 27048 was not started, restarted, stopped, or modified.
- Guarded local Admin Vite preview used `127.0.0.1:5174`; the Admin listener was stopped after testing. No remote application or external service was used.
- Credentials were loaded from the approved ignored local file in-process. No credential values, tokens, or credential-bearing screenshots were recorded.
- Browser network evidence: 62 API responses (59 HTTP 200, 3 HTTP 400); zero external requests and zero blocked unauthorized mutations in the final guarded run. Login/logout requests were the only allowed auth mutations.
- No DB writes were performed. Preflight database checks were read-only. No application source or existing QA policy was changed.

## Execution evidence

### Authentication and account access

- Valid UI login completed (HTTP 200) and logout returned to the sign-in flow.
- Required sign-in fields were enforced. One synthetic invalid login returned 401 in the earlier attempt; subsequent synthetic retry was throttled with HTTP 429. Do not retry negative login attempts.
- Protected-route behavior, invalid/expired session redirect, and invalid-session cleanup were observed.
- Selected account was a STAFF identity with 24 effective permissions; this does not establish cross-role RBAC.
- Password form was inspected without submitting a password change. Empty/mismatched values disabled Save; lengths 8 and 72 passed the client-side boundary and 73 was rejected. A short value disabled Save but remained `aria-invalid=false` without error styling (finding `ADMIN-DEF-001`).
- No password-change request, account activation/deactivation, invitation, or role change occurred.

### Navigation, accessibility and responsive spot checks

- Tested 23 visible route targets: 19 by clicking navigation links and 4 by direct route fallback. Every target rendered a heading. Route rendering is not equivalent to exercising its business workflow.
- `/deposits` showed Access denied for this STAFF identity. Only `/api/v1/auth/me` responses were observed for that route; no deposit data request was made.
- Three sampled keyboard focus steps were visible and named; 0 of 7 visible buttons were unnamed in the sampled view. No horizontal overflow was observed at widths 1280, 768, or 390 px.
- English (`lang=en`) only. Amharic, Ethiopian/Gregorian calendar conversion, UTC/local timezone/AM-PM formatting, full keyboard coverage, dialog states, and accessibility contrast remain unverified.

### API/UI diagnostics

- Three generic console-error events were counted. Their full messages were not retained or classified; this is unresolved, not a confirmed application defect.
- The final runner result marks its last invalid-login assertion false because the response was throttled (429), not its expected exact status. The separately observed 401 rejection and invalid-session denial are documented above.
- No financial-value comparison against API payloads or read-only business-data query was conducted. No application-log correlation was performed.

## Coverage and blockers

See `ADMIN_TEST_CASES.csv` for every stable inventory ID and current status. Key blocked or unverified groups:

- **Games:** no room/session mutation. The approved session-scheduling runner refused its read-only grant assertion before UI scenario execution. No bypass or repair was attempted.
- **Financial operations:** no deposits, withdrawals, wallet/prize posting, settlement, ledger reconciliation, or financial export. The role was denied the deposits route; finance-role access was not available.
- **Payment Gateway:** no local provider simulator was available; no device enrollment, provider call/configuration, SMS/message ingestion, duplicate reprocessing or retry was performed.
- **Campaigns/rewards:** page rendering only; no eligibility, duplicate-prevention, activation, or wallet-grant workflow.
- **User/RBAC and player operations:** no user/role/invitation mutation, no alternate role account, and no player transaction/history detail workflow.
- **Reports, administration and settings:** route rendering only; no export, schedule, notification send/retry, scheduled job, audit search, settings save, localization or calendar preference change.
- **Fault injection, duplicate submissions, idempotency, and backend failure behavior** were not tested. These require explicit scenario approval and a safe local fixture/simulator.
- No read-only DB business snapshot/reconciliation was performed, so financial and operational data accuracy is unverified.

The separate Maven integration prerequisite reports a schema-version mismatch (V18) and remains an independent blocker. It did not prevent the safe Admin-only browser checks and was not repaired or bypassed.

## Defects

One low-severity validation/accessibility defect is recorded in `ADMIN_DEFECTS.md`. No confirmed financial, provider, or business-data defect was established.

## Evidence

- Case inventory: `ADMIN_TEST_CASES.csv`
- Defects: `ADMIN_DEFECTS.md`
- Specialist checkpoint: `checkpoint.json`
- Redacted screenshots: `redacted-evidence/admin-login-blank.png`; `redacted-evidence/admin-password-form-blank-redacted.png`
- Raw browser results and scripts (ignored/local): `test-results/qa-runs/QA_PLATFORM_20261230_085314/admin-qa/admin-ui-01/`
- Readiness reports: `../attempts/admin-ui-01/remediation-report.md`, `../attempts/admin-ui-01-ui-readiness/remediation-report.md`
- Runner refusal note: `test-results/qa-runs/QA_PLATFORM_20261230_085314/admin-qa/admin-ui-01/ADMIN_SESSION_RUNNER_BLOCKER.md`

The redacted password-form screenshot captures only the blank form state; it does not depict the short-password feedback state. The validation result JSON is the primary evidence for that finding. No screenshot with entered password values was captured.
