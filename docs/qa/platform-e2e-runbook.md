# Guarded Real E2E Runbook

Functional completion requires the actual applicable client UI, Spring Boot
API, and authorized isolated MySQL state. Unit, widget, analyzer, mocked API,
and static checks are supplemental; they do not prove a real cross-system
scenario.

**Latest readiness preflight retained in the repository:** `QA_PLATFORM_20261230_144157`
requested Admin scope and was `BLOCKED`. Its
[`FunctionalInfrastructure` scope was READY](evidence/platform-e2e-runs/QA_PLATFORM_20261230_144157/readiness.json),
including read-only verification of the functional QA schema at V172.
`MavenIntegrationTests` failed on a schema-version mismatch; Backend, Admin,
and Website runtime readiness were blocked, so no authenticated Admin flow
was attempted. `FullPlatformAcceptance` was not ready. The preflight is bound
to source commit `9b64fa31821b8c2722cb58c494c9fc79ba388f78` and fingerprint
`A7BA6409924B0032339917F53D585164464E45F3F5B70FDEFB0E597B17546715`.
Compare both values with the current checkout before using the result; it is
not current-source certification or connected E2E acceptance. See the
[readiness report](evidence/platform-e2e-runs/QA_PLATFORM_20261230_144157/readiness.json),
[remediation report](evidence/platform-e2e-runs/QA_PLATFORM_20261230_144157/remediation-report.md),
and [run manifest](evidence/platform-e2e-runs/QA_PLATFORM_20261230_144157/run-manifest.json).

## Four-agent ownership and handoff

Use the maintained ownership matrix and handoff contract in
[QA_AGENTS_README.md](QA_AGENTS_README.md). The QA Orchestrator establishes the
shared run/source/artifact baseline, performs safe common preflight once,
assigns unique scenarios and checkpoints, and consolidates results. Application
QA owns actual Admin, Website, Player and Payment Gateway interaction;
Backend & Integration QA owns APIs, persistence, migrations, jobs, WebSockets
and backend regression; Financial, Security & Assurance QA retains separate
financial, security, independent critical-defect regression and release gates.

Preflight reuse is valid only while relevant environment identities remain
unchanged. Do not assume component lanes can run concurrently: serialize
shared browsers, emulators, identities, fixtures, databases and mutable game or
financial state. The Orchestrator cannot override a mandatory failed or
unverified financial, security, regression or release gate. The source
scenario matrices retain historical results; the owner map does not certify
them for a current run.

## Database boundaries and safety

| Target | Permitted purpose | Restrictions |
|---|---|---|
| `bingo` | Local development only | Not functional QA or destructive integration tests. |
| `bingo_qa` | Persistent historical QA data | Read-only comparisons only; preserve existing records. |
| `bingo_qa_test` | Local guarded Android/Admin functional E2E | Verify exact local host, port, schema, runtime account, grants, and Flyway version. Player ticket purchases use the normal production path. Never reset or clean it. |
| `bingo_qa_maven_test` | Destructive Maven integration tests | Dedicated disposable schema/account only. Verify the exact target and guard before each run. Migration V27 also requires the persistent MySQL trigger setting described in the [backend safeguards](../../bingo-backend/README.md); verify the server is dedicated and nonproduction before changing that server-wide setting. |

## Ignored local runner configuration

Keep test credentials only in Git-ignored local files:

- Backend connection: `bingo-backend/.env.test`.
- Player runner: `bingo-player/e2e-secrets.json`, with
  `BINGO_QA_PLAYER_001_PHONE` and `BINGO_QA_PLAYER_001_PIN`.
- Admin runner: `bingo-admin/.env.qa`, with `BINGO_E2E_ADMIN_EMAIL` and
  `BINGO_E2E_ADMIN_PASSWORD`. The guarded Admin script expects those two values
  in the current PowerShell process; it does not load `.env.qa` itself.

To load only the Admin variables without echoing their values:

```powershell
foreach ($line in Get-Content .\bingo-admin\.env.qa) {
    if ($line -match '^\s*(BINGO_E2E_ADMIN_EMAIL|BINGO_E2E_ADMIN_PASSWORD)=(.*)\s*$') {
        $null = Set-Item -Path "Env:\$($matches[1])" -Value $matches[2].Trim().Trim('"').Trim("'")
    }
}
```

