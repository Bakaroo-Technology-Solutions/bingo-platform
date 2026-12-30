# Performance QA Readiness Precheck

- **Parent run:** `QA_PLATFORM_20261230_085314`
- **Attempt:** `perf-readiness-20261230-01`
- **Scenario:** `PERF-PRE-01` — verify approved local disposable load target, harness readiness, and financial-invariant guard
- **Source commit:** `5aff9836d25baf86acba3db2dd2fdfa7f50aec5`
- **Source fingerprint:** `0954919803CD3A029043FA1B110AC5C4BE2E3BC25F84AFE1D07EE3F3D7F586D7`
- **Result:** **BLOCKED**
- **Evidence level:** `STATIC_LOCAL_READINESS`
- **Run date:** 2026-12-30

## Scope and safety

This was a bounded, read-only readiness check. No load was generated and no
load-runner scenario traffic was sent; no service was started or stopped; no
tool was installed; and no application, database, credential, fixture, or
financial setting was changed. The required
`scripts/qa/Test-LocalQAEnvironment.ps1` precheck was invoked first and
returned exit code 1. Its output was not used as authorization for load.

The parent `run-manifest.json` matches the requested run, commit, and
fingerprint. Its `checkpoint.json` identifies the parent's functional backend
as `android-test` on `127.0.0.1:8080` using `bingo_qa_test`; that functional
database is not an approved performance-test target and was not used.

## Readiness findings

| Gate | Result | Exact evidence |
|---|---|---|
| Approved separate local disposable load target | **BLOCKED / NOT EVIDENCED** | Parent `checkpoint.json` reports only `android-test` / `bingo_qa_test`. No run-scoped performance approval, disposable `bingo_perf_<run>` schema/server identity, target origin, restricted performance account, or performance-profile identity evidence exists in the parent evidence directory. `DISPOSABLE_TARGET_APPROVED`, `APPROVED_ORIGIN`, `API_BASE_URL`, `EXPECTED_DISPOSABLE_SCHEMA`, and `EXPECTED_DISPOSABLE_MYSQL_SERVER_UUID` were all absent (presence-only check; values not read or recorded). |
| Bounded harness | **PARTIAL; NOT RUN-READY** | Repository harness files exist: `scripts/performance/Invoke-PlayerBackendLoad.ps1`, `performance/player-backend/k6/game-load.js`, and `performance/player-backend/README.md`. The local `k6` command is unavailable. Required approval/resource/fixture configuration variables were absent, including VU/RPS/DB ceilings, pinned k6 version, fixture path, session, WebSocket target, and state. No run-scoped fixture or harness approval evidence exists. No harness command was executed. |
| Financial-invariant guard | **PARTIAL; NOT READY FOR THIS RUN** | The harness includes a financial-invariant counter and `performance/player-backend/mysql/reconcile-run.sql` contains read-only duplicate debit/credit and entitlement checks. The parent `financial-qa/checkpoint.json` says positive posting has no separate financial authorization, approved fixture, or authorized financial environment, and no immutable player-specific before/after balance or full transaction reconciliation was performed. No isolated disposable financial fixture or run-scoped reconciliation evidence exists. The SQL/harness components alone do not prove the required parent-run invariant guard. |
| Run-specific evidence directory | **BLOCKED / NONE FOUND** | Neither `docs/qa/evidence/platform-e2e-runs/QA_PLATFORM_20261230_085314/performance-qa/` nor `test-results/qa-runs/QA_PLATFORM_20261230_085314/performance-qa/` existed at precheck time. This attempt creates only redacted reviewable reports in the requested docs directory. |

`docs/qa/qa-blockers-and-approvals.md` records that capacity remains
unmeasured and requires a separate disposable load environment, reviewed
harness, monitoring, and financial invariants. The dated release readiness
decision reports the prior stages blocked before target access, with no
capacity claim. Those historical records are context, not approval for this
run.

## Scenario outcomes

| Scenario ID | Status | Outcome |
|---|---|---|
| `PERF-PRE-01` | **BLOCKED** | No proof of a separately approved local disposable target; required run configuration absent; `k6` unavailable; financial-invariant fixture/guard not ready for this parent run. |
| `PERF-LOAD-100` | **BLOCKED** | Not started; prerequisite gates above are unmet. |
| `PERF-LOAD-250` | **BLOCKED** | Not started; prerequisite gates above are unmet. |
| `PERF-LOAD-500` | **BLOCKED** | Not started; prerequisite gates above are unmet. |
| `PERF-LOAD-1000` | **BLOCKED** | Not started; prerequisite gates above are unmet. |

The scenario-matrix `PERF-01` is a separate Admin/Player form-responsiveness
comparison and is not represented as executed or passed by this load
readiness check.

## Decision and next action

**Stop at precheck. Do not use the parent's functional backend, `bingo_qa_test`,
or any shared environment as a fallback.** Resume only after the environment
owner provides independently verifiable approval and run-specific evidence for
the local disposable backend and database, exact loopback origin, restricted
account/schema/server identity, isolated synthetic fixtures, pinned k6,
explicit traffic/time/ramp/resource and abort limits, monitoring and cleanup,
and approved invariant verification. Positive financial workloads require
their separate financial authorization and trusted fixtures. Do not infer
capacity from this check; no load or capacity metric was measured.

## Repeatability

Repeat this read-only check for the same parent baseline using a new attempt
identifier. Verify approval and provisioned evidence by inspection only. Do
not invoke the load runner or contact the application until all mandatory
approvals and gates are documented. Do not expose environment-variable values,
tokens, fixture contents, or account identifiers in the report.
