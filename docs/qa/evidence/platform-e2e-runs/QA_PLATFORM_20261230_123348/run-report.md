# Consolidated QA Run Report

## Decision

**NO-GO.** The current local evidence is not sufficient for release or for
resuming state-changing QA. An unexplained audit delta containing recurring
scheduled-operation actions is the immediate safety stop. Authentication state
after an interrupted Player attempt is also unknown.

## Run identity

| Field | Value |
|---|---|
| Run | `QA_PLATFORM_20261230_123348` |
| Branch | `functional-review` |
| Source commit | `e58d792cdad724f8dc8723b3d6c58360ae14073d` |
| Full source fingerprint | `2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C` |
| Backend artifact SHA-256 | `C47E1D0A9CD4F0E9C1D22A00DFD7DD32760B972F52475D9186080BECCF297D69` |
| Final source identity recheck | PASS; same parent commit/fingerprint, zero tracked changes |
| Target boundary | Local loopback services and named local emulators only |
| Application source changes | None |
| Commit/push/deployment | None |

The early financial-specialist fingerprint discrepancy was superseded by the
later official source recheck. The temporary Player harness remains in an
ignored path and was not deleted.

## Inventory totals

The stable baseline has **125 unique planned cases**. The inventory contains
149 rows: those 125 baseline cases plus 24 supplemental gate/defect/retest
records. Supplemental rows are not included in planned-coverage calculations.

| Inventory group | PASS | FAIL | BLOCKED | NOT_EXECUTED | Total |
|---|---:|---:|---:|---:|---:|
| Baseline 125 | 37 | 1 | 84 | 3 | 125 |
| Supplemental | 14 | 0 | 10 | 0 | 24 |
| All inventory rows | 51 | 1 | 94 | 3 | 149 |

- Baseline executed pass rate: **97.37%** = 37 / (37 + 1).
- Baseline planned coverage: **30.40%** = (37 + 1) / 125.
- The pass rate mixes evidence levels and is **not** an end-to-end acceptance
  rate. Each row identifies whether evidence is UI, connected API, read-only,
  static, preflight, or incomplete.
- Specialist matrices contain 141 component case records: 49 PASS, 0
  row-level FAIL, 90 BLOCKED, and 2 NOT_EXECUTED. Records include retries and
  non-executed cases, so they are not a unique-scenario count. The canonical
  125-case inventory is the status source of truth; its one FAIL is the
  separately captured OpenAPI contract comparison.
- The three baseline NOT_EXECUTED cases are `GW-ADMIN-008`, `MOB-LOG-01`, and
  `PRE-001`.

## Current runtime

- The guarded Backend and FunctionalInfrastructure preflights verified the
  local `android-test` backend at `127.0.0.1:8080`, loopback MySQL, isolated
  `bingo_qa_test`, exact read-only verifier grants, and Flyway V172.
- Backend PID 41432 remained present after component work. The runtime
  identity is bound to the run source and recorded backend artifact.
- Admin `127.0.0.1:5174` and Website `127.0.0.1:4321` were started only on
  loopback for their bounded checks and stopped afterward.
- Player emulator `emulator-5554` showed package `com.bakaroo.bingo_app`,
  version `0.1.2+24`, debuggable. Current-source APK identity and actual REST
  and WebSocket destinations remain unverified. The interrupted
  `player-ui-03` attempt has no final result.
- Gateway emulator `emulator-5556` had the expected localDebug package and
  matching APK hash. Its UI showed a `10.0.2.2` diagnostic, but the app was
  unprovisioned and authenticated backend connectivity was not tested.
- The Maven integration lane is separate: `bingo_qa_maven_test` remains at
  V18 versus source V172. It was not migrated, reset, repaired, or tested.

## Component outcomes

