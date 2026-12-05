# Flyway upgrade compatibility audit

Audit date: 2026-12-02. The migration set in `bingo-backend/src/main/resources/db/migration` is contiguous from V1 through V59. Historical migrations are unchanged.

## Findings

### V7 and legacy idempotency records

V7 adds nullable `actor_id` and a unique actor/key index to `idempotency_records`, then adds `operation_id varchar(36) not null` and a unique index to `payout_verification_records`. On a V6 schema, populated payout records have no operation IDs to backfill; MySQL may reject the ALTER or materialize duplicate empty values. V7 alters idempotency records before the payout statements, and MySQL DDL is not rolled back as a unit, so a failed migration may leave partial changes. V59 removes the retired payout table from the current schema but does not change this historical upgrade path. Before V7, review payout row counts and plan a lossless operation-ID assignment; do not delete payout rows. V55 later requires real user actors; there is no safe automatic way to infer an actor from an idempotency key or response body.

### V3 and V22 duplicate room-session uniqueness

V3 already defines unique `(room_id, scheduled_start_at)` as `uk_bingo_sessions_room_start`; V22 adds the same unique key under `uk_bingo_sessions_room_schedule`. MySQL permits these two differently named indexes. The second index is redundant storage and write overhead, but on an unmodified V3 history it does not encounter duplicate data: V3 already prevents it. No data migration or recovery is required. Removing either index in a new migration would add operational risk without changing the invariant, so this audit does not add such a migration.

### Other populated-database checks

- V36 adds uniqueness for `(ticket_id, prize_type)` and explicitly intends to stop on duplicate historical awards. Those records require financial reconciliation, not automatic cleanup.
- V54 handles normalized withdrawal-reference collisions by retaining the oldest reservation and leaving ambiguous newer rows unreserved; raw historical references are preserved.
- V55 makes V7's `actor_id` non-null and adds a user FK. Legacy V2 idempotency records that remain after V7 have `actor_id = NULL`. They cannot be assigned a real actor from the schema alone, and the constraint will fail safely while any such records remain. A deployment with these rows needs an approved retention/replay remediation before proceeding; do not attach them to an arbitrary user or delete them to make the migration pass.
- V27's role-phone unique key follows V1's global phone uniqueness and backfills from that source, so that key is not expected to create collisions on an unmodified history.
- Remaining reviewed changes either add nullable/defaulted columns, add tables, or carry explicit data conversion/guard behavior. Check constraints and generated-column behavior still require the MySQL version supported by deployment; this static review does not replace running the full upgrade matrix against that version.

## Guarded legacy idempotency recovery

Use only on a disposable clone or during an explicitly approved production maintenance procedure. This document does not authorize a production connection or data change. Take and verify a database backup first. Stop if the recorded failed migration is not V7 or if the schema differs from the expected partial state.

1. Record the MySQL version, `SHOW CREATE TABLE` for `idempotency_records` and `payout_verification_records`, the V7 row in `flyway_schema_history`, and row counts. Confirm V7's expected idempotency columns and `uk_idempotency_records_actor_key` state. If the schema differs, stop and prepare a migration-specific recovery plan; do not rerun V7 blindly.
2. Preserve a before-recovery export of payout rows. Add nullable `operation_id varchar(36)` only if absent, assign a new UUID to every null or empty value, then verify all IDs are nonempty and unique. Do not overwrite any existing nonempty ID. Change the column to `NOT NULL` and add `uk_payout_verification_records_operation_id` only if absent.
3. Before applying V55, count null actors and orphaned non-null actors in `idempotency_records`. If either exists, stop: V55 is expected to fail. Resolve the retention/replay policy with the data owner and a reviewed, lossless remediation. Do not invent actor mappings, discard records, or bypass the FK/NOT NULL check.
4. Only after the migration's effects match the expected schema, and after recovery steps have been independently reviewed, repair the exact failed Flyway row according to the reviewed recovery procedure. Validate the migration history before and after `migrate`, and retain the backup reference, before/after counts, schema checks, and Flyway output in the change record.

## Rollback limits

Flyway/MySQL DDL is not generally transactional. A failed migration may leave earlier DDL committed. Dropping V22's redundant index is technically possible but is not needed to restore correctness. Database restore from the verified pre-change backup is the reliable rollback for a failed recovery; it also rolls back all writes made after that backup, so coordinate a write freeze and reconciliation window.

## Verification status and required matrix

The repository's `A00FlywayUpgradeRecoveryIntegrationTest` covers a fresh install, V6-to-latest upgrade, repeat migrate, and Flyway validation/checksum repair, but it does not seed legacy payout rows or null-actor idempotency records. `FlywayV7MigrationIntegrationTest` verifies only the resulting schema. No real-MySQL or dump/restore result is claimed by this audit: the required `BINGO_MAVEN_MYSQL_URL`, username, and password were absent in the environment, and the running local MySQL service could not be proven to be the dedicated disposable test instance. The project test guard correctly refuses to run without that proof.

Before deployment, run the following on a dedicated disposable MySQL instance matching production's MySQL version, never on production:

1. Fresh V1-to-latest install; `flyway validate` before and after `migrate`.
2. V6 upgrade with empty and populated payout records plus legacy idempotency rows; confirm V7 stops safely when its assumptions are unmet, exercise the reviewed recovery path, and verify V55 stops on null actors without modifying those rows.
4. Upgrade from a representative post-V7 schema (for example V22) with populated bingo sessions; verify both named unique indexes and Flyway validation.
5. Dump the recovered database, restore to a second disposable schema, then verify row counts, operation IDs, both room-session indexes, migration checksums, and `flyway validate`.

Until these MySQL runs are available, this is an evidence-based static audit and recovery plan, not a tested migration repair.
