# Sunset Bingo Final Functional Testing

**Generated:** 2026-12-26  
**Branch:** `functional-review`  
**HEAD:** `785f6f21ef931e297684e869d391d2f80d36e3fc`  
**Overall:** **NO-GO**

Tests ran against the current worktree, which contained numerous pre-existing
uncommitted and untracked changes; this is not commit-only evidence. No
production service, financial account, or release signing key was used. The
backend integration suite used a disposable, restricted MySQL instance that
was removed after the run.

## Component verdicts

| Component | Result | Evidence |
|---|---|---|
| `bingo-admin` | **NO-GO** | Vitest, lint, and build passed; full browser suite failed, and the isolated gateway browser suite had an unresolved route-denial assertion. |
| `bingo-backend` | **NO-GO** | Full `mvn verify` ran 876 tests but exited 1 with 254 errors. |
| `bingo-player` | **PARTIAL / NO-GO for integrated acceptance** | Analysis, all 468 Flutter tests, and one mocked device journey passed. Real API and financial journeys were not run. |
| `bingo-payment-gateway` | **PARTIAL / NO-GO for payment acceptance** | 252 Kotlin unit tests and six QA instrumentation tests passed. SMS-to-wallet acceptance and real provider verification were not run. |
| `bingo-website` | **GO for local site validation only** | Checks, link validation, static build, and local browser smoke passed. This is not a production release approval. |

No component is approved for production by this test run. The connected
business lifecycle was not demonstrated, so the overall verdict remains
**NO-GO**.

## Environment and isolation

- Windows; Maven 3.9.6, Flutter 3.47.7, Android SDK 36.0.0.
- Backend: ephemeral `mysql:8.0.36`, loopback port `3313`, schema
  `bingo_qa_maven_test`, dedicated schema-scoped runner. The disposable
  container was removed after testing.
- Admin Playwright server: `127.0.0.1:5174`; its configured API target was
  deliberately unreachable at `127.0.0.1:1`. Required QA identities and
  backend settings were unavailable.
- Player mocked device test: Android emulator `emulator-5560` (Android 17).
- Gateway QA instrumentation: `emulator-5558` (Pixel 10 Pro AVD, Android 17),
  using the QA flavor and an unprovisioned device.
- Website preview: `127.0.0.1:4174`; tests ran with temporary Node.js 22.24.0
  because the installed Node.js 22.22.0 is below Astro's supported minimum.

## Test results

| Suite / command | Result | Counts / notes |
|---|---|---|
| Backend `mvn -B -ntp verify` | **FAIL**, exit 1 | 876 run; 622 passed; 254 errors; 0 assertion failures; 0 skipped. |
| Admin `npm test -- --reporter=dot` | **PASS**, exit 0 | 75 files; 508 tests passed. |
| Admin `npm run lint` | **PASS**, exit 0 | ESLint completed. |
| Admin `npm run build` | **PASS**, exit 0 | `tsc -b` and Vite production build completed; Vite reported a chunk above 500 kB. |
| Admin `npm run e2e` | **FAIL**, exit 1 | 76 total: 11 passed, 52 failed, 9 skipped, 4 did not run. The suite lacked QA credentials and a reachable API; logs included refused API calls and failed local QA database reads. |
| Admin `npm run e2e:payment-gateway` | **FAIL**, exit 1 | 6 tests: 5 passed, 1 failed. The support-only direct-route test did not find its expected “Access denied” heading. This does not establish whether the authorization behavior or only the expected UI selector is wrong; verify before release. |
| Player `flutter analyze --no-pub` | **PASS**, exit 0 | No issues found, including after the integration-test fixture update. |
| Player `flutter test --no-pub --dart-define=STORE_SCREENSHOT_DIR=<temporary directory>` | **PASS**, exit 0 | 468 passed, 0 failed, 0 skipped. |
| Player `flutter test integration_test/action_mock_smoke_test.dart -d emulator-5560` | **PASS**, exit 0 on final run | 1 mocked device test passed. The test fixture was corrected to provide an authenticated synthetic player, local mutation storage, payment instructions, and a receiving account. No product source changed. |
| Gateway four flavor unit tasks with `--rerun-tasks` | **PASS**, exit 0 | Local, dev, QA, and prod debug variants: 63 each; 252 passed total, 0 failed, 0 skipped. |
| Gateway `:app:connectedQaDebugAndroidTest` | **PASS**, exit 0 | 6 instrumentation tests passed on the unprovisioned emulator. This is UI/device instrumentation, not SMS-to-wallet acceptance. |
| Website `npm run check` | **PASS**, exit 0 | 18 files; 0 errors, 0 warnings, 0 hints. |
| Website `npm run validate:links` | **PASS**, exit 0 | Public links valid or intentionally unavailable. |
| Website `npm run build` | **PASS**, exit 0 | Static site generated; 7 pages built. |
| Website local browser smoke | **PASS** | Rendered `/`, `/download/`, `/help/`, `/terms/`, `/privacy/`, `/responsible-play/`, and `/account-deletion/`. Home and account-deletion pages rendered at a 390×844 mobile viewport without visible horizontal overflow in the captured layout. |

