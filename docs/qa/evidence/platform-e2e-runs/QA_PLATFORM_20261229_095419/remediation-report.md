# Local QA Readiness and Remediation Report

- Generated: 2026-12-29T14:54:34.1553506+00:00
- Run: QA_PLATFORM_20261229_095419
- Requested scope: FullPlatformAcceptance — FAIL

## Scope outcomes
- **Infrastructure: FAIL**
- **Backend: FAIL**
- **Admin: FAIL**
- **Website: READY**
- **Player: FAIL**
- **Gateway: FAIL**
- **FinancialScenarios: FAIL**
- **FinancialPostingScenarios: FAIL**
- **ExternalProviderScenarios: FAIL**
- **FullPlatformAcceptance: FAIL**

## Observed results
- **PASS** — Local client configuration: Admin, Player API/WebSocket, approved tunnel, and Gateway localDebug origins match the local-only policy.
- **PASS** — Player ADB reverse policy: Player uses explicit-device tcp:8080 reverse mapping to host loopback and removes only a tunnel created by the runner.
- **PASS** — QA health and bind policy: Health component status is exposed only in the QA profile with details hidden; the guarded launcher binds to IPv4 loopback.
- **PASS** — Node.js runtime: Node.js 22.23.4 matches .node-version via the selected executable C:\Users\16414\AppData\Local\BingoToolchains\node-v22.23.4-win-x64\node.exe.
- **PASS** — Backend JDK 25: JDK 25 is installed; the guarded launcher selects it for Maven and the backend process without changing global Java settings.
- **PASS** — Gateway Java runtime: Payment Gateway Gradle runtime is JDK 25; JDK 17 and validated JDK 25 are supported, with Java/Kotlin bytecode targets remaining 17.
- **PASS** — Flutter Android toolchain: Flutter doctor verifies Android SDK 36.0.0 and a compatible process-selected JDK 25.
- **PASS** — Android SDK components: ADB, emulator, Android API 36 platform, and Build Tools 36.0.0 are installed.
- **PASS** — Notification routing: Android-test mail is loopback-only and external/push delivery is disabled by test profile and guarded launcher.
- **FAIL** — Database listener binding: MySQL port 3306 is bound to a wildcard or non-loopback interface; no database identity query was sent.
- **PASS** — Functional QA DB configuration: Configured target matches local 127.0.0.1:3306/bingo_qa_test; credentials were not displayed.
- **BLOCKED** — Functional QA DB isolation: Database identity/grant queries were withheld because MySQL is not verified as loopback-only.
- **PASS** — Maven DB configuration: Configured target matches the guarded local bingo_qa_maven_test lane; no integration tests were run.
- **BLOCKED** — Maven DB isolation: Database identity/grant queries were withheld because MySQL is not verified as loopback-only.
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

## Supplemental execution evidence

The machine-readable supplement is [supplemental-evidence.json](supplemental-evidence.json). It records the actual worktree baseline, test results, local UI observations, and unresolved gates after the initial preflight.

- MySQL80 is the local Windows service configured with `C:\ProgramData\MySQL\MySQL Server 8.0\my.ini`; port 3306 still listens on wildcard `::`. A read-only safety query observed zero active InnoDB transactions, active non-idle commands, pending metadata locks, and data-lock waits. Two established `::1` Workbench connections were present and no active command was reported.
- The requested `my.ini` backup was created and hash-verified at `C:\ProgramData\MySQL\MySQL Server 8.0\my.ini.pre-qa-loopback-20261229_095244.bak`. The attempted exact loopback edit was denied by Windows access control. The original configuration hash remains unchanged; MySQL was not restarted. Apply the documented change only from an authorized elevated Windows session, then verify the listener before any guarded database identity or grant check.
- A preliminary account-existence query returned no rows while the listener remained wildcard-bound. This was outside the runbook listener gate and is **not accepted as evidence**; repeat discovery after loopback binding. No user or grant was created, and no read-only verification variables were present in the current process.
- Website UI smoke passed at `127.0.0.1:4321`; browser requests remained loopback-only. Website Astro check and static build passed under Node.js 22.23.4. The earlier check under system Node.js 22.22.0 failed because Astro requires 22.23.4 or newer.
- Admin rendered the local sign-in page at `127.0.0.1:5174`; browser requests remained loopback-only and no console errors or warnings were observed. Authentication was not attempted because the guarded backend was unavailable. The complete Vitest suite passed twice without overlap: 76 files and 522 tests under system Node.js 22.22.0, then 76 files and 522 tests under pinned Node.js 22.23.4. Admin lint and build also passed under the pinned runtime; Vite reported a large existing entry chunk.
- Mobile MCP verified the foreground local Gateway package on `emulator-5556` and its runtime diagnostics `10.0.2.2`. The app is not provisioned and reports no heartbeat; backend API communication remains unverified. Player on `emulator-5554` was not launched because its current runtime API/WebSocket destination could not be verified and the backend was not ready.

No application business logic, database schema, grant, financial balance, or external provider was changed. Full-platform, backend, Admin authentication, Player, Gateway API, financial-posting, and external-provider acceptance remain blocked.

## Final validation

- PowerShell policy regressions passed: `Test-LocalQAReadinessPolicy.ps1`, `Test-AndroidTestBackendPolicy.ps1`, and `Test-AndroidTestE2EPolicy.ps1` (exit code 0 each).
- `python scripts/qa/validate-qa-agents.py --require-repo` passed (exit code 0; static configuration validation only).
- The full-platform preflight contains the individual infrastructure, backend, Admin, Website, Player, Gateway, financial, provider, and full-platform scope outcomes. Website is READY; the other scopes remain blocked by the database/backend and separate financial/provider prerequisites.