The tracked `bingo-player/e2e-secrets.example.json` uses legacy
`BINGO_E2E_PRIMARY_*` names and does not satisfy the guarded Player runner's
current `BINGO_QA_PLAYER_001_*` configuration; do not copy it unchanged.
`bingo-admin/.env.example` contains placeholders only. Never put credential
values in command arguments, output, evidence, or this registry.

### Local synthetic credential policy: authorized application authentication

The platform owner has authorized QA agents to use synthetic Admin, Player,
and Payment Gateway credentials from the ignored local files above for
automated authentication, authenticated sessions, logout, account switching,
and positive/negative authentication scenarios. No renewed approval is needed
for routine authentication at verified local destinations: Admin
`http://127.0.0.1:5174`, Backend `http://127.0.0.1:8080`, Website
`http://127.0.0.1:4321`, the selected Player emulator's approved local
API/WebSocket route, and Gateway `http://10.0.2.2:8080`. This does not
authorize real or remote credentials, database administrator authentication,
financial posting, real notifications, external providers, or unapproved
database mutations.

Verify the fresh preflight and exact destination before entering any
credential. MCP arguments are visible in interaction records. Before putting
a password, PIN, token, or enrollment credential in an MCP tool argument,
verify that specific tool/server's credential handling and retention,
including arguments, logs, traces, screenshots, and telemetry. If that cannot
be verified, do not send credentials through MCP; use a local Playwright,
Flutter, or Appium runner that loads the ignored file in-process and operates
the actual local UI. If no such safe path exists, mark the credentialed case
BLOCKED. Never capture or retain credential-entry screens with values present,
and redact logs, screenshots, traces, and reports. Database administrator
authentication stays interactive; DPAPI-protected database verification
credentials remain unchanged.

Use the normal Windows profile that owns the Android SDK and emulator. Before
any runner:

1. Verify the source and worktree:

   ```powershell
   git rev-parse HEAD
   git -C bingo-backend status --short
   Import-Module .\scripts\qa\AndroidTestBackendPolicy.psm1 -Force
   Get-AndroidTestBackendSourceFingerprint -RepositoryRoot (Get-Location).Path
   ```

2. Use one parent QA run ID for the entire coordinated session. The
   `Test-LocalQAEnvironment.ps1` run creates the source-bound run manifest and
   readiness evidence. Start/reuse the backend only from a fresh report whose
   `FunctionalInfrastructure` scope is `READY` and whose source baseline
   matches that manifest:

   ```powershell
   .\scripts\qa\Start-AndroidTestBackend.ps1 -RunId $ParentRunId
   ```

   It validates the fixed `127.0.0.1:3306/bingo_qa_test` target, authenticated
   identity/grants, Flyway version, source fingerprint, and `qa` / `local-functional`
   settings. The functional lane disables both global scheduling switches and every
   state-changing job by default; startup verifies the effective per-job
   settings, local SMTP sink, financial controls, and source/artifact identity.
   The single game-sweep loop has separate controls for live draws, scheduled
   session starts, and policy activation. Do not enable a job for ordinary
   functional QA. A specifically authorized isolated scheduler scenario must
   set both global switches, name the exact parent run and isolated database,
   and provide an allowlist equal to the enabled job set; missing or
   contradictory settings fail closed.

   The launcher serializes lifecycle operations, reuses only a fully verified
   backend for the same parent run, and refuses startup on a source/database
   migration mismatch. A different run's listener may be stopped only by
   passing its exact run ID as `-RestartOwnedRunId` after verifying the live
   PID, owner, executable, listener, profile, schema, artifact, logs, health,
   and current functional database readiness. For a stop without replacement,
   use `-StopOnly` with a fresh source-bound parent run and the exact
   `-RestartOwnedRunId`; the launcher records stop-only evidence and exits
   without building or starting another backend. Never use a historical PID
   or restart a listener whose identity cannot be verified.

   Specialist attempts use separate attempt IDs under the parent run and must
   verify that same backend identity. They must not start, stop, or replace the
   shared backend. Preserve run manifests, readiness reports, and backend
   identity evidence; resume with a new attempt ID rather than overwriting
   prior evidence.

