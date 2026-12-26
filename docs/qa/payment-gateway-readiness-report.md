# Payment Gateway Readiness Assessment

**Generated:** 2026-12-26
**Repository:** `Bakaroo-Technology-Solutions/bingo-platform`
**Branch:** `functional-review`
**Assessed source revision:** `e2afdc14b6b6261c2b016201b7a5e7cdbe291be5`

## Decision

**NO-GO for production readiness.** The locally runnable Admin, backend unit,
Android gateway unit/build, and Flutter checks pass. The Admin browser journey
also passes with synthetic API fixtures. The end-to-end financial path is not
verified: no approved disposable MySQL schema was available, no backend was
started, and no Android emulator or managed Telebirr device was available.
This assessment did not contact production, use real payment evidence, or
create financial records.

## Safety and environment

- Windows host; Docker server `29.10.2`, Node.js `v22.22.0`, npm `10.9.4`,
  Flutter `3.47.7` / Dart `3.13.5`, and Playwright `1.64.1`.
- Chromium was installed and confirmed available to Playwright.
- `adb` and `emulator` are unavailable.
- `BINGO_MAVEN_MYSQL_URL`, `BINGO_MAVEN_MYSQL_USERNAME`, and
  `BINGO_MAVEN_MYSQL_PASSWORD` were unset.
- Existing unrelated Docker services were left untouched. No MySQL container,
  database, backend, or financial test fixture was started.
- The repository's QA blockers require an approved isolated schema before
  fresh-schema or migration-rehearsal writes. That approval and an approved
  current-version Maven schema were not available in this run.
- No production endpoint, production database, release signing material, or
  payment-provider account was accessed. No Flyway migration was run.

## Phase results

| Phase | Result | Evidence and limits |
|---|---|---|
| Environment isolation | PARTIAL | Local tools and browser available; no approved test DB or Android device. Production and unrelated containers were not used. |
| Telebirr provider/device setup | UNVERIFIED | No Telebirr account, company SIM, enrollment, or managed handset was used. |
| SMS receipt and parsing | PARTIAL | Gateway unit tests ran across all four flavors, including `PaymentMessageParsingTest`; no physical SMS or SIM broadcast was tested. |
| Player deposits | UNVERIFIED | Flutter unit tests passed, but no authenticated player/backend deposit flow ran. |
| Matching and fraud handling | UNVERIFIED | No database-backed matcher/recovery integration or conflicting-payment scenario ran. |
| Independent financial verification | UNVERIFIED | No provider statement or independent settlement evidence was supplied or reviewed. |
| Offline recovery | PARTIAL | Unit coverage ran; local Room/emulator and physical-device offline/reboot/Doze scenarios were unavailable. The prior PR head's emulator CI check passed, but that is not a physical-device acceptance. |
| Admin and RBAC | PARTIAL | Six Chromium gateway UI journeys passed, including customer-support denial and device enrollment UI. API responses were mocked; backend authorization was not exercised. |
| Reconciliation | UNVERIFIED | No provider statement import, full deposit-to-ledger reconciliation, or financial before/after snapshot was run. |
| Production validation | NOT PERFORMED | No production access or deployment was attempted. Production remains blocked pending all release approvals and evidence. |
| Automation | PARTIAL | Added a self-starting Admin gateway Playwright command and wired it into PR validation. This is a mocked-API UI suite, not a connected payment-flow runner. |
| Final readiness | NO-GO | Payment, database, device, provider-evidence, and reconciliation gates remain open. |

## Executed checks

| Area | Command | Exit | Result |
|---|---|---:|---|
| Admin unit tests | `npm test -- --maxWorkers=2` | 0 | 75 files, 507 tests passed. |
| Admin lint | `npm run lint` | 0 | Passed. |
| Admin typecheck/build | `npm run build` | 0 | Passed. Rollup reported chunks larger than 500 kB; this is an optimization warning, not a build failure. |
| Admin gateway browser E2E | `npm run e2e:payment-gateway -- --output <temp-dir>` | 0 | 6 passed, 0 failed. The runner started Vite on loopback and used synthetic, intercepted API fixtures. |
| Backend gateway unit tests | `mvn -B -Dtest=PaymentGatewayEventRequestTest,PaymentGatewayCredentialDtoTest,PaymentGatewayOperationalMetricsTest,PaymentGatewayProviderSettingsServiceTest,PaymentGatewayHealthPolicyTest,PaymentGatewayDeviceAuditReasonTest,PaymentGatewayAdminQueryServiceTest test` | 0 | 15 passed, 0 failed/errors/skipped. No database-backed test was selected. |
| Android gateway unit tests | `.\gradlew.bat --no-daemon --rerun-tasks :app:testLocalDebugUnitTest :app:testDevDebugUnitTest :app:testQaDebugUnitTest :app:testProdDebugUnitTest` | 0 | 63 passed per flavor; 252 total, 0 failures/errors/skips. |
| Android gateway lint/debug builds | `:app:lintLocalDebug :app:lintDevDebug :app:lintQaDebug :app:lintProdDebug :app:assembleLocalDebug :app:assembleDevDebug :app:assembleQaDebug :app:assembleProdDebug` | 0 | Passed. These were debug builds only; no APK was installed, released, or deployed. |
| Player Flutter tests | `flutter test` | 0 | 466 passed, 5 skipped. |
| Player Flutter analysis | `flutter analyze` | 0 | No issues found. |
| Playwright setup | `npx playwright install --with-deps chromium` and `npx playwright install --list` | 0 | Chromium available locally. |
| PR workflow syntax | Python YAML parse of `.github/workflows/pr-validation-pipeline.yml` | 0 | Parsed successfully. |

