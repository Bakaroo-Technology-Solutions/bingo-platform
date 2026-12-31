# Scheduler and Background-Work Inventory

## Scope and runtime identity

This inventory covers backend scheduled methods, scheduler beans, startup
runners, asynchronous dispatch, and event-triggered workers relevant to
`QA-SCHED-AUDIT-001`.

- Parent run: `QA_PLATFORM_20261230_134537`
- Source commit: `9b6a939371cb86697db9dcfa72d13dedd3471d6e`
- Source fingerprint: `E6E2954E446A63FDCD685913B6574B796802589AE935E27343B731EE6B32FEA7`
- Live backend: PID `32628`, profile `android-test`, database `bingo_qa_test`,
  Flyway `172`
- Effective settings: see [effective-runtime-job-settings.json](./effective-runtime-job-settings.json)

`ScheduledJobsConfiguration` is the central `@EnableScheduling` gate. It
requires both `app.jobs.enabled` and
`spring.task.scheduling.enabled`; main configuration defaults both to `true`
to preserve non-QA scheduling. The android-test profile explicitly sets both
to `false`. Its fail-closed guard requires agreement between them, rejects
enabled state-changing jobs without an exact run/allowlist/database match,
and keeps financial simulation and external delivery disabled.

At the old source commit, the android-test profile did not set the global
scheduling flags or the game-job controls. Absent an environment override,
the main defaults and `matchIfMissing=true` conditions enabled those jobs.
The old runtime recorded only `drawScheduler=disabled`; that label did not
represent the other loops. The old process did not emit a complete effective
job-settings document, so unrecorded environment overrides cannot be
reconstructed.

## State-changing scheduled operations

`Main default` below describes non-QA configuration. For the historical
android-test process, the profile omitted most of these controls; observed
method calls and database records establish which operations actually ran.
The current android-test values are the runtime values, not inferred defaults.

