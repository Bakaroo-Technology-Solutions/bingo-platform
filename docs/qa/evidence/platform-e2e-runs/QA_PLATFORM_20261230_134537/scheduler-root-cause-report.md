# Scheduler Root-Cause Report

## Finding

`QA-SCHED-AUDIT-001` was caused by multiple fail-open scheduling paths, not
only the live draw scheduler. The old `android-test` profile did not set the
global scheduling switches or the game-job controls. Main configuration
defaulted `app.jobs.enabled` and `spring.task.scheduling.enabled` to `true`;
`GameScheduledJobs` also used `matchIfMissing=true`, and its sub-operations
were not independently disabled. A separate payment matching recovery loop
defaulted to enabled as well. The old runtime's `drawScheduler=disabled`
diagnostic described only that draw setting and did not prove that the other
jobs were disabled.

## Exact original audit-delta attribution

The preserved source evidence is
`../QA_PLATFORM_20261230_123348/admin-qa/redacted-evidence/admin-audit-action-delta.json`.
Its 1,358-row interval is IDs `77342..78700` (one auto-increment gap explains
the 1,359 difference between maximum IDs and rows). A read-only query of those
rows confirmed the methods and times below:

| Action | Count | Source | Trigger / interpretation |
|---|---:|---|---|
| `ACTIVATE_DUE_POLICIES` | 419 | `GameDrawPolicyService.activateDuePolicies` | Old `GameScheduledJobs.runLiveDrawSweep`, 1-second poll. |
| `START_DUE_SCHEDULED_SESSIONS` | 419 | `BingoGameService.startDueScheduledSessions` | Same 1-second poll. |
| `RECORD_AUTOMATIC_CLAIM_SWEEP` | 424 | `ScheduledProcessHealthRegistry.recordAutomaticClaimSweep` | Separate 1-second automatic-claim sweep; the registry update itself is in-memory. |
| `START` | 86 | `PaymentGatewayProcessingRunStore.start` | Correlated to 86 `payment-gateway-matching-recovery` rows with `trigger_type=SCHEDULED`, all `SUCCEEDED`, with zero processed events, recoveries, or failures. The old poll interval was 5 seconds. |
| `RECORD_OVERDUE_WINS` | 1 | `ScheduledProcessHealthRegistry.recordOverdueWins` | In-memory report health snapshot; old backend log at the same time reports `overdueWins=0, stuckClosedSessions=0`. |
| `LOGIN`, `LOGOUT`, `RECORD_ATTEMPT`, `RECORD_NETWORK_FAILURE` | 9 | `AdminAuthService.login`, `AuthService.logout`, `AuthenticationAttemptBucketStore.recordAttempt`, `AuthenticationAttemptThrottleService.recordNetworkFailure` | Request/authentication activity, not scheduled work. The database audit rows do not preserve a process ID or sufficient actor data to attribute these individually. |

The remaining action counts sum to the original 1,358. Scheduled-operation
rows are directly attributed to source methods and, for the 86 `START` rows,
to scheduled gateway runs. Their timestamps are `17:41:56.904851Z` through
`17:49:05.213949Z`. The old QA backend PID `41432` (run
`QA_PLATFORM_20261230_123348`) started at `17:35:49.1413386Z`, and its startup
log records the same PID, profile, database, Flyway version, source commit and
artifact hash. This is strong run/process correlation. The audit schema does
not store an OS PID or DB connection ID, so no per-row OS-process attribution
is claimed.

The prior guarded scheduling attempt also recorded unchanged game/session,
ticket, draw, claim and wallet-transaction aggregate hashes. The 86 gateway
runs processed no events. These are point-in-time results, not permission to
run financial posting.

## Contributing causes

1. `GameScheduledJobs` was enabled when `app.jobs.enabled` was absent. Its
   1-second loop invoked policy activation, scheduled session starts and draw
   advancement together; the old profile had no independent feature flags.
2. Automatic claim processing used a separate scheduler and its own
   fail-open default. It could evaluate sessions, create claims and record
   failure/progress state.
3. `PaymentGatewayMatchingRecoveryJob` used its own
   `app.payment-gateway.matching-recovery-enabled` property with
   `matchIfMissing=true`; it was not covered by the old draw-only diagnostic.
   The exact 86 scheduled processing rows match the 5-second recovery cadence.
4. The audit aspect treated frequent `activate...`, `start...`, and `record...`
   method prefixes as mutations. This created audit noise for no-op policy
   and session polls and for in-memory health snapshots.
5. The 5-minute overdue-win poll also wrote an audit row for an in-memory
   health update, despite logging zero overdue/stuck counts.

## Remediation

- Added central scheduling activation requiring both global switches.
- Set both global switches and all 11 state-changing job controls explicitly
  false in `application-android-test.yml`; current runtime confirms every
  effective value is false and `unexpectedEnabledJobs` is empty.
- Added an android-test fail-closed guard. Missing per-job flags are treated
  as enabled for safety; contradictory global controls fail startup.
  Enabling a scheduled scenario requires an exact QA run authorization,
  exact allowlist, and verified isolated `bingo_qa_test` identity. Financial
  simulation, external notification delivery, and FCM remain prohibited.
- Added independent controls for game policy activation, session start,
  draws, claim sweeps, overdue reporting, payment matching/reconciliation/
  retention, reports, notification dispatch and game reminders.
- Changed policy/session audit capture to record actual transitions rather
  than every poll; excluded in-memory health-registry updates from mutation
  auditing.
- Kept non-QA scheduling defaults enabled and covered that behavior with a
  regression test.

## Attribution boundary

Source-method and scheduled-trigger attribution is established from audit
metadata and the processing-run table. The old backend's run identity, startup
logs, active lifetime and exact stop experiment strongly correlate that
activity with the old process. Because audit rows omit PID/connection identity,
the report does not state that each individual row is cryptographically
bound to PID `41432`. The safety finding is resolved by the independent
fail-closed runtime configuration and the stopped/started idle observations
in [scheduler-isolation-report.md](./scheduler-isolation-report.md).
