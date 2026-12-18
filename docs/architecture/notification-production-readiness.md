# Notification System Production Readiness Review

Review date: 2026-12-17  
Branch: `functional-review`  
Reviewed commit: `b3518aeacc793faae26a0e435e2262483edfcc4a`  
Scope: the notification-related working tree changes visible at review time. The tree contains extensive uncommitted changes; the SHA alone does not identify the implementation under review.

Environment: Windows; default `java` is Oracle JDK 25.0.2, the clean backend compile/test command used installed JDK 26 targeting Java 25; Maven 3.9.6; Node 22.22.0; npm 10.9.4; Flutter build metadata reports 3.47.7; MySQL 8 Windows service is running; Docker Engine and `adb` are unavailable. Ports 8025, 8080, and 5173 were not listening at review time.

## Release decision

**NO-GO for production.** Database-backed transaction, migration, authorization, retry, and scheduler behavior has not been exercised against an isolated MySQL instance. Firebase and Android device delivery are also unverified. The Admin test suite has eight timeouts, and full Playwright flows cannot run because the `bingo_qa` database and local backend are unavailable.

One confirmed migration defect was corrected during review: the new, uncommitted V88 draft referenced `game_sessions`, but the repository creates `bingo_sessions`. V88 now references `bingo_sessions`; V94 remains a forward correction for databases that recorded the earlier draft. V88 was absent from the reviewed commit (which ended at V87), so this is not an edit to a migration in that committed history. The migration still needs execution against an isolated MySQL database. If any separate database has recorded the earlier V88 checksum, preserve that history and reconcile it with a new forward migration.

The remaining observed failures are environment/setup blockers or timeouts in unrelated Admin tests; they still prevent a release recommendation.

## Current implementation inventory

The reviewed working tree includes central in-app notification storage and the transactional outbox, separate delivery rows and recipient read state, retry workers, localized template rendering, player preference and device-token APIs, Firebase push sending, authenticated user WebSocket hints, persistent game reminder scheduling, Admin history/template/rule/reminder views, and the Flutter Notification Center/preferences/push lifecycle integration.

Flyway migrations `V88` through `V97` add the notification schema and subsequent template, event-default, scheduler, device-session, and player-preference changes. Existing implementation notes and operator guidance are in:

- `player-notification-system.md`
- `player-notification-implementation.md`
- `game-notification-events.md`
- `wallet-notification-events.md`
- `notification-admin.md`
- `game-reminder-scheduler.md`
- `player-account-support-notifications.md`
- `../fcm-setup.md`

These migrations were inspected but not applied to a disposable MySQL database during this review.

## Test evidence

| Area | Result | Notes |
|---|---|---|
| Backend clean compile | Passed | Compiled 485 production and 129 test source files with JDK 26 targeting Java 25. |
| Backend full Maven tests | Blocked | 591 tests: 360 passed, 0 assertion failures, 231 errors. MySQL integration tests abort during initialization because `BINGO_MAVEN_MYSQL_URL` is unset. The targeted notification unit suites passed; `NotificationInboxIntegrationTest` had 5 database setup errors. |
| Admin tests | Needs rerun | Initial full run: 388 tests, 380 passed and 8 timed out at 20 seconds across AppShell, admin users, players, Player App Content, sessions, and wallet tests. All 8 timed-out cases passed when rerun serially. A second full run capped at two workers produced no final summary within roughly 12 minutes; no runner process remained at the end of the review. Notification page tests passed in the full suite and a focused run (2/2). |
| Admin lint | Passed | `npm run lint`. |
| Admin production build | Passed with warning | `npm run build`; Vite reports a 643 kB main chunk and recommends code splitting. |
| Focused Admin Playwright route test | Passed | `design-system-routes.spec.ts`, 1/1, using mocked APIs and no application data. Screenshot artifacts were produced. |
| Full Admin Playwright suite | Blocked | Stopped after tests reported missing `bingo_qa` (`ERROR 1049`) and failures against unavailable local application services. No production account or database was used. |
| Flutter analyze | Passed | `flutter analyze`: no issues. |
| Flutter unit/widget suite | Passed | `flutter test`: 418 passed, 5 skipped, 0 failed. |
| Flutter integration test | Not run | No `adb`/emulator or attached Android test device was available. |
| Android debug build | Passed | `flutter build apk --debug` produced `bingo-player/build/app/outputs/flutter-apk/app-debug.apk`. This validates compilation only; FCM delivery was not exercised. |
| MySQL migration/integration | Not run | Docker is stopped; local MySQL is running but passwordless root authentication is denied and no disposable DB credentials were supplied. V88's FK target was corrected by source inspection, but syntax and migration order remain unverified on MySQL. |
| FCM end-to-end | Not run | No Firebase project credentials or real QA device. Provider mock tests are part of backend/Flutter unit coverage. |
| Notification load test | Not run | No isolated database/service environment; tested synthetic recipient volumes: 0. |

