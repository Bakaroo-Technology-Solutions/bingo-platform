# Bingo Backend

Spring Boot 4.1.1 service using Java 25, Spring Security, Spring Data JPA,
MySQL, Flyway, Bean Validation, and springdoc OpenAPI.

## Local development and configuration

Use Java 25+, Maven 3.9+, and local MySQL. Copy `.env.example` to the ignored
`.env`, replace every placeholder, and set a private `JWT_SECRET` of at least
32 UTF-8 bytes. Generate a random secret in PowerShell:

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
[Convert]::ToBase64String($bytes)
```

For local deposit receiving accounts, generate a separate 32-byte AES key with
`openssl rand -base64 32` and add it as
`BINGO_DEPOSIT_BANK_ENCRYPTION_KEY` in `.env`. Keep this key stable while any
receiving-account data is stored; replacing it without re-encrypting existing
records makes those phone numbers unreadable.

Run the normal local backend from the repository root:

```powershell
.\scripts\Start-BingoBackendLocal.ps1
```

The launcher uses the `dev` profile, with DevTools restart enabled only for
that profile. Shared/default configuration keeps restart disabled. In VS Code,
install the **Extension Pack for Java** (`vscjava.vscode-java-pack`) and open
the repository as a workspace. Java auto-build is enabled in the workspace
settings. Saving a Java source file makes the Java extension compile it into
the Maven output directory; DevTools watches those compiled classes and
restarts the application. DevTools does not compile source files. Dependency
changes may require Maven project reimport and a full backend restart. Database
schema changes still require Flyway migrations; Hibernate validates the schema
and does not apply schema updates.

The `dev` profile enables APK uploads for local testing by default, stores
releases under `bingo-backend/target/player-apk`, and serves the current
versioned APK at <http://localhost:8080/download-apk>. Set
`APP_PLAYER_APK_ENABLED=false` to disable this local feature.

The launcher pins the local `dev` profile to `localhost:3306/bingo` even when
`SPRING_DATASOURCE_URL` is set in the shell or imported `.env` file. QA and test
databases remain available only through their explicit profiles and guarded
launchers. The DEV startup guard also rejects alternate datasource or Flyway
targets when Spring is launched directly. To inspect the launcher's resolved target without starting Spring
or connecting to MySQL, run
`.\scripts\Start-BingoBackendLocal.ps1 -ShowEffectiveConfig` from the
repository root.

DEV defaults to the migration history recorded by the existing local `bingo`
schema. Databases with the release migration history require the explicitly
verified location override documented in the
[Flyway migration guide](src/main/resources/db/migration/README.md).

The backend defaults to `dev`, rejects unsupported or combined profiles, and
requires explicit `prod` selection. Maven integration tests use `qa` with
test-only `maven-integration` overrides and the guarded disposable schema.
The guarded Android functional backend uses `qa` with `local-functional`
overrides and its separate isolated schema. The `qa` profile requires one of
these guarded lanes or the separately provisioned `performance` lane; it
cannot start without a lane or use the persistent `bingo_qa` comparison schema
as an application datasource.

### Local email capture with Mailpit (Windows)

From the repository root, install the pinned official Mailpit v1.33.1 binary
once, then start the local SMTP sink before starting the backend:

```powershell
.\scripts\Mailpit.ps1 -Action Install
.\scripts\Mailpit.ps1 -Action Start
```

Mailpit listens only on `127.0.0.1:1025` for SMTP and
`127.0.0.1:8025` for its inbox. Open <http://localhost:8025> to inspect
messages. Stop it with `.\scripts\Mailpit.ps1 -Action Stop`; check its state
with `.\scripts\Mailpit.ps1 -Action Status`.

The `dev` profile uses `DEV_SMTP_HOST=localhost`, `DEV_SMTP_PORT=1025`,
disabled SMTP authentication, STARTTLS, and SSL, and 5000 ms connection/read/
write timeouts. `APP_EMAIL_FROM` defaults to `no-reply@bingo.local` and can be
overridden in the ignored `.env`. No Gmail credentials are needed. Mailpit
stores captured messages locally under
`%LOCALAPPDATA%\BingoPlatform\Mailpit`; it does not relay or forward them, so
they are never delivered to real inboxes. The backend's existing local
workflow runs on the host; a future containerized backend would need a
network-reachable Mailpit service hostname rather than `localhost`.

If Mailpit cannot start, run `.\scripts\Mailpit.ps1 -Action Status` and check
whether another process owns ports 1025 or 8025. If the backend cannot connect,
confirm it is running with the `dev` profile and that Mailpit is listening on
1025. SMTP delivery failures are logged with the user ID and exception type
only; message bodies, recipients, and activation/reset links are not logged.

The local datasource targets the existing `jdbc:mysql://localhost:3306/bingo`
schema and never creates it. Set `SPRING_DATASOURCE_USERNAME` and
`SPRING_DATASOURCE_PASSWORD` in the ignored `.env`; no credentials are
defaulted. The DEV server binds to loopback. Development account seeding is disabled by
default; enabling it requires unique `DEV_ADMIN_*` and `DEV_PLAYER_*` values
in the ignored `.env`. Optional `DEV_PLAYER_TWO_*` and
`DEV_PLAYER_THREE_*` settings seed two additional players when each phone and
six-digit PIN pair is configured. Never use these development
settings for QA or production.

