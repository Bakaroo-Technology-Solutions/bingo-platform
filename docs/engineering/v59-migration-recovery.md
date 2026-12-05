# V59 migration safety and recovery

V59 is an irreversible MySQL migration. Its DDL commits independently, it removes retired agent tables and fields, and it deletes users carrying only the legacy `AGENT` role. MySQL does not roll those statements back as a unit. The migration file and checksum remain unchanged. Spring Boot's `V59MigrationSafetyCallback` blocks before V59 DDL when required pre-V59 tables are absent, retained restrictive references point to AGENT-only users, or legacy `AGENT_CASH` prize values remain.

When preflight is clear, the callback removes only the `AGENT` role link from users who also have `ADMIN`, `PLAYER`, or `SUPPORT`. It preserves the user and supported roles. It does not translate `AGENT_CASH` into `PLAYER_WALLET`: historical `AGENT_CASH` means cash disbursed through the former agent payout workflow. Entitlement rows and room/session prize JSON with that value must be reviewed by the financial owner. Keep settlements as cash and record an audited disposition before retrying; do not relabel or delete them to make migration pass.

The deployment gate is `deployment/aws/flyway-deployment-checks.py`. `deploy-backend.sh` runs its `pre-v59` phase before replacing the service when the candidate contains V59 or later, then runs `post-v59` after health succeeds. Preflight prints aggregate counts only: restrictive historical references, multi-role users, AGENT_CASH entitlements, room prize records, and session prize records. It reports blocker categories and counts without exposing row identifiers or customer data. Postflight checks successful history, failed history, retained legacy values, retired tables, and supported schema objects.

## Recovery procedure

Use this procedure only on an approved recovery target. It does not authorize changes to a shared database.

1. Stop application instances that may run Flyway concurrently. Make a restorable backup containing application data and `flyway_schema_history`. Verify the dump can be restored to a separate disposable schema and that Flyway validation, migration version, and selected application counts match the source. Record database identity and backup provenance without including credentials or customer data in general logs.
2. Run the read-only inventory and the deployment `pre-v59` gate against the failed schema. Capture only aggregate counts and schema metadata. Inventory remaining V59 objects, role links, restrictive foreign keys, entitlements with `settlement_path='AGENT_CASH'`, and room/session JSON containing `AGENT_CASH`.
3. Reconcile partial DDL against the unchanged V59 statement order. A failed Flyway history row does not mean DDL rolled back. For example, V59 drops `float_top_up_verification_attempts` before later statements read it, so retrying against a partially changed schema can fail because that table is gone.
4. Have the data and financial owners disposition restrictive references and every historical cash settlement. Preserve cash meaning. Remove only obsolete role links after validating supported roles and dependent records. Do not delete referenced rows or map cash to wallet settlement automatically.
5. Preferred recovery is to restore the verified pre-V59 backup, including `flyway_schema_history`, then rerun the unchanged migration with preflight enabled. This restores the source rows required by V59 and removes partial DDL. `flyway repair` only removes failed history metadata; it does not undo schema or data changes. Never treat repair by itself as recovery and never edit V59 to change its checksum.
6. If a full restore cannot be used, reconstruct every source table and row needed by the remaining V59 statements from the verified backup, validate that reconstruction, and obtain DBA approval before `repair` and retry. This is a higher-risk alternative and requires its own evidence.
7. After a successful retry, run the post-V59 gate and compare the saved aggregate inventory, application counts, supported user roles, financial records, and absence of retired objects. Preserve backup and evidence until the DBA and financial owner accept the reconciliation.

After successful V59 history, removed multi-role users cannot be reconstructed from the upgraded schema alone. Use an approved backup or authoritative audit source with DBA and data-owner review.

## Disposable rehearsal evidence

The rehearsal uses a clearly labeled synthetic V58 fixture, not an approved pre-V59 backup from the failed shared dev schema. The focused MySQL tests are `A00FlywayUpgradeRecoveryIntegrationTest` and `V59MigrationSafetyIntegrationTest`. The latter creates a temporary `mysqldump` of application tables and `flyway_schema_history` before inducing partial V59 DDL, restores that dump into the same guarded disposable schema, validates V58 history, then retries V59. The dump is removed after the test. No shared schema is used.

Synthetic blocking cases exercise one restrictive reference to an AGENT-only user, one user with both AGENT and a supported role, and one legacy cash record per independent entitlement/room/session case. The tests assert the retained reference, role rows, and `AGENT_CASH` value are unchanged when blocked. The Python gate's fake-database unit fixture separately reports 0 restrictive references, 2 multi-role users, and 1 legacy `AGENT_CASH` entitlement. These are fixture counts, not counts from the failed shared dev schema. The successful multi-role fixture preserves ADMIN/PLAYER/SUPPORT and removes only AGENT.

`A00FlywayUpgradeRecoveryIntegrationTest` verifies a populated V13-to-current upgrade, current-schema dump/restore including `flyway_schema_history`, fresh and V6 upgrades, and checksum recovery. The strengthened V59 test passed 6/6, and the final two-class recovery/upgrade run passed 11/11 (5 A00 and 6 V59; no failures, errors, or skips). The Python deployment-validator suite passed 6/6 and its entry point compiled with `py_compile`. The current migration ceiling is V62. Evidence is written by Surefire under `bingo-backend/target/surefire-reports/` and disposable logs under `.tmp/v59-disposable-mysql8/`.

No approved, verified pre-V59 backup copy for the failed shared dev schema was identified in the inspected workspace documentation or evidence paths. That does not establish whether an external backup exists. The shared dev schema was not queried, restored, or changed during this rehearsal.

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