3. Proceed only when fresh evidence confirms the exact runtime identity,
   expected local account scope, current Flyway version, and isolated backend
   on `127.0.0.1:8080`. Confirm scheduler configuration and the runtime database
   identity. Player ticket purchases use the same path as production.

4. Capture read-only before/after state for the authorized scenario. Use only
   approved existing accounts/fixtures; retain run-owned records. Never print
   credentials or delete/reset historical records.

### Local identity exceptions

The owner-approved local functional-QA policy accepts `ALL PRIVILEGES` only on
the local `bingo_qa_test` schema; do not change that grant or allow cross-schema
access. The machine-local MySQL `root` exception is limited to the guarded
`qa` / `local-functional` backend on `127.0.0.1:3306/bingo_qa_test`, with secure local
password entry. It does not authorize Maven tests, another schema, persistent
QA, a verification clone, shared services, or production. Verify the effective
catalog and authenticated account at runtime; a profile name alone is not
proof of isolation.

The separate Maven QA lane uses `BINGO_MAVEN_MYSQL_*` and
`bingo_qa_maven_test`. Do not load `BINGO_TEST_MYSQL_*` for Maven. The Maven
suite contains broad fixture cleanup and `A00FlywayUpgradeRecoveryIntegrationTest`
calls Flyway `clean()`, so never aim it at `bingo`, `bingo_qa`, or
`bingo_qa_test`. See [backend integration-test safeguards](../../bingo-backend/README.md).

## First-time functional QA schema bootstrap

The normal guarded backend launcher intentionally refuses a missing schema or
pending migration. When the owner has explicitly authorized first-time creation
of `bingo_qa_test`, use the separate guarded bootstrap from the normal
interactive Windows user's PowerShell session:

```powershell
.\scripts\qa\Initialize-AndroidTestQaDatabase.ps1
```

This one-time procedure verifies that the MySQL80 service and its sole listener
are the local `127.0.0.1:3306` instance, that `bingo_qa_maven_test` already
exists, that `bingo_qa_test` does not exist, and that every existing schema is
preserved. It verifies the configured `bingo_qa_test_runner` account before
DDL; that account must already have only `USAGE ON *.*` and the existing
``ALL PRIVILEGES ON `bingo\_qa\_test`.*`` grant, with no roles, cross-schema
access, or `GRANT OPTION`. It does not create or alter accounts or grants. The
administrator password is requested only through masked `Read-Host`; the
application password comes only from ignored `bingo-backend/.env.test` and is
passed to child processes through process-scoped environment values.
The bootstrap also checks MySQL's binary-log/trigger-creator compatibility
before creation; it refuses a V27-incompatible server and never changes
`log_bin_trust_function_creators` or any other server-wide setting.

Only a missing `bingo_qa_test` is created, with `utf8mb4` /
`utf8mb4_0900_ai_ci`. The procedure builds the checked-out backend with the
already-installed JDK 25, runs Flyway against only the common and test
migration locations with `clean` and schema creation disabled, and requires
successful complete migration history plus a successful Hibernate
`validate` startup. External notifications, financial simulation/posting,
runtime identity reporting, and fixture bootstrap remain disabled. It does not
start an HTTP listener or seed accounts. Run-specific local logs are retained
under ignored `test-results/qa-runs/`; credential values are not written to
logs or reports.

If a prerequisite fails before `CREATE DATABASE`, no database change is made.
If Flyway or Hibernate validation fails after creation, the new schema and all
migration history are retained for diagnosis; the script does not clean,
repair, drop, retry, or recreate it, and a second first-time invocation refuses
the now-existing schema. Stop and follow an explicitly approved DBA recovery
procedure rather than bypassing the normal launcher.

## Resume an existing empty functional QA schema

Use this separate mode only when `bingo_qa_test` already exists and is intended
to be initialized in place. The procedure never creates, drops, truncates, or
recreates the database and never runs Flyway repair. It verifies the approved
character set/collation and checks `information_schema` for tables/views,
routines, triggers, and events; any existing object stops the procedure before
application authentication or Flyway. It also confirms the full non-system
schema inventory is unchanged before and after migration.

