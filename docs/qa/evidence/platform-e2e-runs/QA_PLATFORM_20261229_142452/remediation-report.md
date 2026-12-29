# Local QA Readiness and Remediation Report

- Generated: 2026-12-29T19:25:08.2237416+00:00
- Run: QA_PLATFORM_20261229_142452
- Requested scope: FullPlatformAcceptance — BLOCKED

## Scope outcomes
- **Infrastructure: BLOCKED**
- **Backend: BLOCKED**
- **Admin: BLOCKED**
- **Website: READY**
- **Player: BLOCKED**
- **Gateway: BLOCKED**
- **FinancialScenarios: BLOCKED**
- **FinancialPostingScenarios: BLOCKED**
- **ExternalProviderScenarios: BLOCKED**
- **FullPlatformAcceptance: BLOCKED**

## Observed results
- **PASS** — Local client configuration: Admin, Player API/WebSocket, approved tunnel, and Gateway localDebug origins match the local-only policy.
- **PASS** — Player ADB reverse policy: Player uses explicit-device tcp:8080 reverse mapping to host loopback and removes only a tunnel created by the runner.
- **PASS** — QA health and bind policy: Health component status is exposed only in the QA profile with details hidden; the guarded launcher binds to IPv4 loopback.
- **PASS** — Node.js runtime: Node.js 22.23.4 matches .node-version via the selected project-local BingoToolchains executable; the user-profile path is omitted from committed evidence.
- **PASS** — Backend JDK 25: JDK 25 is installed; the guarded launcher selects it for Maven and the backend process without changing global Java settings.
- **PASS** — Gateway Java runtime: Payment Gateway Gradle runtime is JDK 25; JDK 17 and validated JDK 25 are supported, with Java/Kotlin bytecode targets remaining 17.
- **PASS** — Flutter Android toolchain: Flutter doctor verifies Android SDK 36.0.0 and a compatible process-selected JDK 25.
- **PASS** — Android SDK components: ADB, emulator, Android API 36 platform, and Build Tools 36.0.0 are installed.
- **PASS** — Notification routing: Android-test mail is loopback-only and external/push delivery is disabled by test profile and guarded launcher.
- **PASS** — Database listener binding: MySQL port 3306 is bound only to loopback.
- **PASS** — Functional QA DB configuration: Configured target matches local 127.0.0.1:3306/bingo_qa_test; credentials were not displayed.
- **BLOCKED** — Functional QA DB isolation: Dedicated process-scoped read-only verification credentials are not configured.
- **PASS** — Maven DB configuration: Configured target matches the guarded local bingo_qa_maven_test lane; no integration tests were run.
- **BLOCKED** — Maven DB isolation: Dedicated process-scoped read-only verification credentials are not configured.
- **PASS** — Test account configuration: Ignored local Admin and Player credential files contain the required keys; values were not displayed.
- **PASS** — Admin: Local Vite page and effective API origin are loopback-only on port 8080.
- **PASS** — Website: Local Astro page and rendered canonical origin are loopback-only.
- **BLOCKED** — Backend runtime: No verified backend is listening on 127.0.0.1:8080; do not substitute the development launcher.
- **BLOCKED** — Admin local login: Login was not attempted because backend runtime, loopback database isolation, notification, and bind safeguards were not all established.
- **BLOCKED** — Player local login: Login was not attempted because backend runtime, loopback database isolation, notification, and bind safeguards were not all established.
- **BLOCKED** — Test account availability: No login attempt was sent; backend, loopback database isolation, notification, and bind safeguards were not all established.
- **PASS** — Player emulator readiness: Player emulator emulator-5554 is independently responsive.
- **PASS** — Gateway emulator readiness: Gateway emulator emulator-5556 is independently responsive and not showing the development application.
- **PASS** — Android emulator allocation: Independent responsive emulators selected (Player=emulator-5554; Gateway=emulator-5556); installation state was checked separately.
- **PASS** — Player local build: Expected debuggable Player package is present on a responsive explicit emulator; package identity does not prove its backend destination.
- **BLOCKED** — Player runtime destination: Current guarded backend identity is unavailable; no prior Player evidence can prove the destination.
- **PASS** — Gateway localDebug build: Expected local-debug package is installed on the selected responsive emulator.
- **BLOCKED** — Gateway runtime destination: The foreground localDebug Gateway UI did not expose runtime destination evidence for the approved 10.0.2.2 host.
- **BLOCKED** — Financial posting approval: Persistent QA has no separate financial posting approval; financial posting, settlement, and wallet credit remain disabled.
- **BLOCKED** — Local candidate SMS simulation: No approved run-specific emulator SMS injection or local candidate-ingestion simulator is configured.
- **BLOCKED** — External provider simulator: No authorized local provider settlement simulator is configured; do not contact an external payment provider.

