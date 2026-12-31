# Backend scheduled processes

The backend owns recurring work through Spring `@Scheduled`; it does not use
Spring Batch or a separate scheduler service. The current backend source has
13 scheduled methods: three game jobs, four notification jobs, two reporting
jobs, and four Payment Gateway jobs. The Admin Scheduled Processes view reports
the current JVM's last start/completion/success/failure, duration, processed
records, queue backlog, consecutive failures, enabled state, and estimated
next execution. These health observations are in memory and reset on backend
restart; durable queue and domain records remain the recovery source of truth.
Times are UTC instants formatted according to the administrator's
timezone/calendar preferences.

`ScheduledJobsConfiguration` registers Spring scheduling only when both
`app.jobs.enabled` and `spring.task.scheduling.enabled` are true. Both default
to enabled when absent in ordinary configuration. State-changing jobs also
have per-job controls. In the guarded `qa` `local-functional` lane, both global
switches and all state-changing job controls are explicitly disabled; the QA
safety guard rejects contradictory settings and requires an exact run
authorization, allowlist, and `bingo_qa_test` identity before any explicitly
authorized job can run. See the [guarded QA runbook](qa/platform-e2e-runbook.md). Do not
interpret a disabled draw scheduler alone as proof that all recurring
operations are disabled.

| Workload | Scheduled entry point and default interval | Enable controls | Effects and recovery |
|---|---|---|---|
| Policy activation, scheduled session start, and live draw | `GameScheduledJobs.runLiveDrawSweep`; fixed delay 1 s, initial delay 0 | `app.jobs.enabled`, `spring.task.scheduling.enabled`, plus `app.jobs.policy-activation-enabled`, `app.jobs.scheduled-session-start-enabled`, and `app.jobs.live-draw-enabled` | Activates due policies, starts due sessions, and advances due draws through their existing service transaction boundaries. Session locks/version checks and draw uniqueness protect concurrent instances. A failure is visible in scheduler health and retried on a later sweep. |
| Automatic win-claim sweep | `GameScheduledJobs.runAutomaticClaimSweep`; fixed delay 1 s, initial delay 1 s; dedicated `automaticClaimTaskScheduler` | Global controls plus `app.jobs.automatic-claim-sweep-enabled` | Evaluates eligible wins and creates missing claims. It does not approve claims, settle prizes, or credit wallets. The persisted claim/evaluation state supports retry and restart recovery; failures are reported through scheduler health. |
| Overdue-win report | `GameScheduledJobs.reportOverdueUnclaimedWins`; fixed delay 5 min, initial delay 0 | Global controls plus `app.jobs.unclaimed-win-report-enabled` | Read-only aggregation of overdue wins and stuck closed sessions. The health snapshot is volatile and recomputed on the next run. |
| Notification outbox event dispatch | `NotificationScheduledJobs.dispatchEvents`; fixed delay 1 s, initial delay 1 s | Global controls plus `app.notifications.scheduled-dispatch-enabled` | Claims committed outbox rows with database locking and leases, then creates durable recipient notifications/delivery work. Expired leases and retry state are recovered from MySQL. |
| Notification delivery dispatch | `NotificationScheduledJobs.dispatchDeliveries`; fixed delay 1 s, initial delay 1.5 s | Global controls plus `app.notifications.scheduled-dispatch-enabled`; external delivery has the separate `app.notifications.external-delivery-enabled` control | Processes durable delivery attempts with bounded workers, leases, and retries. FCM/provider contact is subject to its own provider and external-delivery configuration; the in-app record remains authoritative. |
| Game reminder scheduling | `GameReminderScheduledJobs.dispatch`; fixed delay 30 s, initial delay 15 s | Global controls plus `app.notifications.game-reminders-enabled` | Materializes and dispatches eligible reminders using persisted audience cursors, idempotency keys, and leases. It is separate from the live-draw sweep and notification outbox pollers. |
| Notification operational metrics | `NotificationOperationalMetrics.refresh`; fixed delay 15 s | Global scheduling controls | Read-only aggregate queries refresh in-memory Micrometer gauges; this method does not dispatch notifications. |
| Scheduled report execution and recovery | `ReportSchedulingJobs.dispatch`; fixed delay 5 s, initial delay 5 s | Global controls plus `app.reporting.schedules-enabled` | Claims due schedules and pending executions with database locks/`SKIP LOCKED`, then stores durable execution results. Stale runs and bounded retries are recovered by later polling. |
| Report artifact retention | `ReportSchedulingJobs.expireArtifacts`; fixed delay and initial delay 1 h | Global controls plus `app.reporting.schedules-enabled` | Marks expired artifacts and removes stored file content. This is a state-changing cleanup operation, separate from report execution. |
| Payment Gateway matching recovery | `PaymentGatewayMatchingRecoveryJob`; fixed delay and initial delay 5 s | Global controls plus `app.payment-gateway.matching-recovery-enabled` | Retries durable matching-outbox work after failures/restarts. A candidate match remains unverified evidence; this job does not approve deposits or post wallet credit. |
| Daily Payment Gateway reconciliation | `PaymentGatewayDailyReconciliationJob`; fixed delay 24 h, initial delay 30 s | Global controls plus `app.payment-gateway.financial-reconciliation-enabled` | Generates durable reconciliation reports keyed by business date and timezone. It is not provider settlement and does not itself post financial transactions. |
| Payment Gateway security-data retention | `PaymentGatewayRetentionJob`; fixed delay and initial delay 1 h | Global controls plus `app.payment-gateway.retention-enabled` | Removes expired nonce/rate-limit/invitation rows and clears expired payer-phone fingerprints from gateway/deposit evidence records. It does not alter wallet balances or ledger journals. |
| Payment Gateway operational metrics | `PaymentGatewayOperationalMetrics.refreshBacklog`; fixed delay 15 s | Global scheduling controls | Read-only backlog query refreshes an in-memory Micrometer gauge. |

Game-job intervals can be overridden through their corresponding `APP_JOBS_*`
environment variables. Fixed delays begin after the prior invocation completes,
and each backend instance runs its own scheduled invocation. Failures are
recorded in scheduler health and rethrown; later sweeps revisit due work from
persisted state. The former `bingo-batch.service` and its metadata are separate
deployment concerns; do not start a second game runner or alter batch tables
to enable these backend-owned jobs.

Two related workflows are deliberately not scheduled: historical closed-session
claim reconciliation is an Admin-only assess/explicit-process workflow, and
legacy pending prize-entitlement recovery requires an authorized Admin request.
Both preserve audit and transaction boundaries. Prize-credit approval remains
separately controlled; no scheduled job releases pending prizes.

Only report artifact retention is exposed as an Admin schedule control.
Game-session transitions, automatic claim creation, notification dispatch,
report generation, and Gateway recovery/retention are controlled by their
configuration and feature flags, not by an arbitrary Admin pause/run action.
Scheduled notification delivery may contact an external provider only when
that provider is explicitly configured and its separate delivery controls
allow it. The guarded QA `local-functional` lane forces external notification
delivery and FCM off and requires the local SMTP sink.