Admin/support accounts require a valid phone number. The backend sends a
single-use activation link that expires after 24 hours; the recipient chooses
the password. Activation emails are sent asynchronously after account
creation commits. If delivery fails, the account remains created with pending
activation and the failure is logged by the backend.
Production uses Flyway and Hibernate `validate`; it does not use development
seeding. See the [production deployment guide](../deployment/README.md) for
the protected runtime environment and secret setup.

## Automatic winning claim operations

The live draw sweep processes each eligible game session in its own transaction.
Session failures are persisted in `bingo_automatic_claim_sweep_failures` with
sanitized error codes, draw sequence, retry count, and UTC timestamps. Later
sweeps retry those sessions; successful processing resolves the stored failure
without changing claim idempotency or financial records. A cycle with any
session failure is shown as `DEGRADED` or `FAILED`, never as a successful cycle.

Admins can review evaluated/successful/failed session counts, claims created,
eligible claims still awaiting creation, incomplete closed-session sweeps,
oldest outstanding failure age, historical recovery backlog, draw sequence,
duration, and affected session details in **Admin → Scheduled Processes**.
The Admin System Health page raises a warning for outstanding failures and a
critical indicator after three consecutive failures for a session. These
operations views use bounded aggregates and at most 20 session details; they do
not run inside the live draw transaction or modify historical financial data.

## API, OpenAPI, and live draws

The checked-in [OpenAPI contract](openapi.json) is a documentation and fixture
snapshot. During local development the live contract is at
`http://localhost:8080/v3/api-docs`. Backend validation tests required API
operations, response definitions, schema references, and authentication directly
from that generated contract and fail when it differs from the checked-in
snapshot. Each contract test exports the current specification to
`target/surefire-reports/openapi-generated.json`, included in CI test artifacts.
Drift failures point to that artifact without dumping the full API JSON. Refresh
`openapi.json` when publishing an API documentation update by running
`OpenApiContractIntegrationTest` with `-DupdateOpenApi=true` against the
isolated Maven MySQL test database.
For read-only functional QA drift checks against the verified shared local
backend, run:

```powershell
.\scripts\qa\Compare-LocalOpenApiContract.ps1 -ParentRunId <parent-run-id>
```

It writes a run- and attempt-specific summary under the QA evidence directory
and never replaces the checked-in snapshot. Snapshot updates still require the
isolated Maven integration test above.
Admin consumes `/api/v1/admin/**` and `/api/v1/admin/support/**`; Player
consumes public auth/game/wallet/support operations.

The Admin-only player verification endpoints provide a manual outcome tracker:
`GET /api/v1/admin/player-verifications`,
`GET /api/v1/admin/players/{playerId}/verification/reviews`, and
`POST /api/v1/admin/players/{playerId}/verification/reviews`. They retain
status/reason history without identity documents or free-text evidence, and
verification state does not currently enforce account, gameplay, deposit, or
withdrawal restrictions. Use an approved external verification process until
a provider and jurisdiction-specific policy are configured.