## Required approvals and unresolved gates
- Approval required to install a stable Android API 36 emulator image from the official Android SDK if existing emulators remain unresponsive and an API 36 AVD is needed.
- DBA approval required to set the local MySQL [mysqld] bind-address to 127.0.0.1 and perform a controlled restart; current 3306 listener is wildcard (::), so database checks are withheld.
- Obtain DBA approval before provisioning or changing any local read-only database account/grant.
- Obtain explicit financial approval before any settlement proof, financial posting, or wallet credit.

No result is promoted from static configuration to runtime acceptance. Blocked database checks were not attempted, and no schema, grant, or service configuration was changed by this preflight.

## Supplemental verified evidence

- Supplemental machine-readable evidence: `supplemental-evidence.json`.
- MySQL was independently rechecked at 2026-12-29T19:27:48Z. `MySQL80` is running from `C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqld.exe` with active configuration `C:\ProgramData\MySQL\MySQL Server 8.0\my.ini`. The active configuration SHA-256 is `CBE7E76FBC725EE75569047C97EB0CA7DF0C646CCCB77FF418DD3ABE61D81C7C`; port 3306 has only a `127.0.0.1` listener. The generic approval statement above claiming a wildcard listener is stale and is not a current requirement.
- Database isolation remains **BLOCKED**, not passed: no dedicated read-only verifier credentials were available, so account existence, effective grants, roles, authenticated identity, exact schema identity, and Flyway compatibility were not queried. Functional and Maven configuration target `bingo_qa_test` and `bingo_qa_maven_test`, respectively. No schema, account, grant, or migration changes were made. Do not provision or alter accounts without the required explicit approval.
- Website browser smoke passed at `http://127.0.0.1:4321/` (HTTP 200, zero console errors/warnings; observed browser requests were loopback-only). Screenshot: `../../../../../test-results/qa-runs/QA_PLATFORM_20261229_141949/screenshots/website-home.png`.
- Admin login page rendered at `http://127.0.0.1:5174/login` with zero console errors/warnings and loopback-only asset requests. Authentication and authenticated API checks were not attempted because the backend/database gates remain blocked. Screenshot: `../../../../../test-results/qa-runs/QA_PLATFORM_20261229_141949/screenshots/admin-login.png`.
- Player emulator `emulator-5554` is responsive and has the Player package installed, but the Player app was not launched; no active ADB reverse mapping or runtime API/WebSocket destination was verified. Player login and journeys remain blocked.
- Gateway localDebug was assembled with JDK 25.0.2 (exit code 0; 39 tasks up-to-date), installed and launched on responsive `emulator-5556`. Mobile MCP showed the Local environment and configured `10.0.2.2` host alias. This is evidence of local runtime configuration, not backend connectivity: registration is `NOT PROVISIONED`, heartbeat is `Never`, and no verified backend is listening on port 8080. APK SHA-256: `87102347DDF61C3240178D6271A8588B339FB4CD24FE44D03749F24BA0357D3F`. Screenshot: `../../../../../test-results/qa-runs/QA_PLATFORM_20261229_141949/screenshots/gateway-local-debug.png`; build and error logs are under the same run's `logs/` directory.
- Three existing PowerShell QA policy regression scripts and `python scripts/qa/validate-qa-agents.py --require-repo` passed. The Admin full Vitest suite was not repeated during this continuation. Gateway build and runtime UI evidence do not establish Gateway API communication or full-platform acceptance.
- The changed `GatewayEnvironmentScreenTest` instrumentation class passed on `emulator-5556` (Pixel_10_Pro, API 37): 2 tests, 0 failures, 0 errors, 0 skipped; `:app:connectedLocalDebugAndroidTest` exited 0 using JDK 25.0.2. No backend or payment workflow was exercised.
- The automated report's Gateway destination result did not recognize the MCP-visible host alias. The supplemental result records the configuration as observed while preserving Gateway scope as **BLOCKED** until backend API communication is established.
- No remote application endpoints or real payment providers were contacted; no financial posting, settlement, or wallet credit was performed. The pre-existing modified `GatewayEnvironmentScreenTest.kt` was preserved and not staged.

## Current disposition

The MySQL listener binding is verified and does not require another bind change or service restart. Existing responsive emulators were used; no new Android image or AVD was installed or created. Infrastructure and dependent scopes remain blocked pending authorized read-only database verification. Website local UI smoke is ready within that limited scope. Full-platform acceptance remains blocked, and the Gateway online indicator is not treated as proof of backend communication.
