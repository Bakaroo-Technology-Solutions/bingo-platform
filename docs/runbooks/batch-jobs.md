# Batch job ownership and cutover

## Inventory

| Workload | Former backend trigger | Schedule / timezone / enablement | Business effect and transaction / duplicate protection | Batch job |
|---|---|---|---|---|
| Live draw and due-session sweep | `GameLiveDrawScheduler.runScheduledDraws()` plus `ApplicationReadyEvent` recovery | Fixed delay `APP_GAME_DRAW_CHECK_INTERVAL` (default `PT1S`); instant/UTC; formerly gated by `app.game.draw-scheduler-enabled` (default `true`) | Starts due OPEN sessions and advances due draws. Session starts use the existing session-row lock and transaction; draws execute in a per-session transaction and preserve draw uniqueness/row locking. Backend AFTER_COMMIT events still reach STOMP clients because the Batch tasklet calls a narrowly scoped authenticated backend operation; event publication and WebSocket listeners stay together in `bingo-backend`. | `liveDrawSweepJob`, initially due immediately and then one second after completion. |
| Overdue unclaimed-win report | `UnclaimedWinSweepScheduler.reportOverdueUnclaimedWins()` | Fixed delay `game.unclaimed-win-sweep-delay-ms` (default `300000` ms); instant/UTC; no former enable flag | Read-only count/report of overdue unclaimed wins and stuck CLOSED sessions. Uses the existing read-only service transaction; no claims, expiry, refund, or payout are created. | `unclaimedWinReportJob`, initially due immediately and then 300 seconds after completion; the interval is configurable from Admin. |

No Quartz trigger, deployment cron trigger, `TaskScheduler` job, or scheduled executor invoking backend business work was found. The STOMP heartbeat `ThreadPoolTaskScheduler` in `GameWebSocketConfig` is framework-managed and remains in the backend. Request-driven Admin/email work is unchanged. Opt-in setup and test identity `ApplicationRunner`s are one-shot startup work, not recurring jobs.

Claim reminders remain disabled; claim expiry remains staff-only. Both jobs only invoke existing game services, so payout pause, session eligibility, ledger constraints, and domain locks remain authoritative. There are no scheduled financial postings.

## Local operation

1. Run `scripts/Initialize-BingoBatchLocalAuth.ps1` once to generate random `BINGO_BATCH_SERVICE_TOKEN` and `BINGO_BATCH_BACKEND_TOKEN` values in the current Windows user's environment. The values are not printed or stored in the repository. Both local launchers load them automatically when they are not already set in the process environment.
2. Start the backend with `scripts/Start-BingoBackendLocal.ps1`.
3. Start the batch service with `scripts/Start-BingoBatchLocal.ps1` for automatic session starts and live draws. The `dev` profile enables scheduling by default; use `-DisableScheduler` to opt out. Other profiles keep scheduling disabled unless `-EnableScheduler` is explicitly supplied. The service binds to `127.0.0.1:8092`, uses the local `bingo` schema for `dev`, and runs Flyway metadata migrations. Use `-Profile qa` only with the approved isolated QA database and restricted credentials.
4. The scheduler requires `BINGO_BATCH_BACKEND_TOKEN` so it can authenticate game operations to the backend. The initialization script configures a local-only token for both applications. Never copy production tokens into local configuration.
4. For QA, configure the batch datasource explicitly to the approved isolated QA schema and restricted QA credentials. Never point a destructive or integration check at `bingo` or a production database.

The profile-specific configuration follows the backend's profile names: `dev` uses the local `bingo` schema; `qa` requires separate QA runtime and Flyway credentials; `prod` requires the deployment MySQL variables and verified TLS; and `performance-test` requires its pre-provisioned performance database and disables Flyway and scheduling.

`BINGO_BATCH_SCHEDULER_ENABLED=true` only turns on the poller. Persisted per-job `enabled` settings still gate each schedule. A schedule or enabled-state update is stored in the shared MySQL schema; all replicas poll that row and use `SELECT ... FOR UPDATE` to claim its next logical window. Spring Batch metadata and schedule state are persisted in the same schema with the separate `bingo_batch_flyway_schema_history` table.

