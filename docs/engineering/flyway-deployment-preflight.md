# Flyway deployment preflight

**Reviewed migrations:** V7, V54, V55, V56, V57, V58, V59, V60, V61, V62, V63, V64, V65, V66, V67 (latest verified in this checkout).
**Purpose:** read-only deployment checks and the guarded test procedure. These checks never infer actor mappings, rewrite references, or delete financial records.

## Migration findings

- **V7:** adds nullable `idempotency_records.actor_id` and a unique actor/key index, then requires unique operation IDs on legacy `payout_verification_records`. Existing idempotency rows receive no actor identity; populated payout rows have no operation IDs to backfill automatically. V7 is historical and must not be edited. Before V7, run `scripts/db/flyway-preflight-pre-v7.sql`; any payout rows require a lossless operation-ID remediation, and idempotency rows require an approved retention/replay policy and real actor mapping. Do not fabricate actors or discard rows.
- **V54:** normalizes completed transfer references with trim and uppercase. When legacy references collide, it keeps one value in the unique-indexed columns and sets the other normalized values to `NULL`; MySQL unique indexes allow multiple `NULL`s. Raw withdrawal rows remain, but those references were not all reserved by V54 alone.
- **V55:** makes `actor_id` non-null and adds an FK to `users`. Null and orphan actors block the migration. There is no safe mapping inferable from the key or response body alone; retain those rows until an owner approves reconciliation/retention.
- **V56:** creates a provider/reference reservation ledger and links historical completed withdrawal rows, including references V54 nulled. Missing references are preserved in a migration-issue queue. Collisions are marked ambiguous and remain reserved.
- **V57:** builds canonical reservation keys by removing punctuation/whitespace and uppercasing. Canonical collisions remain reserved as ambiguous; unnormalizable and missing references remain in the reconciliation queue. Its historical tables and audit links should not be removed as part of remediation.
- **V58:** aligns the provider/reference index with the current schema shape while retaining the existing reservation history.
- **V59:** removes retired legacy tables and fields, including payout verification records, from the current schema. Historical migrations remain unchanged. Its callback blocks unsafe references and legacy cash mappings before MySQL DDL.
- **V60:** binds deposits to receiving accounts while retaining prior deposit history.
- **V61:** adds maker-checker controls for withdrawal completion.
- **V62:** adds wallet withdrawal policies.
- **V63:** restores database-level separation of duties for deposit journals and records the statement-entry actor. A temporary-table preflight blocks the migration before persistent DDL when a non-synthetic journal cannot be linked to three distinct actors. It also creates an audited, one-time remediation record for pre-V60 claims missing a receiving account; never assign an account without a reviewed evidence reference.
- **V64:** creates the singleton database-backed Admin prize-settlement policy. It initializes paused because Flyway cannot verify the prior runtime environment value safely. Verify the environment gate and approved operational decision before enabling through Admin; production resume requires a second Admin. Existing historical migrations are unchanged.
- **V65:** adds positive daily withdrawal amount and request limits. It does not enforce non-overlapping effective date ranges at the database level; concurrent policy writes can still create overlapping enabled rows unless the application serializes them.
- **V66:** creates database-backed deposit maximum policies. Effective selection and fallback behavior remain application responsibilities.
- **V67:** disables AGENT-only users and removes all AGENT role links present during migration. It is a one-time cleanup and does not prevent later direct SQL or import from reintroducing the retired role.

## Forward controls proposed by the Dec 6 source review

No control migration is included in this review. V65 policy overlap validation reads enabled rows before insert/update without a serialization lock; two concurrent writes can each pass and leave overlapping policies. Runtime selection then picks the row with the latest effective date and ID, so the overlap can change the limits players receive. A candidate V68 could add a singleton coordination row (or equivalent per-policy lock) that every create/enable operation locks before checking the existing intervals. Before rollout, a read-only preflight must report overlaps and pause deployment for owner resolution; do not pick a winner or alter existing policy dates automatically.

V67 prevents legacy AGENT access only for the rows present during that migration. The supported API accepts only PLAYER, ADMIN, and SUPPORT roles, but `user_roles.role` has no database allow-list constraint; manual imports or direct writes can reintroduce AGENT. A candidate V68 could add a check constraint allowing only the three supported roles after a read-only preflight confirms zero unsupported rows. The migration should fail closed on any residual role and must not silently delete or translate user-role data. Keep the V59 AGENT_CASH callback guard separate: those are financial records and require financial-owner disposition, unlike V67's role-link cleanup.

## Read-only preflight

Run the pre-V7 SQL only against a schema at V6 or earlier. Run the current SQL only after V59. Use a read-only database account and a protected MySQL option file; do not put passwords in command-line arguments, checked-in files, or logs. The scripts return counts and migration metadata, not financial row details.

```sh
mysql --defaults-extra-file=/secure/path/read-only.cnf --database=bingo < scripts/db/flyway-preflight-current.sql
```

