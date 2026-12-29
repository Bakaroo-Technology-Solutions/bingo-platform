# Guarded Real E2E Runbook

Functional completion requires the actual applicable client UI, Spring Boot
API, and authorized isolated MySQL state. Unit, widget, analyzer, mocked API,
and static checks are supplemental; they do not prove a real cross-system
scenario.

**Latest recorded readiness run:** `QA_PLATFORM_20261229_085023` reports
`FAIL` for full-platform acceptance. MySQL port 3306 is wildcard-bound (`::`),
so the preflight withheld database identity/grant/Flyway queries and did not
start the backend. Both allocated emulators are responsive; the local Gateway
build, Admin/Website services, and Player/Gateway runtime destinations remain
unverified. See the [current scenario matrix](platform-e2e-scenario-matrix.md)
and [run-specific machine-readable readiness report](evidence/platform-e2e-runs/QA_PLATFORM_20261229_085023/readiness.json).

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
        Set-Item -Path "Env:\$($matches[1])" -Value $matches[2].Trim().Trim('"').Trim("'")
    }
}
```

The tracked `bingo-player/e2e-secrets.example.json` uses legacy
`BINGO_E2E_PRIMARY_*` names and does not satisfy the guarded Player runner's
current `BINGO_QA_PLAYER_001_*` configuration; do not copy it unchanged.
`bingo-admin/.env.example` contains placeholders only. Never put credential
values in command arguments, output, evidence, or this registry.

Use the normal Windows profile that owns the Android SDK and emulator. Before
any runner:

1. Verify the source and worktree:

   ```powershell
   git rev-parse HEAD
   git -C bingo-backend status --short
   Import-Module .\scripts\qa\AndroidTestBackendPolicy.psm1 -Force
   Get-AndroidTestBackendSourceFingerprint -RepositoryRoot (Get-Location).Path
   ```

2. Use the existing guarded launcher; do not start a backend manually:

   ```powershell
   .\scripts\qa\Start-AndroidTestBackend.ps1
   ```

   It validates the fixed `127.0.0.1:3306/bingo_qa_test` target, authenticated
   identity/grants, Flyway version, source fingerprint, and `android-test`
   settings. It must refuse startup on a source/database migration mismatch.
   Do not migrate, clean, weaken guards, or change schemas to get past it.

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
`android-test` backend on `127.0.0.1:3306/bingo_qa_test`, with secure local
password entry. It does not authorize Maven tests, another schema, persistent
QA, a verification clone, shared services, or production. Verify the effective
catalog and authenticated account at runtime; a profile name alone is not
proof of isolation.

The separate Maven profile uses `BINGO_MAVEN_MYSQL_*` and
`bingo_qa_maven_test`. Do not load `BINGO_TEST_MYSQL_*` for Maven. The Maven
suite contains broad fixture cleanup and `A00FlywayUpgradeRecoveryIntegrationTest`
calls Flyway `clean()`, so never aim it at `bingo`, `bingo_qa`, or
`bingo_qa_test`. See [backend integration-test safeguards](../../bingo-backend/README.md).

## Local preflight and read-only database verification

Run the preflight before any local application interaction:

```powershell
.\scripts\qa\Test-LocalQAEnvironment.ps1 -RequestedScope FullPlatformAcceptance -OutputFormat Both
```

The script writes a new run-specific `readiness.json` under
`docs/qa/evidence/platform-e2e-runs/`. `-RequestedScope` may select
`Infrastructure`, `Backend`, `Admin`, `Website`, `Player`, `Gateway`,
`FinancialScenarios`, `ExternalProviderScenarios`, or
`FullPlatformAcceptance`. The process exit code and requested-scope status
reflect only that scope's prerequisites; unrelated blocked scenarios remain
visible in the report. The preflight does not start services, install software,
reboot emulators, alter database state, or overwrite existing evidence.
Player and Gateway scopes also require runtime destination evidence: Player
needs a current guarded Android integration run that confirms the loaded API
and WebSocket destinations, and Gateway needs the foreground local-debug app's
runtime diagnostics to show its local emulator host. A package name or static
build configuration alone does not satisfy either runtime gate.

The Website does not depend on database readiness. Validate it independently
with the repository-pinned Node.js executable, then start only on loopback:

```powershell
npm run check
npm run build
npm run dev -- --host 127.0.0.1 --port 4321
```

The Payment Gateway localDebug Gradle runtime accepts JDK 17 or JDK 25 after
the localDebug unit tests, lint, and APK assembly have passed. Java source and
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

The Maven guarded runner also selects the Flyway `script` column. The verifier
requires the exact schema and authenticated username/host, server port 3306,
`CURRENT_ROLE() = 'NONE'`, and grants limited to `USAGE ON *.*` plus
`SELECT ON` that one exact schema. It rejects global or cross-schema grants,
write privileges, `GRANT OPTION`, role grants, and active roles. It checks every
Flyway history row for success, valid increasing installation ranks, source
version membership, nonempty SQL checksums, missing source migrations, and the
expected schema version. The functional backend's guarded startup retains
Flyway `validate-on-migrate=true`; with all source migrations already applied,
Flyway validates migration checksums before the backend becomes ready. The
read-only SQL check verifies that SQL checksums are present. The preflight and
guarded Maven runner additionally execute `ReadOnlyFlywayCompatibilityTest`,
which calls Flyway `validate()` with the same read-only identity and checks the
expected schema version; it does not call `migrate()` or create schemas. This
provides source-checksum compatibility without granting write access. The Maven
reward suite still disables application Flyway startup and separately requires
the V52 test contract.

The preflight also requires the local MySQL listener on port 3306 to be bound
only to `127.0.0.1` or `::1`; it withholds all database identity queries when
the listener is absent or wildcard/LAN-bound. The recorded local listener was
`::` (wildcard), so database checks are currently blocked. The exact proposed
local server configuration is `[mysqld]` with `bind-address=127.0.0.1`; a DBA
must approve and perform any configuration change and controlled restart.
The QA preflight does not edit MySQL configuration or restart the database.

The repository does not establish whether the two dedicated read-only accounts
already exist. No writable application or Maven test account is reused for
verification. A DBA may inspect account existence and grants using the
read-only statements in
[local read-only verification account proposal](approval/local-readonly-verification-accounts.sql).
That file's `CREATE USER` and `GRANT SELECT` statements are intentionally
commented out. If a new account is needed, execute only its exact-schema pair
after explicit approval, use the generated password directly in the approved
secret store, and set it only in the matching process-scoped variables. Do not
alter an existing account or grant without separate approval.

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
meet the [fixture constraints and approvals](qa-blockers-and-approvals.md#nonfinancial-claim-fixture-constraints).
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

See the [current scenario matrix](platform-e2e-scenario-matrix.md) for stable
cross-client IDs and the latest run status. Historical module results are not
promoted to current PASS.
