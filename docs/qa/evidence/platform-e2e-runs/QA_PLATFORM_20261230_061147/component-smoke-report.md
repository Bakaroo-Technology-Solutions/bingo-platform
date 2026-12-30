# Functional Startup and Component Smoke Report

**Run:** `QA_PLATFORM_20261230_061147`
**Branch:** `functional-review`
**Source commit:** `deb896b736d4d21de6654fc4933e5767a40291a6`
**Full-platform result:** **FAIL — component and Maven gates remain blocked**

The [readiness.json](readiness.json) is the authoritative fresh guarded
preflight. This report separates that gate result from actual UI/emulator
smoke evidence; a component is not promoted to READY based on a config check
or a single health probe.

## Separate readiness results

| Area | Result | Evidence / limitation |
|---|---|---|
| Functional infrastructure | **READY** | Local MySQL service/listener, `bingo_qa_test` V172/checksums, `android-test` datasource, toolchain, loopback and notification isolation passed. |
| Maven integration tests | **FAIL / BLOCKED** | Read-only history confirms `bingo_qa_maven_test` at V18, zero failed rows; current source requires V172. No Maven integration test or migration was run. See [migration review](../QA_PLATFORM_20261230_055416/maven-migration-review.md) and [exact pending source files](../QA_PLATFORM_20261230_055416/maven-pending-migrations.txt). |
| Backend | **READY** | Guarded `android-test` process identity, source/artifact fingerprint, loopback health and database health passed. See [backend identity evidence](../QA_PLATFORM_20261230_055255/backend-identity.json). |
| Admin | **BLOCKED** | API login preflight passed, but Playwright MCP authenticated UI login was not attempted because the approved ignored credentials could not be injected without exposing them in tool arguments. The local login page loaded; its server was stopped after the smoke. See [Admin QA report](../QA_PLATFORM_20261230_055416/admin-qa/ADMIN_QA_REPORT.md). |
| Player | **BLOCKED** | Mobile MCP launched the installed Player on the verified `emulator-5554` device. The sign-in screen appeared; the authorized local login had been rejected, and no current guarded run proves app API and WebSocket destinations. No credentials were submitted during this smoke. |
| Payment Gateway | **BLOCKED for acceptance; local startup/reachability PASS** | LocalDebug unit tests (68), lint, and APK assembly passed. Mobile MCP installed/launched only the local package on `emulator-5556`. A read-only emulator-shell GET to `10.0.2.2:8080/actuator/health` returned HTTP 200 with backend/database UP. This is not a request from the Gateway process or an authenticated/business flow. The guarded probe still fails because emulator `toybox wget` is unavailable and its run-specific MCP evidence handoff is unsupported. See [Gateway QA report](../QA_PLATFORM_20261230_055416/payment-gateway-qa/GATEWAY_QA_REPORT.md). |
| Website | **READY** | Playwright MCP loaded the loopback Astro homepage (HTTP 200); observed browser requests remained local. Availability only. |
| Financial scenarios | **READY for non-posting scope only** | Financial posting, settlement, wallet credit and external-provider scenarios remain **BLOCKED**. No financial operation was attempted. |
| Full platform acceptance | **FAIL** | Maven, Admin UI authentication, Player API/WebSocket, Gateway guarded runtime evidence, and financial posting gates are not all satisfied. Do not report overall infrastructure as READY. |

## Validation and safety

- Readiness-scope and Android backend policy regressions passed.
- PowerShell parser accepted all six affected QA scripts.
- QA repository validator (`validate-qa-agents.py --require-repo`) passed.
- Gateway localDebug: 68 unit tests passed; lint and APK assembly passed.
- Focused `AndroidTestFixtureBootstrapRunnerTest` passed (2 tests) in the preceding validation.
- `git diff --check` passed; Git reported only the existing LF-to-CRLF conversion warning.
- No Maven DB mutation, Flyway repair, global MySQL configuration change,
  financial posting, provider/SMS action, or destructive operation occurred.

## Approval and preservation boundary

The Maven target remains untouched. Preserve all existing data and Flyway
history; any V18→V172 mutation requires explicit approval for that exact
database, a verified restorable backup, a writer freeze, a reviewed clone
rehearsal, and migration-specific data reconciliation. Any necessary
server-global MySQL setting requires separate explicit approval. No such
approval or mutation is recorded here.