After the focused bootstrap policy tests and clean-process production entry
point integration tests pass, run this from the normal interactive Windows
user's PowerShell session:

```powershell
.\scripts\qa\Initialize-AndroidTestQaDatabase.ps1 -ResumeEmptySchema
```

The procedure preserves the existing `bingo_qa_test_runner` account,
credentials, grants, and schema; it does not require global `CREATE`
privileges. Spring Boot is explicitly configured for the local
`bingo_qa_test` datasource and pins Flyway's schema/default schema to that
database, with schema creation and cleanup disabled and Hibernate in
`validate` mode. It applies only the repository's common and test Flyway
migrations, then verifies complete migration history and Hibernate validation.
It retains the database and logs on failure. It does not change
`log_bin_trust_function_creators`; if the verified server settings are
incompatible with repository migrations, it stops for DBA review rather than
changing a global setting.

### Interactive DBA grant review and remediation

The procedure is an approval worksheet, not an automatic privilege repair.
No grants or passwords are changed by the review. First verify the same local
MySQL80 instance and open a normal interactive client that prompts for the DBA
password:

```powershell
mysql.exe --no-defaults --protocol=TCP --host=127.0.0.1 --port=3306 --user=root --password --database=mysql
```

Run the read-only statements in
[local-qa-grant-remediation.sql](approval/local-qa-grant-remediation.sql).
Confirm `partial_revokes` is still `0`, inspect only the three named QA
accounts, and run each generated `SHOW GRANTS` command for an account row that
exists. Any global grant, role grant, grant option, unexpected database,
unexpected host, or broader wildcard (including `bingo_qa_%`) is a hard stop:
do not run the repair templates; have the DBA review the full exact scope
because changing it could affect access beyond the intended schema.

If and only if a `SHOW GRANTS` row for one of these dedicated accounts shows
the exact unescaped target pattern `bingo_qa_test` or
`bingo_qa_maven_test`, and the DBA approves correcting that account's pattern,
execute the matching `REVOKE` and escaped `GRANT` templates in the worksheet
one statement at a time. Do not edit `mysql` grant tables, change
`partial_revokes`, alter account passwords, create/replace existing accounts,
or touch any other database/account. Re-run `SHOW GRANTS` and the read-only
QA provisioning/preflight checks before proceeding. If the observed grant
scope does not exactly match a template, stop for a separately reviewed
procedure.

After a successful first-time migration, provision/reuse the separately
approved read-only verifier accounts and load their DPAPI-protected credentials
in the same PowerShell process that will run the preflight and backend:

```powershell
.\scripts\qa\Initialize-LocalQaReadOnlyAccounts.ps1
.\scripts\qa\Import-LocalQaReadOnlyCredentials.ps1
.\scripts\qa\Test-LocalQAEnvironment.ps1 -RequestedScope FunctionalInfrastructure -OutputFormat Both
```

Proceed to guarded startup only when the infrastructure scope is `READY`;
pass the parent run ID from the readiness report, then use
`.\scripts\qa\Start-AndroidTestBackend.ps1 -RunId $ParentRunId -ProvisionAndroidTestFixtures`
only if the ignored Player and Admin fixture files are present and the
create-only synthetic fixture operation is authorized. Run a fresh readiness
preflight after startup to establish current backend identity and health.

## Local preflight and read-only database verification

Run the preflight before any local application interaction:

```powershell
.\scripts\qa\Test-LocalQAEnvironment.ps1 -RequestedScope FullPlatformAcceptance -OutputFormat Both
```