## Security and reliability review

- Player REST handlers derive the player ID from the authenticated principal and scope notification reads/writes by recipient ownership.
- The private WebSocket notification subscription is authorized as a player subscription, uses the stable authenticated user identity, and revalidates token/session state. Private notifications are sent to Spring user destinations rather than public game topics.
- Notification content is persisted before delivery; WebSocket is a post-commit best-effort hint. Push and email run through separate delivery records and bounded worker execution.
- Template rendering uses catalogued variables and literal substitution. The repository scan found no Firebase service account JSON/private key or live Firebase API key in source configuration. Environment secret wiring is present in deployment scripts/workflows.
- Source review found no notification path publishing personalized payloads to public game topics and no use of raw HTML insertion in the Admin or Player Notification Center views. No confirmed IDOR or template code-execution flaw was found in the reviewed paths. Database-backed and multi-account authorization tests remain unverified without MySQL.
- No live balance, ledger, account, or production Firebase operations were performed.
- These are source-level observations, not substitutes for authorization, transaction rollback, migration, multi-instance, or provider integration tests.

## Performance and operational coverage

No 1k/10k/100k-recipient workload was run. Pagination/index behavior, Hikari pool impact, scheduler lag, deadlock recovery, delivery leases across multiple instances, live-draw latency, and resource consumption remain unmeasured. Scheduler/push health show `UNKNOWN` when telemetry is unavailable; Admin copy distinguishes provider acceptance from handset delivery and player reads.

## Required remediation before a GO decision

1. Provide a fresh disposable MySQL database and test-only credentials through `BINGO_MAVEN_MYSQL_URL`, `BINGO_MAVEN_MYSQL_USERNAME`, and `BINGO_MAVEN_MYSQL_PASSWORD`; rerun Flyway upgrade recovery, notification integration tests, and financial rollback/concurrency suites.
2. Fix or isolate the eight Admin test timeouts, then rerun the full Admin test suite, lint, and build.
3. Run the full Flutter test suite, notification integration test on an emulator/device, and Android debug build.
4. Run the Playwright suite against an isolated QA backend/database, including authorization and audited mutations.
5. Exercise FCM with a non-production Firebase project and test device; verify token refresh/revocation, TTL, retries, invalid-token removal, and sensitive lock-screen content.
6. Run representative bounded recipient-volume tests (1k, 10k, then 100k if resource limits permit) and measure notification lag, DB load, memory, and live-draw latency.
7. Apply V88–V97 and validate rollback/recovery on a disposable MySQL copy; rehearse production rollback without applying it to production.

Do not deploy or merge to release/main based on this review. No production deployment was attempted.

## Browser screenshots

The route smoke generated visual artifacts for the Admin Notification Center:

- [Overview](../../bingo-admin/test-results/design-system-routes-all-A-8253b-t-touching-application-data-chromium/notifications-overview.png)
- [History](../../bingo-admin/test-results/design-system-routes-all-A-8253b-t-touching-application-data-chromium/notifications-history.png)
- [Templates](../../bingo-admin/test-results/design-system-routes-all-A-8253b-t-touching-application-data-chromium/notifications-templates.png)
