# Phase 6 Defect and Verification Matrix

Statuses describe evidence obtained through 2026-10-22. A PASS is limited to the scenario stated; it does not imply production readiness.

> This Phase 6 gap matrix is supplemented by [final-independent-qa-review.md](./final-independent-qa-review.md) and the current [release blockers](./release-blockers.md). A clean `mvn -q clean verify` from an isolated copy of the current backend source passed 88 tests (0 failures, 0 errors, 0 skips) and produced the package, including V6-to-V14 migration, activation, Mailpit, and OpenAPI checks. The prior isolated dump/restore rehearsal stopped at V13 and does not validate the new V14 migration.

| Gap | Scenario | Status | Evidence / remaining work | Rerun command |
|---|---|---|---|---|
| G1 | MySQL 8 V6-to-V14 Flyway upgrade | PASS | Isolated MySQL 8.0.36; the current upgrade regression test migrates through V14 and verifies checksum repair. | `cd bingo-backend; mvn -Dtest=FlywayUpgradeRecoveryIntegrationTest test` |
| G1 | V7 constraints and migration checksum validation/repair | PASS | V7 integration test passed; upgrade test verified checksum drift detection and repair. | `cd bingo-backend; mvn -Dtest=FlywayV7MigrationIntegrationTest,FlywayUpgradeRecoveryIntegrationTest test` |
| G1 | Backup restore / full rollback drill | PARTIAL | The earlier isolated dump/restore verified V13 plus 30 tables; V14 was added afterward and has not been included in a restore rehearsal. Production backup retention and recovery objectives remain operator-specific. | Repeat using the approved disposable recovery environment and verify V14, then retain restore and post-restore validation logs. |
| G1 | Complete backend verification suite | PASS | `mvn -q clean verify` from an isolated source copy passed 88 tests, 0 failures, 0 errors, 0 skips, and produced the executable JAR against isolated MySQL 8.0.36/Mailpit. The workspace JAR remains locked by an unrelated process; no process was stopped. | `cd bingo-backend; mvn clean verify` using isolated MySQL/Mailpit endpoints and an unlocked workspace or isolated source copy. |
| G2 | Authenticated real STOMP CONNECT | PASS | Real client receives `CONNECTED`; the bearer-token interceptor remains responsible for CONNECT authentication. | `cd bingo-backend; mvn -Dtest=AuthenticatedStompIntegrationTest test` |
| G2 | Live draw order, reconnect, and replay | PASS | The test receives draw 1, obtains missed draw 2 from replay while disconnected, and receives draw 3 after reconnect. The client converter uses the application ObjectMapper. | `cd bingo-backend; mvn -Dtest=AuthenticatedStompIntegrationTest test` |
| G2 | Invalid JWT cannot connect to the protected broker | PASS | The integration test verifies a malformed token cannot establish a STOMP session. | `cd bingo-backend; mvn -Dtest=AuthenticatedStompIntegrationTest test` |
| G5 | Admin unit/component/API suite | PASS | 73 tests passed, including the new activation-page cases. | `cd bingo-admin; npm test` |
| G5 | Admin lint and build | PASS | Lint and production build passed; main bundle 414.52 kB raw / 137.81 kB gzip. | `cd bingo-admin; npm run lint; npm run build` |
| G5 | Playwright test discovery | PASS | Five existing tests listed with non-secret placeholder environment variables. | Set non-secret placeholders for `BINGO_E2E_ADMIN_EMAIL`, `BINGO_E2E_ADMIN_PASSWORD`, and `BINGO_E2E_PRIMARY_PHONE`; then `cd bingo-admin; npx playwright test --list`. |
| G5 | Targeted sessions-management browser E2E | PASS (partial suite) | `sessions-admin.spec.ts` passed against the disposable loopback backend/admin services (1 passed, exit code 0); the test now reads paginated room results from `content`. The remaining four discovered tests are not yet run. | `cd bingo-admin; npm exec playwright test tests/e2e/sessions-admin.spec.ts` with isolated backend/admin URLs and synthetic credentials. |
| G6 | SMTP onboarding, activation expiry and single-use token | PASS | Isolated MySQL/Mailpit test confirmed the email contains an activation link but no password, activation sets the chosen password, replay is rejected, and login succeeds afterward. The 24-hour token expiry and atomic token lookup are covered by backend tests. | `cd bingo-backend; mvn -Dtest=AdminAccountMailpitIntegrationTest,AdminAuthServiceTest,AdminUserServiceTest test` |
| G7 | Player Flutter unit tests/analyzer | PASS | 20 tests passed; analyzer passed. | `cd bingo-player; flutter test; flutter analyze` |
| G7 | Android player E2E | PASS (partial journeys) | `setup` and `support` phases passed on `emulator-5554` against disposable backend/MySQL and synthetic accounts. Each run exited 0 and reported 5 passed/0 failed/0 skipped; only the selected journey executed, while four phase cases returned early. Setup created only synthetic pending deposit requests; no payment provider was used. Purchase/settlement/claim remain unverified. | `cd bingo-player; flutter test integration_test/local_e2e_test.dart -d emulator-5554` with isolated `API_BASE_URL`, `BINGO_E2E_PHASE`, credentials, run ID, and manifest path supplied via secure local defines. |
| G7 | iOS E2E | BLOCKED | No Xcode/iOS simulator on this Windows host. | On a supported macOS runner: `cd bingo-player && flutter test integration_test/local_e2e_test.dart -d <ios-simulator-id> --dart-define-from-file=e2e-secrets.json`. |
| G7 | Player web build | FAIL | Build command failed because the player app is not configured for web. | `cd bingo-player; flutter build web --dart-define=API_BASE_URL=https://api.example.invalid` |
| G8 | 1,000-player / 10-ticket-capacity load | BLOCKED | `k6` and a load script/environment are absent; no capacity or latency measurements were made. | After provisioning `k6`, an isolated load target, and a reviewed `bingo-backend/tests/load/bingo-platform.js` script: `k6 run --vus 1000 --duration 10m bingo-backend/tests/load/bingo-platform.js`. |
| G8 | Concurrent money-flow operations and invariants | BLOCKED | No safe load environment/harness; operations remain unmeasured under load. | Use the isolated load environment and reviewed script: `k6 run --vus 1000 --duration 10m bingo-backend/tests/load/bingo-platform.js`. |

## Findings requiring remediation before release

1. Validate the production backup/restore mechanism and recovery objectives; the isolated MySQL restore rehearsal passed.
2. Run the blocked browser, device, and load scenarios in isolated test infrastructure.
3. Keep the idempotency, STOMP, onboarding, and OpenAPI regression tests passing on the release candidate.

Production changes in the follow-up fix include database-level idempotency locking and a bearer-token-compatible WebSocket CSRF configuration. Regression coverage and the Phase 6 reports were updated.
