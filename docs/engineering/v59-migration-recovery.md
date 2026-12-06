# V59 migration safety and recovery

V59 is an irreversible MySQL migration. Its DDL commits independently, it removes retired agent tables and fields, and it deletes users carrying only the legacy `AGENT` role unless retained history references them. MySQL does not roll those statements back as a unit. The migration file and checksum remain unchanged. Spring Boot's `V59MigrationSafetyCallback` blocks before V59 DDL when required pre-V59 tables are absent or legacy `AGENT_CASH` prize values remain. For AGENT-only users referenced by retained restrictive foreign keys, it preserves the user row, sets the account status to `DISABLED`, and removes the `AGENT` role so historical foreign keys remain valid without granting access.

For users who also have `ADMIN`, `PLAYER`, or `SUPPORT`, the callback removes only the `AGENT` role link and preserves their supported roles. It does not translate `AGENT_CASH` into `PLAYER_WALLET`: historical `AGENT_CASH` means cash disbursed through the former agent payout workflow. Entitlement rows and room/session prize JSON with that value must be reviewed by the financial owner. Keep settlements as cash and record an audited disposition before retrying; do not relabel or delete them to make migration pass.

The deployment gate is `deployment/aws/flyway-deployment-checks.py`. `deploy-backend.sh` runs its `pre-v59` phase before replacing the service when the candidate contains V59 or later, then runs `post-v59` after health succeeds. Preflight prints aggregate counts only: restrictive historical references, multi-role users, AGENT_CASH entitlements, room prize records, and session prize records. It reports blocker categories and counts without exposing row identifiers or customer data. Postflight checks successful history, failed history, retained legacy values, retired tables, and supported schema objects.

## Recovery procedure

Use this procedure only on an approved recovery target. It does not authorize changes to a shared database.

1. Stop application instances that may run Flyway concurrently. Make a restorable backup containing application data and `flyway_schema_history`. Verify the dump can be restored to a separate disposable schema and that Flyway validation, migration version, and selected application counts match the source. Record database identity and backup provenance without including credentials or customer data in general logs.
2. Run the read-only inventory and the deployment `pre-v59` gate against the failed schema. Capture only aggregate counts and schema metadata. Inventory remaining V59 objects, role links, restrictive foreign keys, entitlements with `settlement_path='AGENT_CASH'`, and room/session JSON containing `AGENT_CASH`.
3. Reconcile partial DDL against the unchanged V59 statement order. A failed Flyway history row does not mean DDL rolled back. For example, V59 drops `float_top_up_verification_attempts` before later statements read it, so retrying against a partially changed schema can fail because that table is gone.
4. V59 preserves referenced AGENT-only user rows as permanently disabled and removes their retired role link; do not delete the linked historical records. Have the financial owner disposition every historical cash settlement. Preserve cash meaning and do not map cash to wallet settlement automatically.
5. Preferred recovery is to restore the verified pre-V59 backup, including `flyway_schema_history`, then rerun the unchanged migration with preflight enabled. This restores the source rows required by V59 and removes partial DDL. `flyway repair` only removes failed history metadata; it does not undo schema or data changes. Never treat repair by itself as recovery and never edit V59 to change its checksum.
6. If a full restore cannot be used, reconstruct every source table and row needed by the remaining V59 statements from the verified backup, validate that reconstruction, and obtain DBA approval before `repair` and retry. This is a higher-risk alternative and requires its own evidence.
7. After a successful retry, run the post-V59 gate and compare the saved aggregate inventory, application counts, supported user roles, financial records, and absence of retired objects. Preserve backup and evidence until the DBA and financial owner accept the reconciliation.

After successful V59 history, removed multi-role users cannot be reconstructed from the upgraded schema alone. Use an approved backup or authoritative audit source with DBA and data-owner review.

## Disposable rehearsal evidence

The rehearsal uses a clearly labeled synthetic V58 fixture, not an approved pre-V59 backup from the failed shared dev schema. The focused MySQL tests are `A00FlywayUpgradeRecoveryIntegrationTest` and `V59MigrationSafetyIntegrationTest`. The latter creates a temporary `mysqldump` of application tables and `flyway_schema_history` before inducing partial V59 DDL, restores that dump into the same guarded disposable schema, validates V58 history, then retries V59. The dump is removed after the test. No shared schema is used.

Synthetic V59 coverage exercises restrictive references to an AGENT-only user, a user with both AGENT and a supported role, and legacy cash records in entitlement/room/session data. The successful referenced-user case preserves linked history, disables the account, and removes its AGENT role; the multi-role case preserves ADMIN/PLAYER/SUPPORT. Legacy cash cases remain blocked without rewriting their financial meaning. The Python gate's fake-database unit fixture reports only synthetic aggregate counts, not counts from a shared environment.

`A00FlywayUpgradeRecoveryIntegrationTest` verifies a populated V13-to-current upgrade, current-schema dump/restore including `flyway_schema_history`, fresh and V6 upgrades, and checksum recovery. The V59 integration tests cover successful preservation and disabling of referenced AGENT-only users, multi-role users, financial blockers, and partial-DDL recovery. Run database integration tests only with the approved disposable MySQL 8 database and restricted credentials; never point them at a shared schema. The Python deployment-validator suite can run independently with `python3 -m unittest deployment.aws.tests.test_flyway_deployment_checks`. The current migration ceiling is V67, verified from a fresh schema in the isolated MySQL 8 run recorded below. Evidence is written by Surefire under `bingo-backend/target/surefire-reports/` and disposable logs under `.tmp/review-12ea2a518/`.

No approved, verified pre-V59 backup copy for the failed shared dev schema was identified in the inspected workspace documentation or evidence paths. That does not establish whether an external backup exists. The shared dev schema was not queried, restored, or changed during this rehearsal.

## Verification on the Dec 6 checkout

Source checkout HEAD was `12ea2a51806a30fd7466b99764ec297e7ed7041c`; verification included the uncommitted review changes in the working tree. The exact backend command was `mvn -q verify -f bingo-backend/pom.xml`, using the repository guard against loopback MySQL 8.0.36 on port 3307, schema `bingo_qa_maven_test`, and the restricted `bingo_qa_maven_runner` identity. Flyway validated 67 migrations and a fresh schema reached V67. `A00FlywayUpgradeRecoveryIntegrationTest` passed 5/5, including the populated V13-to-V67 upgrade and dump/restore; `V59MigrationSafetyIntegrationTest` passed 7/7, including the synthetic AGENT_CASH blocker and V67 residual-role cleanup. The Surefire reports remain under `bingo-backend/target/surefire-reports/`; command output is in ignored `.tmp/review-12ea2a518/backend-verify-final2.log`.

The complete backend run executed 430 tests and ended with one failure and one error in test fixtures: Admin lifecycle requests omitted required idempotency keys, and the STOMP test's mocked winner service was reset before use. After correcting those fixtures, the affected `BingoLiveDrawIntegrationTest` and `AuthenticatedStompIntegrationTest` rerun passed 10/10 and 4/4 respectively. The full `verify` command was not repeated after those test-only corrections. The source query fix for player claim history also passed its `GameOperationalReadinessIntegrationTest` coverage (29/29) in the full run. No shared or production schema was accessed.

## Historical migration checksums

The regression suite rechecks these historical checksums on a fresh migration. Do not edit historical migration files to make a rehearsal pass.

| Migration | Checksum |
| --- | ---: |
| V1 | 1774575268 |
| V5 | 1189061315 |
| V15 | -353813855 |
| V16 | -786278998 |
| V17 | 1175864490 |
| V18 | -1188346441 |