### Previously skipped Flutter tests

The five tests in `bingo-player/test/store_screenshots_test.dart` are
intentional visual-capture tests gated by `STORE_SCREENSHOT_DIR`; they require
an output directory. With a temporary directory, all five executed and
passed in the 468-test run. The generated images were removed afterward. They
remain applicable and do not need to be removed or permanently unskipped.

## Failures, corrections, and severity

1. **High — backend verification is not green.** During migration/recovery
   integration tests, the shared disposable schema was cleaned or left at an
   earlier migration state while cached application contexts continued to run
   scheduled SQL. Errors included missing `notification_events` and
   `payment_gateway_matching_outbox` tables, an unknown
   `processing_claim_count` column, and Flyway checksum mismatches for
   versions V116–V142. The test suite needs stronger migration-test isolation
   and schema restoration before backend acceptance can pass. These results
   do not by themselves confirm a production financial defect.
2. **High — unresolved Admin authorization browser assertion.** A mocked
   support-only user navigating directly to gateway routes did not produce the
   expected denial heading. The test must distinguish a selector/content
   mismatch from a permission regression; do not waive this result without
   verification.
3. **High — connected application lifecycle not verified.** The Admin E2E
   suite could not reach an approved isolated API/QA environment, and required
   credentials were absent. The full deposit, game, claim, prize credit,
   withdrawal, ledger reconciliation, and notification lifecycle was not run.
4. **Medium — gateway/provider acceptance remains incomplete.** No synthetic
   SMS-to-wallet flow against an isolated backend, independent trusted
   verification service, offline recovery, physical company handset, or
   authorized signed production APK was tested. Do not treat instrumentation
   or unit tests as payment acceptance.
5. **Corrected test-only setup issues.** The MySQL test grant guard now
   normalizes MySQL's escaped underscores in `SHOW GRANTS`; the full backend
   run passed that guard and reached migrations. The Player device test fixture
   now supplies its required auth and deposit context and passes. Neither
   change alters production application behavior.
6. **Environment workaround.** Astro rejects the installed Node.js 22.22.0;
   the website checks passed using temporary Node.js 22.24.0 without changing
   dependency manifests.

## Blocked acceptance gaps

- No full connected business lifecycle on a single isolated Admin, Backend,
  MySQL, Player, Gateway, Ledger, and Notification stack.
- No real API Player integration flow; no connected deposit verification or
  wallet-credit reconciliation.
- No gateway SMS injection or offline/restart/revocation recovery test in
  this run. No physical company device acceptance.
- No production-flavor signed APK installation/upgrade acceptance; release
  signing credentials were intentionally not used.
- Admin's live-API Playwright flows remain unverified; 9 were skipped and 4
  did not run in the full browser suite.

## Evidence locations

- Backend Surefire results: `bingo-backend/target/surefire-reports/`
- Admin Playwright results: `bingo-admin/test-results/`
- Gateway unit and instrumentation reports:
  `bingo-payment-gateway/app/build/reports/`
- Website output: `bingo-website/dist/`

**Final readiness decision: NO-GO.** Resolve the backend migration-test
isolation failures and the gateway-route denial assertion, then repeat the
full suite and execute the connected lifecycle in an approved isolated QA
environment before any production approval.
