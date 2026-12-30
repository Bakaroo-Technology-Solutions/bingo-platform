# Maven Database Migration Compatibility Review

**Run:** `QA_PLATFORM_20261230_055416`
**Target:** local `127.0.0.1:3306/bingo_qa_maven_test`
**Decision:** **BLOCKED — no migration or integration test was run**

## Read-only findings

- The dedicated read-only verifier authenticated as `bingo_qa_maven_ro` on
  loopback, with no active roles and schema-scoped `SELECT` access.
- The complete Flyway history has 18 successful versioned rows, latest
  successful version **V18**, and zero failed rows. No business-table rows or
  financial/customer data were queried for this review.
- This checkout's Maven reward integration suite loads the current backend
  entity model; V52 is a historical contract and is not sufficient for the
  current model. The guarded Maven compatibility contract is **V172**.
- Source migrations pending from V18 are listed by exact location and filename
  in [maven-pending-migrations.txt](maven-pending-migrations.txt): 154 files
  across `common` and `test`. Dotted versions V152.1 and V153.1 are retained;
  V163 and V171 do not exist in the source and must not be invented.
- The Maven test profile uses Flyway `common` plus `test`, Hibernate
  `ddl-auto: validate`, Flyway enabled, and `clean-disabled: true`. Its V116
  and V117 scripts are the test-lane Gateway migrations; production has
  different V116/V117 claim migrations. Do not mix or renumber the lane
  histories. From V143 onward, migrations are shared in `common`.
- The V18 history has not been validated against all V172 source checksums.
  Functional database checksum validation at V172 is separate evidence and
  does not certify the Maven schema.

## Maven test lifecycle

The guarded reward runner verifies the exact local Maven target and uses a
distinct read-only account to check identity, grants, the full history, and
Flyway compatibility before running the reward integration class. That class
loads the current full JPA entity model. The runner disables Flyway only for
that test invocation; it does not migrate the schema. The broader Maven suite
includes cleanup and a Flyway recovery test that calls `clean()`, so neither
the reward runner nor the broader suite may run until the exact isolated schema
is approved, at V172, and all fixture/data preservation gates pass. Synthetic
financial-posting tests require an explicit opt-in; no Maven test was run here.

## Compatibility and preservation risks

- V27 adds phone-sync triggers and normalized-phone uniqueness; inspect
  duplicate role/phone data and stop if MySQL trigger creation is rejected.
  Do not change `log_bin_trust_function_creators` or any other global MySQL
  setting without separate explicit approval naming the setting, instance,
  duration, and rollback.
- V30 changes authorization-role assignments; V31 updates existing user
  activation state. Preserve before/after role and user-state mappings.
- V35–V40 add constraints and backfill/rewrite referral and reward-event keys;
  V39 drops a column. Check collisions, nulls, and affected grant/accounting
  totals before execution. MySQL DDL may commit independently, so the chain is
  not atomic.
- V54–V59, V63–V64, V67–V68, V71–V74, V81, V100, V103, V106, V109, and
  V112–V113 contain data-sensitive reference, ledger/policy, remediation, or
  claim-recovery work. V59 includes destructive cleanup. Review each
  migration's exact predicates against the target's data before any write.
- Test migrations V116–V142 add payment-gateway/claim schema. Verify their
  populated-table assumptions and constraints; do not infer safety from the
  fact that they are in the test migration location.
- V152.1–V162 and V164–V172 alter identity, staff authorization, finance
  permissions, bootstrap, and audit structures. V156 retains ambiguous legacy
  assignments for review; V160 snapshots affected assignments before removing
  permissions; V161 fails on unexpected non-PLAYER role rows; V162 evidence
  must be verified before any repair. Do not assign access or resolve review
  rows automatically.

The existing target is not presumed empty. The preservation requirement is to
retain all existing rows and business history, Flyway history, and unrelated
schema objects. This review did not read business rows or establish a
before-state data baseline; that baseline and a verified restorable backup
must precede any approved mutation.

## Guarded procedure — approval required before step 2

1. DBA verifies the exact local server/schema, Flyway history and checksums,
   migration locations, MySQL version/settings, schema-scoped grants, and a
   complete writer freeze. Stop on any identity/history/checksum discrepancy.
2. Obtain explicit owner/DBA approval for **this exact V18→V172 migration on
   `bingo_qa_maven_test`**, and separate approval for each global MySQL
   configuration change if one is proven necessary. Approval to rehearse a
   different schema/version does not authorize this target.
3. Before writes, take and restore-test a protected backup. Capture sanitized
   table/object counts, schema fingerprints, role/identity summaries, and
   financial invariants. Preserve all data; no drop, reset, recreate, cleanup,
   Flyway repair, checksum/history manipulation, or automatic identity mapping.
4. Rehearse the exact migration chain against an isolated restored clone first.
   Review migration-specific predicates and data effects; obtain any required
   Product, Security, Finance, and DBA approvals. Use a separately reviewed,
   guarded procedure and least-privilege migration identity scoped only to
   the approved schema.
5. Only after rehearsal and explicit production-of-test-data approval, apply
   the migration to the named Maven schema during a controlled write window.
   Verify successful V172 history, source checksum validation, schema and
   Hibernate validation, and before/after data and financial/authorization
   invariants before enabling the Maven test runner.
6. On partial migration, failed validation, unexpected row effect, or
   reconciliation mismatch, stop and preserve the schema, backup, and logs.
   Do not retry, repair, clean, or recreate it; DBA-approved recovery from the
   verified backup is required.

**Actions taken:** read-only identity/grant/Flyway-history inspection and
source-file comparison only. No database mutation, Flyway migration/repair,
global MySQL configuration change, or Maven integration test was performed.

References: [guarded E2E runbook](../../../platform-e2e-runbook.md),
[migration safety notes](../../../local-bingo-qa-schema-upgrade-runbook.md),
and [migration README](../../../../../bingo-backend/src/main/resources/db/migration/README.md).