The script writes a new run-specific `readiness.json` under the Git-ignored
`test-results/qa-runs/<RUN_ID>/`. `-RequestedScope` may select
`FunctionalInfrastructure`, `MavenIntegrationTests`, `Infrastructure`,
`Backend`, `Admin`, `Website`, `Player`, `Gateway`, `FinancialScenarios`,
`ExternalProviderScenarios`, or `FullPlatformAcceptance`. The process exit code and requested-scope status
reflect only that scope's prerequisites; unrelated blocked scenarios remain
visible in the report. `FunctionalInfrastructure` is the guarded
local-functional QA startup scope; it requires the local MySQL listener/service,
functional DB V172/checksum compatibility, pinned functional QA datasource,
backend JDK 25, loopback and notification safeguards, but not Maven DB
readiness. Authentication checks run only for the selected `Admin`,
`Player`, or `FullPlatformAcceptance` scope; infrastructure-only preflights
never submit configured application credentials. `MavenIntegrationTests`
remains separately gated on the Maven database. The preflight does not start services, install software,
reboot emulators, alter database state, or overwrite existing evidence.
Keep this run-level readiness record at the run root. Specialist reports,
inventories, logs, screenshots and checkpoints use the component-specific
subdirectories defined in
`.github/instructions/qa-common.instructions.md`; do not place routine run
output under `docs/qa/evidence/`.
Player readiness requires a current guarded Android integration run that
confirms the loaded API and WebSocket destinations. Gateway runtime
configuration and Gateway API connectivity are separate readiness results.
Run-specific Mobile MCP or instrumentation evidence may corroborate
configuration only when its run ID, source commit/fingerprint, emulator serial,
and installed APK hash match. A separate request from the selected emulator
verifies API reachability; configuration evidence never implies connectivity,
enrollment, or heartbeat readiness.

The Website does not depend on database readiness. Validate it independently
with the repository-pinned Node.js executable, then start only on loopback:

```powershell
npm run check
npm run build
npm run dev -- --host 127.0.0.1 --port 4321
```

The Payment Gateway qaDebug Gradle runtime accepts JDK 17 or JDK 25 after
the qaDebug unit tests, lint, and APK assembly have passed. Java source and
target compatibility and the Kotlin JVM target remain 17; CI's broader matrix
continues to use JDK 17.

Database verification requires dedicated process-scoped
`BINGO_QA_READONLY_MYSQL_*` and `BINGO_QA_MAVEN_READONLY_MYSQL_*` variables.
The verifier connects through MySQL TCP to `127.0.0.1:3306`, selects the exact
target schema, and runs these statements using only that read-only account:

```sql
SELECT DATABASE(), CURRENT_USER(), @@hostname, @@port, CURRENT_ROLE();
SHOW GRANTS FOR CURRENT_USER();
SELECT COALESCE(version,''), success, COALESCE(checksum,''),
       installed_rank, type
FROM flyway_schema_history
ORDER BY installed_rank;
```

The read-only verifier executes exactly the identity, grant, and complete
Flyway-history queries shown above for each configured lane. It requires the
exact schema and authenticated username/host, server port 3306,
`CURRENT_ROLE() = 'NONE'`, and grants limited to `USAGE ON *.*` plus
`SELECT ON` that one exact escaped-literal schema identifier. With the verified
`@@GLOBAL.partial_revokes = 0`, any grant pattern with unescaped underscores
is treated as potentially matching other schemas and rejected. It rejects
global or cross-schema grants, write privileges, `GRANT OPTION`, role grants,
and active roles. It checks every
Flyway history row for success, valid increasing installation ranks, source
version membership, nonempty SQL checksums, missing source migrations, and the
expected schema version. The functional backend's guarded startup retains
Flyway `validate-on-migrate=true`; with all source migrations already applied,
Flyway validates migration checksums before the backend becomes ready. The
read-only SQL check verifies that SQL checksums are present. The preflight and
guarded Maven runner additionally execute `ReadOnlyFlywayCompatibilityTest`
with the same process-scoped identity. It configures Flyway with schema
creation disabled and `clean` disabled, calls `validate()` and `info()`, and
checks the expected schema version; it does not call `migrate()` or create
schemas. The Maven guarded runner also reads Flyway's `script` column. The current reward suite loads the complete backend entity model, including
tables introduced after V52. Its guarded compatibility contract is the current
source schema V172; V52 is a historical contract and is not sufficient for this
checkout. Keep Maven integration readiness separate from functional startup:
`FunctionalInfrastructure` does not require the Maven lane, while
`MavenIntegrationTests`, overall `Infrastructure`, and
`FullPlatformAcceptance` continue to require Maven readiness.