| Class and method | Trigger and control | Database/application data and audit effects | Financial posting / external contact |
|---|---|---|---|
| `GameScheduledJobs.runLiveDrawSweep` -> `GameDrawPolicyService.activateDuePolicies` | Fixed delay 1 s, initial 0. `app.jobs.live-draw-enabled` and `app.jobs.policy-activation-enabled`; main defaults `true`, android-test `false`. Also requires central scheduling. | Polls due policies; writes/audits only an actual policy transition after remediation. Historical no-op polls emitted `ACTIVATE_DUE_POLICIES`. | No wallet or ledger posting. No external provider; actual draws broadcast only to connected WebSocket clients. |
| `GameScheduledJobs.runLiveDrawSweep` -> `BingoGameService.startDueScheduledSessions` | Same 1 s sweep. `app.jobs.scheduled-session-start-enabled`; main default `true`, android-test `false`. | Starts eligible sessions, records the actual state transition, and may enqueue game-start notifications. No-op polls no longer create audit records. | No wallet/ledger posting. Local WebSocket and notification paths only; external notification delivery is disabled in android-test. |
| `GameScheduledJobs.runLiveDrawSweep` -> `GameLiveDrawService.advanceDueDraws` | Same 1 s sweep. `app.jobs.live-draw-enabled`; main default `true`, android-test `false`. | Writes due draw events and publishes game-draw events only when a draw is due. | No wallet/ledger posting. Publishes to connected game clients; no third-party provider call. |
| `GameScheduledJobs.runAutomaticClaimSweep` | Fixed delay 1 s, initial 1 s, `automaticClaimTaskScheduler`. `app.jobs.automatic-claim-sweep-enabled`; main default `true`, android-test `false`. | Evaluates eligible sessions; can create automatic win-claim records and update sweep/failure markers. The old audit action came from an in-memory health snapshot being classified as a mutation. The health snapshot is now excluded from mutation auditing. | Does not itself approve/credit a prize to a wallet or post a ledger journal. Prize credit remains a separate controlled approval flow. No external provider. |
| `GameScheduledJobs.reportOverdueUnclaimedWins` | Fixed delay 300 s, initial 0. `app.jobs.unclaimed-win-report-enabled`; main default `true`, android-test `false`. | Reads overdue/stuck counts and updates an in-memory health snapshot. Historical `RECORD_OVERDUE_WINS` was a health-registry action, not an application-data write. | No financial posting or external contact. |
| `ReportSchedulingJobs.dispatch` | Fixed delay 5 s, initial 5 s. `app.reporting.schedules-enabled`; main default `true`, android-test `false`. | Recovers/claims scheduled report runs and dispatches report execution; writes report-run state and report artifacts. | No financial posting or external provider. |
| `ReportSchedulingJobs.expireArtifacts` | Fixed delay and initial delay 3600 s. Same `app.reporting.schedules-enabled` control; android-test `false`. Also observes the persisted report-artifact cleanup control. | Expires report artifacts and updates report-run metadata when authorized by its control. | No financial posting or external provider. |
| `PaymentGatewayMatchingRecoveryJob.recoverPendingMatches` | Fixed delay and initial delay 5 s. `app.payment-gateway.matching-recovery-enabled`; main default `true`, android-test `false`. Current central scheduling gate also prevents scheduled execution. | Starts processing-run/lease records; may recover outbox entries, retry matching, and update match/verification/exception state. The old 86 `START` actions correspond to 86 scheduled matching runs; all succeeded with zero processed events. | The matching path does not directly create wallet credits or ledger postings. It consumes already-ingested local evidence and makes no outbound provider call. |
| `PaymentGatewayDailyReconciliationJob.generatePreviousBusinessDayReport` | Fixed delay 86400 s, initial 30 s. `app.payment-gateway.financial-reconciliation-enabled`; main default `true`, android-test `false`. | Reads provider evidence, gateway events, wallet and ledger aggregates; writes the daily report and findings. Scheduled execution does not post funds. | No financial posting and no external provider call. |
| `PaymentGatewayRetentionJob.pruneSecurityWindows` | Fixed delay and initial delay 3600 s. `app.payment-gateway.retention-enabled`; main default `true`, android-test `false`. | Deletes expired nonce/rate-window/invitation rows and clears expired payer fingerprints. Direct database cleanup; no `AuditLogService` call in the job. | No financial posting or external provider. |
| `NotificationScheduledJobs.dispatchEvents` | Fixed delay and initial delay 1 s. `app.notifications.scheduled-dispatch-enabled`; main default `true`, android-test `false`. Requires global scheduling. | Claims notification outbox rows and dispatches them through a bounded executor; may update event/attempt state. | No financial posting. Delivery may contact configured email/FCM providers; android-test disables external delivery and FCM and uses the unauthenticated loopback SMTP sink. |
| `NotificationScheduledJobs.dispatchDeliveries` | Fixed delay 1 s, initial 1.5 s. Same scheduled-dispatch control; android-test `false`. | Claims notification deliveries and runs retry-capable delivery workers; writes delivery state. | No financial posting. External delivery disabled; FCM disabled; email sink is `127.0.0.1:1025`, without SMTP auth or STARTTLS. |
| `GameReminderScheduledJobs.dispatch` | Fixed delay 30 s, initial 15 s. `app.notifications.game-reminders-enabled`; main default `true`, android-test `false`. | Materializes due reminders and dispatches them through its executor; may write notification state. | No financial posting. Any email/push delivery is separately blocked from external providers in android-test. |

### Scheduled read-only/diagnostic work

| Class and method | Trigger / control | Effect |
|---|---|---|
| `PaymentGatewayOperationalMetrics.refreshBacklog` | Fixed delay 15 s; central scheduling gate. | Reads matching-outbox count and updates an in-memory gauge. No business-data/audit write, financial posting, or provider call. |
| `NotificationOperationalMetrics.refresh` | Fixed delay 15 s; central scheduling gate. | Reads notification aggregates and executor metrics, updates in-memory gauges/health state only. No provider delivery. |
| `GameWebSocketConfig.webSocketHeartbeatScheduler` | STOMP broker heartbeat every 10 s, using its own `ThreadPoolTaskScheduler`. Not a business job and not controlled by the central `@EnableScheduling` gate. | Sends broker heartbeats to connected local clients; no application database or audit write, financial posting, or external provider call. |