The initial unconstrained Admin test run had one 20-second timeout
(`DashboardPage.test.tsx`, 506/507 passed) while the Flutter and Android
commands were also consuming resources. The isolated rerun with two Vitest
workers passed all 507 tests.

The first gateway browser attempt exposed a stale test fixture that omitted the
current staff identity and explicit permissions, plus stale account/provider
fixtures and a link label. Those test-only fixtures/selectors were updated to
the current permission-based UI contract; the final six-test runner passed.

An unrelated `scripts/qa/test_frontend_local.py` attempt was blocked on this
Windows host: `bash` resolves to a WSL shim without `/bin/bash`; the Git Bash
retry then lacked the helper's `python3` command. This helper was not modified
and is not Payment Gateway acceptance evidence.

## Startup and runtime verdict

```text
environment:
  docker: AVAILABLE — server 29.10.2
  node: AVAILABLE — v22.22.0
  playwright: AVAILABLE — 1.64.1, Chromium installed
  infra-tier: PRIMARY(Docker-based) — NOT RUN; no approved isolated DB target/approval
  browser-tier: PRIMARY(Playwright) — RUN; Admin UI suite passed with mocked API
startup: PARTIAL — local Admin Vite returned HTTP 200; backend not started
integration: UNVERIFIED — exit_code: n/a; 15 backend unit tests passed,
  but MySQL/Flyway integration was not run
e2e: PARTIAL — exit_code: 0; 6 Admin gateway UI flows passed with synthetic
  API fixtures; no backend/player/gateway device boundary was exercised
overall: NEEDS_SIGNOFF — no production GO until database, provider, device,
  financial verification, and reconciliation evidence is approved and tested
```

## CI and automation

The previously pushed PR head (`e2afdc14`) had successful backend, Admin,
Flutter (3.41.0 and 3.47.7), Android gateway build/lint/unit, Android emulator
instrumentation, website, deployment-script validation, and repository/gateway
OSV checks. A separate generic `osv-scanner` status was `NEUTRAL`; the
repository and gateway dependency scan jobs were successful. These results
predate the local changes in this report.

The Admin package now exposes `npm run e2e:payment-gateway`. When no external
Admin URL is configured, Playwright starts a loopback-only Vite server with a
non-routable local API target; the test intercepts API requests with synthetic
fixtures. PR validation installs Chromium and runs this suite. It is safe for
PR CI and does not deploy or call a payment provider.

This does **not** automate a connected SMS-to-wallet flow. Backend MySQL tests,
Android emulator instrumentation, Flutter tests, and Admin browser tests remain
separate CI tiers; no shared synthetic payment scenario is currently proven
across them.

## Changes made

- `bingo-admin/tests/e2e/payment-gateways-sidebar.spec.ts` — replaced legacy
  role-only fixtures with staff identity and explicit permissions; corrected
  provider/account fixtures and current UI selectors.
- `bingo-admin/package.json` — added the targeted gateway browser test command.
- `bingo-admin/playwright.config.ts` — added a self-starting, loopback-only
  local server for the targeted test when no external test URL is configured.
- `.github/workflows/pr-validation-pipeline.yml` — added Chromium installation
  and the targeted mocked-API browser E2E to PR validation.
- No backend, Android, Flutter, database, or Flyway source/data was changed.

## Remaining release risks and required evidence

1. Provision and approve a disposable current-version MySQL schema and runner
   account; then run fresh initialization, Flyway validation, security,
   matching, financial-verification, recovery, reconciliation, and restart
   integration scenarios under the repository's DB isolation guard.
2. Run the app against that isolated backend with synthetic-only test flags;
   verify direct API authorization, deposit matching, exact-once behavior,
   ledger invariants, audit evidence, and no unauthorized wallet credit.
3. Run API 36 gateway instrumentation and Flutter integration journeys against
   an isolated backend; separately complete company-managed physical-device
   acceptance for SMS permission, SIM assignment, offline queue/retry, reboot,
   and background restrictions.
4. Use provider-approved sanitized Telebirr fixtures and independent provider
   statement evidence. SMS sender IDs and received SMS remain untrusted and
   cannot prove settlement or authorize wallet credit.
5. Complete approved financial reconciliation, operational recovery/load
   evidence, and release-owner review before any production GO decision.