The preflight requires exactly one listener on `127.0.0.1:3306` and verifies
that its owning `mysqld.exe` process is either the running `MySQL80` service
process or its direct child, and that the service command identifies an
existing active defaults file. It withholds all database identity, grant, and
Flyway queries unless these checks pass. Current verification found listener
PID `16712` as a direct child of `MySQL80` service PID `37580`; the service
uses `C:\ProgramData\MySQL\MySQL Server 8.0\my.ini`, which specifies
`bind-address=127.0.0.1`. The local MySQL target and listener binding are
verified, but account existence, grants, authenticated identities, roles,
schemas, and Flyway history remain unverified because dedicated credentials
are not configured and no administrator password was entered. Two existing
loopback connections were observed; no process, connection, database,
service, or configuration was changed. The QA preflight does not edit MySQL
configuration or restart the database.

The dedicated accounts are `bingo_qa_functional_ro@127.0.0.1` for
`bingo_qa_test` and `bingo_qa_maven_ro@127.0.0.1` for
`bingo_qa_maven_test`. No writable application or Maven test account is reused
for verification. Under the owner-approved local scope, run
`.\scripts\qa\Initialize-LocalQaReadOnlyAccounts.ps1` from the normal
interactive PowerShell session. It verifies the MySQL80 service, executable,
active defaults file, loopback listener, exact schemas, existing grants, and
authenticated verifier identities. Administrator and existing-account
passwords are requested only through masked `Read-Host -AsSecureString`
prompts. The script creates only absent exact accounts with MySQL-generated
passwords and the escaped-literal schema-scoped `SELECT` grant. It validates the
generated result's exact `User` and `Host` fields and its password plus optional
authentication-factor field, then DPAPI-protects the credential before issuing
the grant. If protection, granting, or verification fails after account
creation, the account and any protected credential are retained for inspection;
the script never deletes/recreates the account, resets an existing password, or
changes an existing account grant.

The initializer uses the discovered `mysql.exe` with separate native argument
values and supplies the masked password only in the client process environment,
never in command-line arguments. To avoid inheriting a user's saved MySQL login
path, it points `MYSQL_TEST_LOGIN_FILE` at a unique absent path; it does not
create a temporary credential file. This works with the installed MySQL 8.0
client, which does not recognize `--no-login-paths`. On client/query failures,
the initializer reports the exit code and sanitized MySQL error/SQLSTATE without
printing passwords or query output.

New credentials are protected using the current Windows user's DPAPI and stored
under `%LOCALAPPDATA%\BingoPlatform\QA\local-readonly-mysql.json`. For each
later session, run `.\scripts\qa\Import-LocalQaReadOnlyCredentials.ps1` in the
same PowerShell process that will run the preflight and guarded launcher. It
sets only the six process-scoped verifier variables and writes no plaintext
credentials to `.env`, YAML, command arguments, logs, or reports. If an
existing account password is not already in the protected store, enter it at
the masked prompt; do not reset it as a shortcut. The DBA proposal remains
the source of truth for the permitted account and grant operations.

## Guarded client procedures

### Player Android

After the same preflight, run:

```powershell
$readiness = Get-Content '<run-specific readiness.json path>' -Raw | ConvertFrom-Json
$playerSerial = $readiness.deviceAllocation.playerSerial
.\scripts\qa\Invoke-AndroidPlayerFunctionalE2E.ps1 -PlayerSerial $playerSerial -UseLocalSyntheticFixtures
```

Use the serial selected in the same run's report and proceed only when the
Player execution prerequisites are `READY`. The runner builds/runs the real
Flutter app on that explicit emulator with API and WebSocket URLs set to
`127.0.0.1:8080` through a verified device-scoped ADB reverse tunnel. A package
name, debuggable flag, or tunnel alone does not establish the app's runtime
destination; retain the runner's actual local API/UI evidence for that
acceptance check. The guarded runner can create a uniquely named OPEN session
through the normal Admin API and retain it for the scenario. It does not insert
a ticket, purchase, debit a wallet, create a claim, or settle a prize. Fixture
credentials belong only in ignored local configuration.

### Admin Chromium

Run the scenario-specific guarded runner from normal VS Code PowerShell, for
example:

```powershell
.\scripts\qa\Invoke-AdminSessionSchedulingE2E.ps1
```

