# Backend scheduled game jobs

Recurring game maintenance runs in `bingo-backend` through three Spring
`@Scheduled` methods in `GameScheduledJobs`. The backend owns the game
services, database transactions, and live WebSocket events used by these jobs.
Automatic claim evaluation has its own scheduler so it does not extend the
live-draw sweep. No separate batch service, Quartz scheduler, or Spring Batch
runtime is required.

| Job | Default interval | Work |
|---|---|---|
| Live draw and lifecycle sweep | 1-second fixed delay; initial delay 0 | Activates due draw policies, starts due scheduled sessions, and advances due draws. Each operation has its own feature flag. |
| Automatic win-claim sweep | 1-second fixed delay; initial delay 1 second | Evaluates eligible wins and creates missing claims on the dedicated `automaticClaimTaskScheduler`. It does not approve claims, settle prizes, or credit wallets. |
| Overdue win report | 5-minute fixed delay; initial delay 0 | Reads and reports counts of overdue unclaimed wins and stuck closed sessions. It does not change claims, wallets, or payouts. |

## Execution evidence and operational limits

All three methods require the global scheduling configuration
`app.jobs.enabled=true` and `spring.task.scheduling.enabled=true`. Both
properties default to `true` when absent in ordinary configuration. The
live-draw sweep uses `app.jobs.live-draw-enabled`,
`app.jobs.scheduled-session-start-enabled`, and
`app.jobs.policy-activation-enabled`; the automatic claim sweep uses
`app.jobs.automatic-claim-sweep-enabled`; the read-only report uses
`app.jobs.unclaimed-win-report-enabled`. These feature flags also default to
enabled when absent. In `android-test`, both global controls and every
state-changing game flag are explicitly false. The
`AndroidTestScheduledJobSafetyGuard` fails startup for contradictory or
unexpectedly enabled state-changing jobs; only a separately authorized,
run-scoped isolated scheduler scenario can enable an exact allowlist. See the
[guarded QA runbook](../qa/platform-e2e-runbook.md).

Fixed delay is measured after a prior invocation completes. Each application
instance can schedule its own invocation. The scheduled-process health registry
records in-memory start/completion/failure and operation counts, but it resets
on backend restart; it is not durable execution history.

| Method | Execution path | Concurrency/error/retry evidence |
|---|---|---|
| `runLiveDrawSweep` | `GameDrawPolicyService.activateDuePolicies`, `BingoGameService.startDueScheduledSessions`, and `GameLiveDrawService.advanceDueDraws`, each gated by its corresponding feature flag | Existing service transactions, session locks/version checks, and draw uniqueness protect state changes. A failure is recorded in the health registry and rethrown; a later fixed-delay run revisits due work from persisted state. |
| `runAutomaticClaimSweep` | `BingoGameService.processAutomaticWinClaimsForSweep` on `automaticClaimTaskScheduler` | Claim processing has its own bounded evaluation/recovery path. Its health result records evaluated sessions/tickets, created claims, and failed evaluations. It creates claims only; approval and any wallet credit remain separately controlled. |
| `reportOverdueUnclaimedWins` | `BingoGameService.countOverdueUnclaimedWinsForSweep` | Read-only counts are recorded in the volatile health snapshot and logged. No historical report table is created by this method. |

Intervals can be overridden with the matching `APP_JOBS_*` environment
variables, in milliseconds. The source property names and defaults are
maintained with `GameScheduledJobs`; do not infer that the claim sweep is part
of the live-draw interval. The schedules run wherever the backend runs. The
former `bingo-batch.service` and any legacy batch metadata are separate
deployment concerns; do not start a second game runner or alter batch tables
to enable these backend-owned jobs.

The current scheduled-process inventory, including notification, reporting,
and Payment Gateway tasks, is maintained in
[docs/scheduled-processes.md](../scheduled-processes.md).
