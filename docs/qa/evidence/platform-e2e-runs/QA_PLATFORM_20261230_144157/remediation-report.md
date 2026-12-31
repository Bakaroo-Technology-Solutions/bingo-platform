# Local QA Readiness and Remediation Report

- Generated: 2026-12-30T19:42:53.9414531+00:00
- Run: QA_PLATFORM_20261230_144157
- Attempt: initial
- Source fingerprint: A7BA6409924B0032339917F53D585164464E45F3F5B70FDEFB0E597B17546715
- Requested scope: Admin — BLOCKED

## Scope outcomes
- **FunctionalInfrastructure: READY**
- **MavenIntegrationTests: FAIL**
- **Infrastructure: FAIL**
- **Backend: BLOCKED**
- **Admin: BLOCKED**
- **Website: BLOCKED**
- **Player: BLOCKED**
- **Gateway: BLOCKED**
- **FinancialScenarios: BLOCKED**
- **FinancialPostingScenarios: BLOCKED**
- **ExternalProviderScenarios: BLOCKED**
- **FullPlatformAcceptance: FAIL**

## Observed results
- **PASS** — Protected QA credential loading: DPAPI-protected verifier credentials were loaded into this preflight process under the current Windows user.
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
- **PASS** — Functional QA DB isolation: Authenticated local read-only identity, exact-schema SELECT-only grants, no active roles, full successful Flyway history, applied source migrations, and schema version verified. Flyway read-only validate() matched source checksums and schema V172.
- **PASS** — Maven DB configuration: Configured target matches the guarded local bingo_qa_maven_test lane; no integration tests were run.
- **FAIL** — Maven DB isolation: Flyway history schema version does not match the expected source version.
- **PASS** — Test account configuration: Ignored local Admin and Player credential files contain the required keys; values were not displayed.
- **BLOCKED** — Admin: No local listener on port 5174.
- **BLOCKED** — Website: No local listener on port 4321.
- **BLOCKED** — Backend runtime: Current listener lacks a complete run-specific local identity, process, artifact, source, log, or database-health proof.
- **BLOCKED** — Admin local login: Login was not attempted because backend runtime, loopback database isolation, notification, and bind safeguards were not all established.
- **NOT_EXECUTED** — Player local login: Login was not requested by scope 'Admin'; no credential was submitted.
- **BLOCKED** — Test account availability: Login was not attempted because backend, database, notification, and bind safeguards were not all established.
- **PASS** — Player emulator readiness: Player emulator emulator-5554 is independently responsive.
- **BLOCKED** — Gateway emulator readiness: No separate responsive Gateway emulator is available without the development app in foreground.
- **BLOCKED** — Android emulator allocation: Two distinct responsive emulators could not be allocated (Player=emulator-5554; Gateway=).
- **PASS** — Player local build: Expected debuggable Player package is present on a responsive explicit emulator; package identity does not prove its backend destination.
- **BLOCKED** — Player runtime destination: Current guarded backend identity is unavailable; no prior Player evidence can prove the destination.
- **BLOCKED** — Gateway localDebug build: No separate responsive Gateway emulator is available.
- **BLOCKED** — Gateway runtime configuration: No responsive Gateway runtime is available for destination verification.
- **BLOCKED** — Gateway API connectivity: A current guarded backend identity and a separate responsive localDebug Gateway emulator are required before the API probe is sent.
- **BLOCKED** — Financial posting approval: Persistent QA has no separate financial posting approval; financial posting, settlement, and wallet credit remain disabled.
- **BLOCKED** — Local candidate SMS simulation: No approved run-specific emulator SMS injection or local candidate-ingestion simulator is configured.
- **BLOCKED** — External provider simulator: No authorized local provider settlement simulator is configured; do not contact an external payment provider.

## Required approvals and unresolved gates
- Android API 36 image installation may require approval only if no suitable responsive emulator is available and an API 36 AVD is confirmed necessary.
- Explicit financial approval is required before settlement proof, financial posting, or wallet credit.

No result is promoted from static configuration to runtime acceptance. Blocked database checks were not attempted, and no schema, grant, or service configuration was changed by this preflight.
