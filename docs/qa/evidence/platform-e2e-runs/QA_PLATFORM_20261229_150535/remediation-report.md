# Local QA Readiness and Remediation Report

- Generated: 2026-12-29T20:06:01.0914719+00:00
- Run: QA_PLATFORM_20261229_150535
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
- **PASS** — Node.js runtime: Node.js 22.23.4 matches .node-version via the selected local toolchain; executable path verified and omitted from evidence.
- **PASS** — Backend JDK 25: JDK 25 is installed; the guarded launcher selects it for Maven and the backend process without changing global Java settings.
- **PASS** — Gateway Java runtime: Payment Gateway Gradle runtime is JDK 25; JDK 17 and validated JDK 25 are supported, with Java/Kotlin bytecode targets remaining 17.
- **PASS** — Flutter Android toolchain: Flutter doctor verifies Android SDK 36.0.0 and a compatible process-selected JDK 25.
- **PASS** — Android SDK components: ADB, emulator, Android API 36 platform, and Build Tools 36.0.0 are installed.
- **PASS** — Notification routing: Android-test mail is loopback-only and external/push delivery is disabled by test profile and guarded launcher.
- **PASS** — Database listener binding: MySQL port 3306 is bound only to loopback.
- **PASS** — MySQL service identity: Port 3306 is owned by or a direct child of the running MySQL80 mysqld service; its active defaults file is present.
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
- **BLOCKED** — Gateway localDebug build: Required local-debug package is not installed or is not debuggable.
- **BLOCKED** — Gateway runtime configuration: No responsive installed localDebug Gateway runtime is available for destination verification.
- **BLOCKED** — Gateway API connectivity: A current guarded backend identity and a separate responsive localDebug Gateway emulator are required before the API probe is sent.
- **BLOCKED** — Financial posting approval: Persistent QA has no separate financial posting approval; financial posting, settlement, and wallet credit remain disabled.
- **BLOCKED** — Local candidate SMS simulation: No approved run-specific emulator SMS injection or local candidate-ingestion simulator is configured.
- **BLOCKED** — External provider simulator: No authorized local provider settlement simulator is configured; do not contact an external payment provider.

## Required approvals and unresolved gates
- Explicit financial approval is required before settlement proof, financial posting, or wallet credit.

No result is promoted from static configuration to runtime acceptance. Blocked database checks were not attempted, and no schema, grant, or service configuration was changed by this preflight.

## Supplemental verified evidence

- Supplemental machine-readable evidence: [supplemental-evidence.json](supplemental-evidence.json). Run checkpoint: [checkpoint.json](checkpoint.json).
- MySQL port 3306 has exactly one listener at `127.0.0.1`. Listener PID `16712` is a direct child of the running `MySQL80` service PID `37580`; the active service configuration is `C:\ProgramData\MySQL\MySQL Server 8.0\my.ini`, SHA-256 `CBE7E76FBC725EE75569047C97EB0CA7DF0C646CCCB77FF418DD3ABE61D81C7C`, with `bind-address=127.0.0.1`. Two established loopback connections were observed. No service, connection, configuration, schema, or grant was changed.
- The two configured targets are `bingo_qa_test` and `bingo_qa_maven_test`, but the dedicated verifier credential store and process variables are absent. Account existence, grants, active roles, authenticated identities, schema identities, and Flyway histories were not queried. No administrator password was entered; account provisioning was not attempted.
- Playwright MCP loaded the local Website at `http://127.0.0.1:4321/` (HTTP 200) and the Admin login page at `http://127.0.0.1:5174/login` (HTTP 200). Both pages had zero browser errors and warnings, and all observed browser requests were to `127.0.0.1`. Website screenshot and network/console/accessibility logs, plus the unauthenticated Admin screenshot and logs, are preserved under `../../../../../test-results/qa-runs/QA_PLATFORM_20261229_150535/`.
- Admin authentication and authenticated API checks were not attempted because backend/database safeguards are incomplete. Player login and runtime API/WebSocket destination were not verified. Mobile MCP independently reported the Galaxy A17 and Pixel 10 Pro emulators online; the preflight independently verified `emulator-5554` and `emulator-5556` responsive. Player is installed. The localDebug Gateway package is absent from `emulator-5556`; the development Gateway package is present on the Player emulator and was not launched or used.
- The existing Gateway APK at the local build output has SHA-256 `87102347DDF61C3240178D6271A8588B339FB4CD24FE44D03749F24BA0357D3F`, matching the artifact recorded in run `QA_PLATFORM_20261229_142452`. That historical run reported a successful JDK 25 localDebug build. No build or install was repeated in this run; current Gateway installation, runtime configuration, and backend API connectivity remain unverified. In the generated readiness table, the `Gateway localDebug build` result reflects the current installed-package/debuggability check, not a new Gradle invocation.
- PowerShell parsed 15 QA policy, credential, preflight, and guarded-runner scripts. Backend policy, readiness policy, guarded E2E policy, and isolated DPAPI credential-store regressions passed. `python scripts/qa/validate-qa-agents.py --require-repo` passed after updating its expected Gateway component name. Node.js `22.23.4` matched `.node-version`; its executable path was verified but omitted from evidence.
- The full-platform preflight exited `2` because prerequisites remain blocked. No backend startup, authenticated login, Player/Gateway launch, payment simulation, financial posting, or external provider request was performed. Raw Playwright screenshots and logs are in the ignored run directory; no backend runtime logs exist because the backend was not started.

## Current disposition

Website readiness is `READY` independently. MySQL listener/service identity and local UI availability are verified, but both read-only database lanes remain `BLOCKED` because credentials were unavailable. Backend, Admin authentication, Player runtime/login, Gateway installation/connectivity, financial scenarios, external provider scenarios, and full-platform acceptance remain `BLOCKED`. Continue only after the interactive account initializer can securely verify/provision the two exact read-only accounts and the preflight validates both database lanes.