Use the matching isolated test schema when rehearsing; never repoint these checks at the regular local `bingo` datasource for upgrade testing. A preflight is evidence for triage, not authorization to automatically repair data. Stop deployment if the schema version is outside the selected script's stated range, a required table is missing, Flyway has failed migrations, V55 reports null/orphan actors, V57 historical links are missing, constraints are absent, references need reconciliation, or deposit journals are unbalanced.

V27 creates MySQL triggers. On a binary-logged MySQL server, a schema-scoped user without `SUPER`/`SYSTEM_VARIABLES_ADMIN` cannot create them when `log_bin_trust_function_creators` is disabled. Check that variable before an upgrade; do not weaken a live server's global setting to make a test pass. The isolated MySQL test instance must be provisioned with an approved setting or equivalent narrowly scoped administrative migration identity.

For a target before V7, do not fabricate operation IDs or assign idempotency actors without authoritative evidence. For V55 failures, preserve null/orphan rows and coordinate an explicit data-retention and remediation decision before retrying the migration.

## Guarded MySQL 8 verification

Integration tests inherit `MySqlIntegrationTest`, which verifies the exact loopback `bingo_qa_maven_test` catalog, dedicated `bingo_qa_maven_runner` identity, local MySQL port, no access to `bingo`, `bingo_qa`, or `bingo_qa_test`, and grants limited to the disposable schema. The upgrade test cleans only that guarded schema. Keep these checks enabled; do not set the CI disposable override locally or point `BINGO_MAVEN_*` at `bingo`.

Run through `scripts/ci/run-component-checks.mjs backend` so the local Maven environment is loaded and prevalidated. The suite includes fresh and V6-to-latest migration paths, a V13-to-latest populated-schema path, existing idempotency/deposit/withdrawal concurrency checks, double-entry journal assertions, and withdrawal reservation migration checks. MySQL is mandatory; H2 and mocks are not substitutes.

For deployment, `deployment/aws/flyway-deployment-checks.py pre-v59 <protected-env-file> --candidate-version 67` runs before service replacement. It prints sanitized aggregate counts for restrictive references, multi-role users, and AGENT_CASH rows split across entitlements and room/session prize snapshots. `deployment/aws/flyway-deployment-checks.py post-v59 <protected-env-file>` runs after health succeeds and checks migration history, legacy data, retired objects, and required current tables. The infrastructure component syntax gate compiles this Python entry point and runs `deployment/aws/tests/test_flyway_deployment_checks.py`.

After V64 is applied, the singleton row is paused in every environment. Confirm the applicable `APP_GAME_PAYOUTS_ENABLED` value from its protected GitHub Environment and compare it with the previously verified effective behavior. If settlement should remain enabled, an Admin resumes in QA or requests production resumption; a second Admin must approve in production. If either the prior state or intended decision is unknown, leave the policy paused until the owner explicitly enables it. The production deployment promotion check remains an independent requirement that `APP_GAME_PAYOUTS_ENABLED=true`.

Dump/restore rehearsal must use a separately confirmed disposable MySQL schema and restore the dump only to that same schema. Validate schema history/checksums and critical row counts before and after restore. Do not use a production or shared `bingo` schema. If `mysqldump`/`mysql` are unavailable or the protected disposable target cannot be verified, report this part blocked rather than claiming a rehearsal.

## Execution evidence (2026-12-04)

On the `remove-agent` checkout at `0c5ce6a342434ab9905b068a6c1fd865a4ad3ed6`, a new MySQL 8.0.36 server was initialized under ignored `.tmp/v59-disposable-mysql8/`, bound only to loopback port 3307, with binary logging and `log_bin_trust_function_creators=1` for V27. The `bingo_qa_maven_runner` account had privileges only on its disposable `bingo_qa_maven_test` schema. The original guarded run passed 11/11 tests before the recovery test was strengthened.

The strengthened `V59MigrationSafetyIntegrationTest` passed 6/6 tests. Its partial-failure case now dumps the synthetic V58 schema, confirms the dump is nonempty, induces partial V59 DDL, restores application tables and `flyway_schema_history`, checks the restored V58 success row and synthetic idempotency record, then upgrades successfully through V62. The full `A00FlywayUpgradeRecoveryIntegrationTest,V59MigrationSafetyIntegrationTest` run passed 11/11 tests, 0 failures, 0 errors, and 0 skipped. A00 covers the populated V13-to-latest upgrade and the current-schema dump/restore including `flyway_schema_history`. The V59 blocker tests use independent synthetic fixtures: one restrictive reference, one multi-role user, and one `AGENT_CASH` entitlement or prize snapshot in each blocking scenario. These are fixture counts, not counts from the failed shared development schema.

The disposable database was cleaned by the guarded test classes. Surefire reports are in `bingo-backend/target/surefire-reports/`; command output is in `.tmp/v59-disposable-mysql8/`. No shared database was queried, restored, or changed.