## Deployment configuration

The deployment workflow builds and deploys `bingo-batch` independently when its module or service configuration changes. It installs `bingo-batch.service`, binds management and health endpoints to loopback port `8092`, uses the environment's existing schema with `createDatabaseIfNotExist=false`, and waits for `/actuator/health`. The Batch process has no public listener. Batch and backend require the shared `BINGO_BATCH_SERVICE_TOKEN` and `BINGO_BATCH_BACKEND_TOKEN` GitHub secrets, each at least 32 characters; the former protects Admin-to-Batch management requests and the latter protects Batch-to-backend game operations.

Test deployment writes `BINGO_BATCH_SCHEDULER_ENABLED=true`, so due sessions and draws run automatically after the backend deploy step removes the former backend triggers. Production deployment deliberately writes `false`; after confirming the old backend triggers are stopped and validating the new Batch service, an operator must enable the poller in `/opt/bingo/batch.env` and restart `bingo-batch`. In both environments, the persisted `liveDrawSweepJob` enabled setting still gates runs and can be paused/resumed from Admin. The deployment workflow does not contact production unless its existing trusted-ref and manual-confirmation gates are satisfied; do not run it during local verification.

## Admin controls

| Job | Admin controls |
|---|---|
| `liveDrawSweepJob` | View history; pause/resume future runs; manual run; restart a failed/stopped execution. Schedule and timezone editing are disabled. |
| `unclaimedWinReportJob` | View history; pause/resume future runs; edit the fixed-delay interval from 10 to 86400 seconds (UTC); preview the next run; manual run; restart a failed/stopped execution. Timezone editing is disabled because fixed-delay schedules are timezone-independent. |

Support can view job status and history. Only Admin can change schedule state or launch/restart jobs. Manual execution and retries call the same backend operations and domain services. A paused schedule does not stop a run already in progress.

Schedule changes, enable/pause changes, manual launches, and restarts pass through the backend's existing Admin audit aspect. Audit entries include the Admin actor, action, job, request/execution identifiers, and before/after schedule values where applicable; the existing audit sanitizer excludes sensitive values.

## Cutover and recovery

1. Before deployment, stop the old backend process. Its draw trigger was enabled by default and the old unclaimed-win reporter had no enable switch, so setting only the draw flag is not a complete cutover.
2. Deploy/start the backend version with the scheduler classes removed. Production keeps the Batch poller disabled (`BINGO_BATCH_SCHEDULER_ENABLED=false`) during backend health and token checks.
3. Start `bingo-batch` and verify its health endpoint at `http://127.0.0.1:8092/actuator/health` and both registered job names. Test deployment enables the poller automatically; for production, enable it only after completing the health/token checks, then enable only the intended persisted job schedules.
4. Confirm the first `liveDrawSweepJob` completes and connected clients receive draw/state updates. Confirm the report job produces a completed read-only execution.
5. To roll back, first pause the Batch schedules and stop the Batch service. Only then may an older backend build be started; never run both old backend triggers and the Batch poller concurrently.

During handoff, the live draw job starts any still-eligible due sessions and advances draws on its next sweep. The draw method catches per-session failures and preserves its domain locks; inspect the job detail and backend logs for skipped failures. The unclaimed-win report is read-only and can be run manually after cutover to refresh its counts.

A job whose process dies while Spring Batch metadata still says `STARTED` is intentionally fail-closed by the per-job database lock and will not be auto-relaunched. Verify the process is stopped and inspect the execution and database before an operator marks the execution failed and removes its matching row from `bingo_batch_job_execution_lock`; then restart that failed execution from Admin. Never clear a lock while its execution may still be running.

## Release status and verification

The local module, Admin UI, and backend proxy can be built independently. A production rollout is not approved by this runbook alone: provision the Batch runtime/service, configure both service tokens and least-privilege database grants, validate the Flyway metadata schema against isolated QA MySQL, and perform the ordered cutover above before enabling production schedules.