Load the two Admin values as shown in [local runner configuration](#ignored-local-runner-configuration);
do not put them on a command line or in logs. The runner starts its QA-mode
Vite server, uses real Chromium and the isolated backend, and reconciles the
created/cancelled session and audit records. Do not use an unguarded general
Playwright suite against a live database.

### Backend integration tests

Follow the [backend README](../../bingo-backend/README.md) for database-free
commands and the separately guarded Maven schema. If the disposable target or
account is missing or uncertain, do not run database-backed Maven tests.

## Prohibited financial and unsafe fixture scenarios

Player ticket purchases are permitted in the current QA schema and use the
normal production API path. Do not run deposits, wallet credits/adjustments,
transfers, prize settlement/payout, external payments, or
other synthetic financial posting without a separately provisioned and
explicitly approved financial test environment, approved fixtures,
idempotency/reconciliation controls, and read-only before/after checks.

Do not create a claim ticket by purchase: that path debits a wallet. Any future nonfinancial claim fixture must
meet the [fixture constraints and approvals](#nonfinancial-claim-fixture-constraints).
Never inject draw numbers or fabricate draw history.

The legacy [`scripts/run-local-e2e.ps1`](../../scripts/run-local-e2e.ps1)
defaults to the development backend, has no schema/account preflight, and
contains financial workflows. Do not use it against development, persistent
QA, shared, or production data, or describe a test-harness run as device E2E.

## Supplemental checks and completion

Safe database-free checks may be run independently:

```powershell
Push-Location bingo-admin; npm test; npm run lint; npm run build; Pop-Location
Push-Location bingo-player; flutter test; flutter analyze; Pop-Location
```

Report mocked/unit/widget/analyzer results as supplemental. A real E2E **PASS**
requires the applicable actual UI action, real API outcome, expected MySQL
persistence, authorization/negative behavior, and relevant before/after
invariants. Use **BLOCKED** for unmet environment, approval, isolation, or
fixture gates and **NOT RUN** when a scenario was not executed. A release
assessment remains NO-GO while critical scenarios are blocked or unrun.

### Nonfinancial claim fixture constraints

Any future fixture implementation must meet all of these conditions:

- Use a separate one-shot, non-web QA runner excluded from production
  artifacts. Do not add a public controller or browser-visible fixture route.
- Select only an explicitly allowlisted synthetic PLAYER and create its
  room/session through existing game services. Accept a run/scenario identifier,
  not arbitrary user, ticket, card, session, draw, or status values.
- Generate and validate cards with the production server-side generator.
  Never call financial purchase services; never create wallet debits,
  settlement, or financial journals.
- Record a fresh run UUID, operator, purpose, player/session/ticket IDs, creation
  time, and card-validation result in reviewed provenance/audit metadata.
  Do not claim existing rows have a run marker unless an approved migration
  adds one.
- Use the normal claim API, owner checks, session lock/state validator, pattern
  evaluator, idempotency, uniqueness, and audit path. The fixture tool must not
  insert claims or bypass claim validation. Do not approve claims in this test.
- Draws must use the ordinary server-selected draw service and cadence. Do not
  inject numbers, fabricate history, or relax timing rules; if no winner occurs,
  report the scenario as blocked.
- Require explicit Product/Security/DBA approval, a local-only opt-in and
  operator identity, exact `127.0.0.1:3306/bingo_qa_test` verification, current
  Flyway state, Hibernate `validate`, clean/migrations disabled, and all
  financial/scheduler flags off. No database migration or grant change is
  implicitly authorized.
- Capture read-only before/after reconciliation proving balances, transactions,
  deposits, accounting journals, entitlements, and unrelated retained records
  did not change. Never auto-delete fixtures; cleanup requires a separately
  approved, run-UUID-scoped procedure and retention policy.

The current local functional-E2E `ALL PRIVILEGES` exception is scoped to
`bingo_qa_test`; it does not itself approve a ticket fixture. Verify exact
runtime identity and cross-schema denial. The machine-local root exception is
only for the guarded `qa` / `local-functional` backend on that same fixed target and never
authorizes Maven, persistent QA, or production access.

See the [current scenario matrix](platform-e2e-scenario-matrix.md) for stable
cross-client IDs and the latest run status. Historical module results are not
promoted to current PASS.