The backend source search found no `ScheduledExecutorService` or raw
`new Thread()` job runner. The two scheduler configurations are
`AutomaticClaimSchedulerConfiguration` (created only when both global
scheduling flags are enabled) and the separate WebSocket heartbeat scheduler.

## Startup runners and event-driven work

| Trigger / class | Configuration and android-test state | Data, audit, financial and external effects |
|---|---|---|
| Startup: `TestRuntimeIdentityReporter` (`ApplicationRunner`) | Android-test profile; `app.qa.test-runtime-identity-reporting-enabled` defaults false. The guarded launcher enabled it for this run. | Validates profile/database/Flyway/source identity and logs credential-free job settings. Reads DB; does not mutate business data, post funds, or contact providers. |
| Startup: `AndroidTestFixtureBootstrapRunner` (`ApplicationRunner`) | Android-test profile; `app.qa.android-test-fixtures-bootstrap-enabled=false`. | If explicitly enabled, creates only validated synthetic player/Admin fixtures after exact local schema/grant/confirmation checks. It is disabled in this run; no fixture changes. |
| Startup: `QaAccountBootstrapRunner` (`ApplicationRunner`) | `qa` profile only; `app.qa.bootstrap.enabled` defaults false. | If enabled, creates initial accounts only in an empty `bingo_qa` database. Not active in `android-test`. |
| Startup: `LocalAdminBootstrapRunner` (`ApplicationRunner`) | `dev & !prod`; `app.dev.admin-bootstrap-enabled` defaults false. | If enabled, performs guarded initial Admin provisioning against `bingotest` and may send invitations. Not active in `android-test`. |
| Startup: `DevelopmentDataSeeder` (`CommandLineRunner`) | `dev & !prod`; `app.dev.seed-enabled` defaults false. | If enabled, creates/updates development identities and wallets. Not active in `android-test`. |
| Startup: `DeploymentAdminBootstrapRunner` (`ApplicationRunner`) | `prod` only; one-time bootstrap/recovery controls default false. | If immutable bootstrap evidence already exists, it reconciles Admin authorization on startup even when one-time controls are off; initial provisioning and invitation recovery have separate controls. May write authorization/invitation state. Not active in `android-test`. |
| Startup: `StaffRbacInitializationValidationRunner` (`ApplicationRunner`) | `prod` or `qa` only. | Validates staff authorization initialization; read-only. Not active in `android-test`. |
| Startup: `StartupLoggingListener` (`ApplicationReadyEvent`) | On application-ready event. | Logs profile and checks DB connection validity. Read-only; no external contact. |
| After-commit: `PaymentGatewayMatchingTrigger` | Accepted gateway event or submitted deposit event. Not a timer. | Synchronously processes local matching/outbox work or schedules a retry. No provider call and no direct wallet/ledger posting. |
| After-commit: game/session/draw and notification realtime listeners | Business transaction events. | Publish state/notification hints to connected clients; no independent polling or financial posting. |
| After-commit: `SupportTicketNotificationListener` | Support-ticket notification event. | Sends email only when the event contains an address; in android-test SMTP is loopback-only. Not a recurring worker. |
| Async: `AdminAccountNotificationService` | Activation/password-reset request methods annotated `@Async`. | Sends Admin email and persists delivery status. In android-test any mail sink is loopback-only; no scheduled invocation. |
| Async: `FirebasePushNotificationSender` | Conditional bean only when `app.notifications.fcm.enabled=true`; `CompletableFuture` executes provider send. Android-test sets it false. | Can contact FCM only when explicitly configured. Disabled in this run; no financial operation. |

No separate scheduled withdrawal processor was found. Deposit matching and
reconciliation are separately gated; positive wallet settlement/withdrawal
flows are not enabled by these jobs. Maven integration schema `V18` remains a
separate untouched lane from the functional database at `V172`.