| Component | Current evidence | Boundary |
|---|---|---|
| Admin | 5 PASS, 36 BLOCKED, 1 NOT_EXECUTED across 42 records. Synthetic login, one rejected login, logout/protected-route redirect, dashboard API responses, narrow password validation, and two narrow retests were observed. | No full role matrix, expiry, scheduling flow, financial workflow, or Gateway enrollment. |
| Player | 3 PASS, 24 BLOCKED, 1 NOT_EXECUTED across 28 cases. Passes are preflight/device/session-gate observations only. | Zero completed Player workflow passes. Auth/session after-state and runtime REST/WS destinations are unknown. |
| Payment Gateway | 3 PASS, 6 BLOCKED across 9 cases. Actual local app startup, package identity/hash, and permission state were observed. | Unprovisioned; no authenticated API, heartbeat, enrollment, SMS, or provider behavior. Formal preflight handoff remains blocked. |
| Backend | 9/9 bounded unauthenticated/health cases PASS. Health was 200; eight protected GETs returned 401 with the documented error shape. | No authenticated role, ownership, WebSocket, notification, idempotency, or concurrency flow. |
| Security | 7 bounded unauthenticated/static checks PASS; 7 blocked. | No authenticated RBAC or financial authorization acceptance. |
| Financial | Four read-only control/aggregate checks PASS. | No posting, settlement, candidate-SMS no-credit test, or full transaction-level reconciliation. |
| Website | 18 PASS, 1 BLOCKED among 19 stable Website cases. Pinned checks, build, and seven local HTML routes succeeded. | Low-severity heading defect `WEB-DEF-06`; public/store/legal approvals remain blocked. |
| Performance | Five scenarios BLOCKED; no workload issued. | No approved disposable load stack, thresholds, or complete invariant guard. |
| Release/Operations | NO-GO from read-only review. | CI completion, signed release provenance, protections, device, restore/RTO/RPO/SLO, and owner approvals remain unverified. |

## Safety stop and data integrity

The Admin read-only audit aggregation observed 77,333 -> 78,691 rows
(+1,358), including `ACTIVATE_DUE_POLICIES` (419),
`START_DUE_SCHEDULED_SESSIONS` (419), and
`RECORD_AUTOMATIC_CLAIM_SWEEP` (424). Attribution is unresolved. A static
source check found `GameScheduledJobs` defaults to enabled when
`app.jobs.enabled` is absent; the runtime's `drawScheduler=disabled` label does
not prove all state-changing background loops are disabled. No component
established which process or actor produced the delta.

No stateful scenario should resume until the Backend/QA owner explains the
delta, verifies effective settings for all relevant job loops, and establishes
a safe, run-attributed audit boundary. Do not infer the Player harness caused
or did not cause these rows.

The financial precheck was read-only and aggregate-only. It observed zero
unbalanced journals, orphan journal lines, negative wallet balances, and
wallet-to-ledger mismatch count at the point-in-time check. These observations
do not prove transaction-level reconciliation or behavior under posting,
retry, concurrency, provider evidence, or recovery.

## API contract comparison

The preserved live OpenAPI capture returned HTTP 200 and compares as `DRIFT`
against the checked-in snapshot. The comparison records 44 added paths, 6
changed operations, 76 schema-detail entries, and a changed `servers` section;
global security did not change. One material schema difference is the newly
required `claimWindowSeconds`. These counts are change records, not a claim
that every change is breaking. The checked-in snapshot and contract-equality
assertion were not changed or regenerated.

## Defects and release blockers

- Confirmed open defects: `SBQA-API-20261230-001` (Medium, OpenAPI drift) and
  `WEB-DEF-06` (Low, Download heading skips H2).
- `ADMIN-DEF-001` and `ADMIN-RUNNER-RAW-001` passed their narrow current-run
  retests. `ADMIN-UI-RUNNER-02` remains only partially remediated; runtime
  confirmation is pending.
- The independent Maven V18/V172 mismatch, authenticated authorization,
  Player runtime/session uncertainty, Gateway evidence/enrollment, financial
  approvals, performance prerequisites, public-content approvals, and
  production release gates remain open.
- Exact owners and actions are in [blocker-register.md](./blocker-register.md)
  and [next-actions.md](./next-actions.md).

## Evidence index

- Stable cases and current status: [test-case-inventory.csv](./test-case-inventory.csv)
- Machine-readable readiness: [readiness.json](./readiness.json)
- Resume checkpoint: [checkpoint.json](./checkpoint.json)
- Defects: [defect-register.md](./defect-register.md)
- Blockers and ownership: [blocker-register.md](./blocker-register.md)
- Backend identity and post-start readiness: `backend-identity.json` and
  `attempts/Backend-poststart-01/readiness.json`
- Audit delta: `admin-qa/redacted-evidence/admin-audit-action-delta.json`
- Live API and drift: `api-qa/openapi-live.json` and
  `api-qa/openapi-drift-openapi-20261230_123811_187.json`
- Source recheck: `attempts/Orchestrator-final-baseline-recheck-01/source-baseline-recheck.json`

Raw credential, token, player/account, financial-row, and unredacted runtime
evidence is not copied into this report.