Live draws use STOMP at `/ws` locally and `wss://<host>/ws` behind TLS. Send
the existing API JWT in the STOMP `CONNECT` frame's `Authorization` header
using the bearer-token form. Subscribe to
`/topic/session/{sessionId}/draws`; events include `id`, `sessionId`,
`sequenceNo`, `numberDrawn`, and `drawnAt`. The server persists each event
before delivery. Clients deduplicate by `id` or `sequenceNo` and recover missed
events with
`GET /api/v1/sessions/{sessionId}/draws?afterSequence={n}`. Clients must not
publish authoritative game events; authenticated, subscribe-only access and
the origin allowlist are enforced by the backend. Authenticated players can
also subscribe to `/topic/sessions` for committed session state changes; each
event contains the `sessionId` and new `state`, allowing clients to refresh the
public session list without polling. Automatic draws are 10 seconds apart;
after every tenth draw, the next interval is 20 seconds, then 10-second
intervals resume. Scheduler checks run every second to honor that timing.

## Security and operations

- Public registration creates only `PLAYER` accounts. Administrative roles
  cannot be assigned through public registration.
- Password/PIN hashes and JWT secrets are never returned by the API. Login
  attempts are rate-limited with shared MySQL-backed counters.
- Only health, environment, and bean Actuator endpoints are exposed over HTTP.
  Health responses omit diagnostics; the other endpoints require ADMIN and
  environment values are masked.
- Production datasource TLS uses `sslMode=VERIFY_IDENTITY`. The deployment
  installs the AWS CA bundle into a Java truststore without disabling hostname
  verification.
- Previous source revisions contained predictable development/E2E fallback
  credentials. Treat any value reused outside disposable local environments
  as compromised: rotate affected passwords/PINs/secrets, invalidate sessions,
  and review access logs. Removing current-source fallbacks does not remove
  secrets from Git history.

## Troubleshooting and application logs

The backend writes to the console (`stdout`/`stderr`) and to a rolling log file.
When launched with `deployment/deploy-local.sh`, the file is
`bingo-backend/logs/bingo-backend.log`; `mvn spring-boot:run` uses
`logs/bingo-backend.log` relative to the backend module. Set `LOG_FILE` to
choose another path. Production writes to `/opt/bingo/logs/bingo-backend.log`
(the test deployment uses its matching `/opt/bingotest/logs` directory). The
systemd journal remains available with `journalctl -u bingo-backend`.

The app rotates files at 10 MB, retains 14 archives, and caps total log-file
storage at 1 GB. Override these limits with `LOG_FILE_MAX_SIZE`,
`LOG_FILE_MAX_HISTORY`, and `LOG_FILE_TOTAL_SIZE_CAP`.

Local logs use readable timestamped lines. The `prod` profile emits structured
Logstash-compatible JSON to the console and file. Both formats include service,
environment, severity, and correlation ID. Request records add operation,
outcome, method, sanitized route, status, and duration. Successful API reads
and writes are INFO so ordinary business requests are searchable at the
production default level; preflight OPTIONS requests remain DEBUG. Committed
service mutations are INFO; rejected requests and recoverable conflicts are
WARN; unexpected failures are ERROR. Health polling and individual WebSocket
frames are not logged. INFO request logging increases production log volume;
route and status fields are bounded and exclude query strings and bodies.

Configure levels with `LOG_LEVEL_ROOT` and `LOG_LEVEL_APP` (both default to
`INFO`). Hibernate SQL and bind-value logging default to `OFF`; the optional
`LOG_LEVEL_HIBERNATE_SQL` and `LOG_LEVEL_HIBERNATE_BIND` settings are intended
for short-lived local diagnostics and must remain off in production. Do not
enable SQL/bind logging or DEBUG/TRACE in production. Never put credentials,
tokens, or request bodies in a log-level override or support bundle.

To follow one request, send an optional `X-Correlation-Id` containing 1–64
ASCII letters, digits, `.`, `_`, `:`, or `-`. The server replaces invalid IDs
with a UUID and returns the accepted/generated value in the same response
header. Search the console/journal for that exact value. Async email work
inherits the request ID; background draw sweeps use a separate generated
`job-…` correlation ID. Financial `Idempotency-Key` values are separate and
are never logged.

Sanitized examples:

```text
2026-11-11T14:04:12.218-05:00 level=INFO service=bingo-backend env=dev correlationId=req-91 "operation"="WalletService.transfer" "outcome"="committed" "operationId"="9b2…" "actorId"=42 "entityId"=881 "durationMs"=37 - Business operation committed
2026-11-11T14:04:12.220-05:00 level=WARN service=bingo-backend env=dev correlationId=req-91 "operation"="authentication" "outcome"="rejected" "errorCode"="AUTH_INVALID_CREDENTIALS" - Request rejected
2026-11-11T14:04:12.224-05:00 level=ERROR service=bingo-backend env=dev correlationId=req-92 "operation"="http_request" "outcome"="failed" "route"="/api/v1/wallet/transfers" "failureType"="DataAccessResourceFailureException" - Unhandled request failure
2026-11-11T14:04:22.000-05:00 level=ERROR service=bingo-backend env=dev correlationId=job-31f… "operation"="game_live_draw_sweep" "outcome"="failed" "job"="scheduled" "failureType"="DataAccessException" - Scheduled draw sweep failed
```

For login problems, search the request ID for `operation=authentication` or
`login_rate_limit`; logs intentionally omit the submitted identity. For
database failures, start with the request's `failureType` and original stack
trace, then check `/actuator/health` and the database/service journal without
printing connection properties. For wallet or other financial changes, find
the `Business operation committed` record and its internal `operationId`; it
is emitted only after commit. Replayed idempotent requests log `outcome=replay`
without the idempotency key. For scheduled jobs, search the generated `job-…`
correlation ID and `operation=game_live_draw_sweep`; successful sweeps are
logged only when they commit one or more draws.

The application does not rotate files or ship logs to a central service.
Production aggregation, access controls, retention, alerting, and clock
synchronization remain deployment responsibilities. Durable business audit
records remain separate from these diagnostic logs.

## Integration-test safeguards

Database-backed Maven integration tests use only the separately disposable
`bingo_qa_maven_test` schema and `BINGO_MAVEN_MYSQL_URL`,
`BINGO_MAVEN_MYSQL_USERNAME`, and `BINGO_MAVEN_MYSQL_PASSWORD`. The local guard
requires loopback MySQL port 3306, the exact catalog and scoped
`bingo_qa_maven_runner` account, disabled database auto-creation, and no
cross-schema grants. Synthetic financial tests additionally require the
explicit `BINGO_MAVEN_SYNTHETIC_FINANCIAL_TESTS_ENABLED=true` opt-in in the
isolated test job.

Migration V27 creates MySQL triggers. When binary logging is enabled, MySQL
8.0.36 requires `log_bin_trust_function_creators=1` for these trigger
definitions. On a verified, dedicated, nonproduction local test server, a
MySQL administrator can persist the setting with:

```sql
SET PERSIST log_bin_trust_function_creators = 1;
SELECT @@global.log_bin, @@global.log_bin_trust_function_creators;
```

`SET PERSIST` requires `SYSTEM_VARIABLES_ADMIN` (or the deprecated `SUPER`)
privilege and takes effect immediately. This is a server-wide setting: confirm
the instance is not shared or production and check its bind address and firewall
rules before changing it. Do not disable binary logging or grant `SUPER` to the
Maven runner. A loopback JDBC URL alone does not prove that the MySQL server is
local-only.

Do not point Maven tests at `bingo`, persistent `bingo_qa`, or Android/Admin
`bingo_qa_test`. The test suite includes cleanup and a Flyway recovery test
that calls `clean()`. Verify the isolated target and source guard, as well as
the server-wide trigger prerequisite, before running database-backed Maven
tests. The reward integration test loads the current full JPA entity model, so
its guarded Maven schema must match the current common/test migration baseline
(V172 for this source tree); a historical V52 schema is not compatible with
tables and mappings introduced later. The guard validates without migrating;
schema changes must follow the approved QA migration procedure. See the
[guarded E2E runbook](../docs/qa/platform-e2e-runbook.md) and
[current blockers](../docs/qa/qa-blockers-and-approvals.md).

Automatic winning claim scheduler isolation, evaluation checkpoints, query-count
baseline, and pending load-test coverage are documented in the
[automatic claim performance note](../docs/engineering/automatic-claim-performance.md).
