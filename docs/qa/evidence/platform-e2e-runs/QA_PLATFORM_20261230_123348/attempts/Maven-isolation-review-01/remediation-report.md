# Local QA Readiness and Remediation Report

- Generated: 2026-12-30T17:41:26.2008841+00:00
- Run: QA_PLATFORM_20261230_123348
- Attempt: Maven-isolation-review-01
- Source fingerprint: 2B5219C38B50F480480F911639E204E01F1A18777C5F303A5058D8740172AE0C
- Requested scope: MavenIntegrationTests — FAIL

## Scope outcomes
- **FunctionalInfrastructure: BLOCKED**
- **MavenIntegrationTests: FAIL**
- **Infrastructure: FAIL**
- **Backend: BLOCKED**
- **Admin: BLOCKED**
- **Website: READY**
- **Player: BLOCKED**
- **Gateway: BLOCKED**
- **FinancialScenarios: BLOCKED**
- **FinancialPostingScenarios: BLOCKED**
- **ExternalProviderScenarios: BLOCKED**
- **FullPlatformAcceptance: FAIL**

## Observed results
- **PASS** — Protected QA credential loading: DPAPI-protected verifier credentials were refreshed in this preflight process under the current Windows user.
- **PASS** — Local client configuration: Admin, Player API/WebSocket, approved tunnel, and Gateway localDebug origins match the local-only policy.
- **PASS** — Player ADB reverse policy: Player uses explicit-device tcp:8080 reverse mapping to host loopback and removes only a tunnel created by the runner.
- **PASS** — QA health and bind policy: Health component status is exposed only in the QA profile with details hidden; the guarded launcher binds to IPv4 loopback.
- **PASS** — Node.js runtime: Node.js 22.23.4 matches .node-version via the selected local toolchain; executable path verified and omitted from evidence.
- **PASS** — Backend JDK 25: JDK 25 is installed; the guarded launcher selects it for Maven and the backend process without changing global Java settings.
- **PASS** — Gateway Java runtime: Payment Gateway Gradle runtime is JDK 25; JDK 17 and validated JDK 25 are supported, with Java/Kotlin bytecode targets remaining 17.
- **PASS** — Flutter Android toolchain: Flutter doctor verifies Android SDK 36.0.0 and a compatible process-selected JDK 25.
- **PASS** — Android SDK components: ADB, emulator, Android API 36 platform, and Build Tools 36.0.0 are installed.
- **PASS** — Notification routing: Android-test mail is loopback-only and external/push delivery is disabled by test profile and guarded launcher.
- **PASS** — Android-test datasource and Flyway scope: The android-test profile requires explicit QA datasource credentials and pins Flyway to bingo_qa_test without schema creation or cleanup.
- **PASS** — Database listener binding: MySQL port 3306 is bound only to loopback.
- **PASS** — MySQL service identity: Port 3306 is owned by or a direct child of the running MySQL80 mysqld service; its active defaults file is present.
- **PASS** — Functional QA DB configuration: Configured target matches local 127.0.0.1:3306/bingo_qa_test; credentials were not displayed.
- **BLOCKED** — Functional QA DB isolation: Authenticated local read-only identity, exact-schema SELECT-only grants, no active roles, full successful Flyway history, applied source migrations, and schema version verified. A run-specific Flyway validation directory already exists.
- **PASS** — Maven DB configuration: Configured target matches the guarded local bingo_qa_maven_test lane; no integration tests were run.
- **FAIL** — Maven DB isolation: Flyway history schema version does not match the expected source version.
- **PASS** — Test account configuration: Ignored local Admin and Player credential files contain the required keys; values were not displayed.
- **PASS** — Admin: Local Vite page and effective API origin are loopback-only on port 8080.
- **PASS** — Website: Local Astro page and rendered canonical origin are loopback-only.
- **PASS** — Backend runtime: Live PID/start time, run-specific logs, artifact/hash, source commit/fingerprint, runtime identity, loopback bind, and database health verified.
- **NOT_EXECUTED** — Admin local login: Login was not requested by scope 'MavenIntegrationTests'; no credential was submitted.
- **NOT_EXECUTED** — Player local login: Login was not requested by scope 'MavenIntegrationTests'; no credential was submitted.
- **NOT_EXECUTED** — Test account availability: Application authentication is outside requested scope 'MavenIntegrationTests'.
- **PASS** — Player emulator readiness: Player emulator emulator-5554 is independently responsive.
- **PASS** — Gateway emulator readiness: Gateway emulator emulator-5556 is independently responsive and not showing the development application.
- **PASS** — Android emulator allocation: Independent responsive emulators selected (Player=emulator-5554; Gateway=emulator-5556); installation state was checked separately.
- **PASS** — Player local build: Expected debuggable Player package is present on a responsive explicit emulator; package identity does not prove its backend destination.
- **BLOCKED** — Player runtime destination: No recent guarded Android run proves API and WebSocket destinations for the selected emulator and current backend/source fingerprints.
- **PASS** — Gateway localDebug build: Expected local-debug package is installed on the selected responsive emulator.
- **BLOCKED** — Gateway runtime configuration: No run-specific Mobile MCP or instrumentation evidence was supplied.
- **BLOCKED** — Gateway API connectivity: The Gateway emulator could not complete a local HTTP health request; no API connectivity is inferred from configuration evidence.
- **BLOCKED** — Financial posting approval: Persistent QA has no separate financial posting approval; financial posting, settlement, and wallet credit remain disabled.
- **BLOCKED** — Local candidate SMS simulation: No approved run-specific emulator SMS injection or local candidate-ingestion simulator is configured.
- **BLOCKED** — External provider simulator: No authorized local provider settlement simulator is configured; do not contact an external payment provider.

## Required approvals and unresolved gates
- Explicit financial approval is required before settlement proof, financial posting, or wallet credit.

No result is promoted from static configuration to runtime acceptance. Blocked database checks were not attempted, and no schema, grant, or service configuration was changed by this preflight.
