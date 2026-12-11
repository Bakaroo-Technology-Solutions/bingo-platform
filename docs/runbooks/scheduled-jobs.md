# Backend scheduled game jobs

Recurring game maintenance runs in `bingo-backend` through Spring `@Scheduled` methods. The backend owns the game services, database transactions, and live WebSocket events used by these jobs. No separate batch service, Quartz scheduler, or Spring Batch runtime is required.

| Job | Default delay | Work |
|---|---:|---|
| Live draw sweep | 1 second | Starts due scheduled sessions, advances due draws, and submits eligible automatic win claims. |
| Overdue win report | 5 minutes | Logs counts of overdue unclaimed wins and stuck closed sessions. It does not change claims, wallets, or payouts. |

Intervals can be overridden with `APP_JOBS_LIVE_DRAW_SWEEP_DELAY` and `APP_JOBS_UNCLAIMED_WIN_REPORT_DELAY`, in milliseconds. Initial delays default to zero and can be changed with `APP_JOBS_LIVE_DRAW_SWEEP_INITIAL_DELAY` and `APP_JOBS_UNCLAIMED_WIN_REPORT_INITIAL_DELAY`. Set `APP_JOBS_ENABLED=false` to disable both jobs. Test and performance-test profiles disable them automatically.

The schedules run wherever the backend runs. Existing game service row locks and transaction rules protect state changes. The report is read-only. Only the production backend deployment disables the former `bingo-batch.service` before starting backend-local jobs. Existing batch metadata tables are left untouched; this migration does not drop database tables. No second service, token pair, or Admin job control is involved.

If a candidate fails without advancing Flyway, rollback stops it and restores the previous backend before restoring the former runner’s saved active/enabled state. Test deployments leave the production runner untouched.
