# V59 migration safety and recovery

V59 is an irreversible MySQL migration: its DDL statements commit independently, then it deletes users carrying the legacy `AGENT` role and removes retired fields. The migration file remains unchanged so its Flyway checksum is preserved. Spring Boot installs `V59MigrationSafetyCallback`, which runs immediately before V59 and fails the migration before its first DDL when required pre-V59 tables are missing, retained restrictive references remain, or legacy cash-prize values need reconciliation.

When preflight is clear, the callback removes only the legacy `AGENT` role link from a user who also has `ADMIN`, `PLAYER`, or `SUPPORT`. V59 then removes agent-only users. It does not convert `AGENT_CASH` to `PLAYER_WALLET`: the historical value means cash disbursed through the former agent payout workflow, and a wallet label would misstate the financial record. Entitlement rows and persisted room/session prize JSON containing `AGENT_CASH` block migration with a count and diagnostic. Resolve those records through the financial owner before retrying.

The post-V59 integration phase separately verifies the supported user and role rows, financial snapshot values, removal of retired tables and columns, and successful V59 history entry. The backend CI runner must use its disposable MySQL service; the test guard rejects the normal `bingo` schema and shared QA schemas.

## Workspace verification — 2026-12-03

The original failed V59 Actions job log/database error and PR #126 backend check metadata (including the SHA that check ran against) were unavailable: GitHub page access failed and the local GitHub API request was blocked. No failed-schema connection or read-only inventory was available, so no inventory counts are claimed. The current checkout itself is at `8e1757ffd0cb4a0b52cd88e3fdca783d62086f47`.

An isolated MySQL 8.0.36 instance matching CI was created under the workspace `.tmp` directory on loopback port 3307, with the CI `log_bin_trust_function_creators=1` setting and a test account limited to `bingo_qa_maven_test`. The first attempt stopped at V27 with MySQL error 1419 because that setting was initially absent; this was a local harness setup issue, not evidence about the original V59 job. With the CI setting applied, the selected migration checks passed:

- `A00FlywayUpgradeRecoveryIntegrationTest`: 5 tests, 0 failures, 0 errors, 0 skipped. This covers a populated V13-to-current upgrade, current-schema dump/restore, fresh and V6 upgrades, and checksum drift recovery. It asserts V59 success and that the checked-out latest migration (V60) is current; it also checks the V1, V5, and V15–V18 checksums listed below.
- `V59MigrationSafetyIntegrationTest`: 6 tests, 0 failures, 0 errors, 0 skipped. It covers restrictive-FK blocking before V59 DDL, preservation of ADMIN/PLAYER/SUPPORT roles, blockers for AGENT_CASH entitlement and room/session prize JSON, successful current-schema checks, and partial-V59 repair/recovery.

Surefire evidence is in `bingo-backend/target/surefire-reports/`. The test classes clean the disposable schema after execution; a final inventory confirmed zero remaining tables there. No migration, repair, or write was run against the normal `bingo` schema or a shared environment.

## DBA recovery procedure for a shared development schema

Review and approve this procedure before applying it to a shared schema. The application team has not changed a shared database.

1. Stop application instances that may run Flyway concurrently. Take and verify a restorable schema backup, including data and `flyway_schema_history`. Record the schema name, MySQL version, current user, timestamp, latest successful migration, and all V59 history rows.
2. Run a read-only inventory against the failed schema. Inspect every remaining V59 table/column/index, user-role rows, restrictive foreign keys to `users`, AGENT-only user references, entitlements with `settlement_path='AGENT_CASH'`, and room/session JSON containing `AGENT_CASH`. Save counts and schema metadata with the change record; do not expose account or prize-holder details in general logs.
3. Reconcile partial DDL against V59 statement order. MySQL DDL may have committed before the failed history row was written. Determine which V59 statements already took effect and whether their effects are complete and internally consistent. Never infer rollback from Flyway's failed row. In particular, V59 drops `float_top_up_verification_attempts` before the script finishes; a retry against that partially migrated schema fails when the script later reads that table. The migration is not retry-safe after partial DDL.
4. Resolve data blockers with the data and financial owners. Remove only obsolete role links from multi-role users (preserving their user row and supported role rows); resolve restrictive references; and determine an audited treatment for every legacy cash payout. Do not automatically relabel cash as wallet settlement or delete referenced records.
5. Preferred recovery for a failed, partially applied V59 is to restore the verified pre-V59 backup, including `flyway_schema_history`, then rerun the unchanged migration with the V59 preflight enabled. This preserves source data for V59's table copy and prevents replay against objects it already dropped. If a full restore is not acceptable, first reconstruct and validate every source table and row required by the remaining V59 statements from the backup; only then may the DBA approve `repair` and a retry. Flyway `repair` removes failed history metadata; it does not roll back DDL or data. Do not change the V59 checksum.
6. A retry against partially changed tables can fail even after `repair`: the isolated regression test reproduces the missing `float_top_up_verification_attempts` error. The test then rebuilds the pre-V59 state from V1–V58, representing restoration of the pre-migration backup, and verifies a successful migration. Do not treat repair alone as recovery. If V59 is successful, do not repair it or rerun it.
7. If restore/reconstruction and approved repair are completed, retry with preflight enabled. It must exit nonzero and leave schema state unchanged if blockers remain. On success, run the separate post-V59 checks for migration history, supported users/roles, retained financial rows, and absence of retired schema objects.
8. Compare post-migration counts and key relationships to the saved inventory and backup. Preserve the backup and evidence until the DBA and financial owner accept the reconciliation.

If an environment already has successful V59 history, removed multi-role users cannot be reconstructed from that schema. Recover them only from an approved backup or authoritative audit source, with DBA and data-owner review. This branch does not attempt that recovery.

## Checksum evidence

The existing isolated MySQL schema history recorded these successful checksums before V59. The backend regression suite rechecks these values on a fresh migration to catch edits to historical migrations:

| Migration | Checksum |
| --- | ---: |
| V1 | 1774575268 |
| V5 | 1189061315 |
| V15 | -353813855 |
| V16 | -786278998 |
| V17 | 1175864490 |
| V18 | -1188346441 |

V59 itself is not edited. The original GitHub V59 job log and check-run metadata could not be retrieved in this environment; GitHub's Actions API connection was denied and the public job pages were inaccessible. The local `bingo_qa_maven_test` inventory was a separate prior test failure at V27, not evidence of the original V59 failure.
