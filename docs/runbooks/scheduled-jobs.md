# Backend scheduled game jobs

Recurring game maintenance runs in `bingo-backend` through Spring `@Scheduled` methods. The backend owns the game services, database transactions, and live WebSocket events used by these jobs. No separate batch service, Quartz scheduler, or Spring Batch runtime is required.

| Job | Default delay | Work |
|---|---:|---|
| Live draw sweep | 1 second | Starts due scheduled sessions, advances due draws, and submits eligible automatic win claims. |
| Overdue win report | 5 minutes | Logs counts of overdue unclaimed wins and stuck closed sessions. It does not change claims, wallets, or payouts. |

## Execution evidence and operational limits

Both jobs are Spring fixed-delay methods in `GameScheduledJobs`, enabled by `app.jobs.enabled` (default `true`). Fixed delay is measured after a prior invocation completes; initial delay defaults to zero. Each application instance can schedule its own invocation. The jobs do not persist run IDs, start/end timestamps, durations, outcomes, retries, missed-run markers, or configuration history. Their logs are not a queryable reporting source.

| Method | Execution path | Concurrency/error/retry evidence |
|---|---|---|
| `runLiveDrawSweep` | `BingoGameService.startDueScheduledSessions`, `GameLiveDrawService.advanceDueDraws`, `BingoGameService.submitAutomaticWinClaimsForSweep` | Database transactions/locks and operation idempotency protect underlying game changes. The method has no explicit retry loop or durable failure record. Exceptions are not caught in the method; Spring's scheduler handles/logs the failed invocation. A later fixed-delay run may revisit due work according to the business services' persisted state. |
| `reportOverdueUnclaimedWins` | `BingoGameService.countOverdueUnclaimedWinsForSweep` | Read-only counts are logged. No durable outcome/duration/retry record or historical snapshot exists. Exceptions are not caught in the method. |

No execution-history, failed-run, duration, or missed-run report can be produced from current tables. Current logs support operations investigation only; they do not satisfy an auditable history report. No scheduler instrumentation/schema change is included because durable retention, instance identity, operational ownership, and required alerting semantics are not defined in the approved catalog.

Intervals can be overridden with `APP_JOBS_LIVE_DRAW_SWEEP_DELAY` and `APP_JOBS_UNCLAIMED_WIN_REPORT_DELAY`, in milliseconds. Initial delays default to zero and can be changed with `APP_JOBS_LIVE_DRAW_SWEEP_INITIAL_DELAY` and `APP_JOBS_UNCLAIMED_WIN_REPORT_INITIAL_DELAY`. Set `APP_JOBS_ENABLED=false` to disable both jobs. Test and performance-test profiles disable them automatically.

The schedules run wherever the backend runs. Existing game service row locks and transaction rules protect state changes. The report is read-only. Only the production backend deployment disables the former `bingo-batch.service` before starting backend-local jobs. Existing batch metadata tables are left untouched; this migration does not drop database tables. No second service, token pair, or Admin job control is involved.

If a candidate fails without advancing Flyway, rollback stops it and restores the previous backend before restoring the former runner’s saved active/enabled state. Test deployments leave the production runner untouched.
