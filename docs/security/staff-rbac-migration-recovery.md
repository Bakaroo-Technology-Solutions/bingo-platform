# Staff RBAC migration and administrator recovery

## Deployment gates

Do not run an RBAC migration against production outside the normal release
process. Production and QA use the Flyway callback and startup validator; a
failed preflight or post-migration check must stop the deployment.

- A fresh database is identified by the V158 count of users before bootstrap.
  Production initialization is disabled by default and requires an explicitly
  approved, one-recipient bootstrap. V164 records completion and authorization
  evidence in `staff_admin_initial_bootstrap`; normal deployments do not need
  `ADMIN_BOOTSTRAP_EMAILS`. Deployment validation and the production bootstrap
  runner reject production bootstrap/recovery controls and recipient lists in
  the `test` lane. QA initialization uses its separately guarded
  `app.qa.bootstrap` flow.
- An existing database must retain at least one active `STAFF` account with an
  active `SYSTEM_ADMIN` role and effective `ADMIN_ROLE_MANAGE` permission.
- V156 maps the exact designated legacy ADMIN only when its legacy snapshot has
  exactly one role and its identity is `STAFF`. It maps each unambiguous
  SUPPORT-only staff account to `CUSTOMER_SUPPORT`, including inactive accounts
  without changing their status.
- Other ADMIN accounts, mixed legacy roles, PLAYER/staff identity conflicts,
  and LEDGER_APPLY rows remain `OPEN` in
  `legacy_staff_role_migration_review`. Never infer a replacement role or
  promote an identity from the review reason alone.
- V158 and V160 preflight checks use frozen catalog fingerprints for their
  historical migration versions. V162 records each account's V156 mapping or
  review outcome from the immutable V153.1 snapshot and preserved V156 review
  rows. It does not use current role assignments, account status, or identity
  to establish migration completion.
- After V162, startup validates the current permission catalog, protected
  role templates and mappings, staff-only assignments, absence of legacy
  staff roles, and a usable administrator when required. It does not compare
  current roles to historical migration results.
- V164 adds durable one-time initial-admin bootstrap evidence, independently
  authorized recovery evidence for an expired initial activation invitation,
  and a singleton marker for initial dual-control recovery. The production
  bootstrap runner serializes on `staff_rbac_initialization_state`; after
  completion, deployment configuration cannot create or promote another
  administrator.

The V162 migration callback emits sanitized counts from the persisted evidence:

| Count | Meaning |
|---|---|
| `migrated` | Accounts mapped by V156, with the original role key preserved |
| `reviewRequired` | Accounts retained for explicit legacy-role review |
| `openReviewAtCapture` | Review rows that were `OPEN` when V162 recorded evidence |
| `resolvedReviewAtCapture` | Review rows already marked `RESOLVED` when V162 recorded evidence |

These are historical outcomes, not current assignments or statuses. The
evidence is immutable and never grants roles. Current unresolved reviews
remain in `legacy_staff_role_migration_review`; do not restore roles from
either table automatically.

Inspect historical outcomes with this read-only query:

```sql
select migration_version, user_id, legacy_roles, mapped_role_key,
       migration_outcome, review_reason, review_status_at_capture,
       completed_at, recorded_at
from staff_rbac_migration_evidence
order by user_id;
```

## Conflict review

Review conflicting and non-designated identities with the read-only query in
[`bingo-backend/src/main/resources/db/migration/README.md`](../../bingo-backend/src/main/resources/db/migration/README.md).
An authorized active administrator should assign any approved replacement
roles through the existing Admin role-assignment API, with a specific reason.
Then, in a separate reviewed operation, record the resolution in the same
database transaction as an `audit_log_entries` row:

```sql
start transaction;

update legacy_staff_role_migration_review
set resolution_status = 'RESOLVED',
    resolved_by_user_id = :authorized_admin_user_id,
    resolved_at = current_timestamp(6),
    resolution_reason = :approved_resolution_reason
where user_id = :reviewed_user_id
  and resolution_status = 'OPEN';

-- Require exactly one updated row. Insert the matching audit record with the
-- same actor and target before committing; roll back if either operation fails.
insert into audit_log_entries
    (actor_user_id, action, target_type, target_id, reason, operation_id, metadata_json, created_at)
values
    (:authorized_admin_user_id, 'LEGACY_STAFF_ROLE_REVIEW_RESOLVED', 'USER',
     :reviewed_user_id, :approved_resolution_reason, :unique_operation_id,
     :sanitized_resolution_metadata, current_timestamp(6));

commit;
```

Only mark a row resolved after the role assignment and its normal audit event
are confirmed. A player/staff identity conflict remains unresolved until an
independent identity review authorizes the correct identity handling; this
runbook does not permit converting a player or changing wallet ownership.

## Role delegation and sensitive access approval

V159 stores explicit delegation scopes in
`staff_role_delegation_permissions` and sensitive role changes in
`staff_role_access_requests`. Role creation and permission additions are
limited to the active actor's current delegation scope. Custom roles cannot
gain sensitive permissions or RBAC control permissions, and permission
expansion is rejected while a custom role has any assignments.

Non-sensitive assignment changes take effect immediately and invalidate
existing tokens. Sensitive permission grants, including `SYSTEM_ADMIN`,
remain pending and do not change effective permissions until a different
active staff identity with current role-assignment and sensitive-assignment
authority independently approves them. Approval rechecks the requester,
target status and authorization version, delegation scopes, requested role
versions, and current permissions. Rejections, stale requests, and decisions
are recorded with the request and its final outcome. Role removals remain
immediate, except that the last usable `SYSTEM_ADMIN` cannot be removed.

Do not grant direct insert/update access to these tables to application
accounts. UAT, staging, and production all use the same independent-approval
requirements; environment names are not an approval bypass.

## Verifying the protected SYSTEM_ADMIN template

Recovery must compare the actual mapping to the exact current
`StaffRoleTemplate.SYSTEM_ADMIN` template, not to the entire permission
catalog. The release template contains exactly these 24 permissions:
`DASHBOARD_VIEW`, `DASHBOARD_SYSTEM_HEALTH_VIEW`, `GAME_SESSION_VIEW`,
`PLAYER_VIEW`, `SUPPORT_TICKET_VIEW`, `REPORT_VIEW`, `ADMIN_USER_VIEW`,
`ADMIN_USER_CREATE`, `ADMIN_USER_STATUS_MANAGE`, `ADMIN_ROLE_VIEW`,
`ADMIN_ROLE_MANAGE`, `ADMIN_ROLE_ASSIGN`, `ADMIN_ROLE_ASSIGN_SENSITIVE`,
`ADMIN_PLAYER_APP_MANAGE`, `ADMIN_APK_MANAGE`, `ADMIN_SCHEDULER_MANAGE`,
`ADMIN_AUDIT_VIEW`, `GAME_POLICY_MANAGE`, `NOTIFICATION_TEMPLATE_MANAGE`,
`NOTIFICATION_RULE_MANAGE`, `PLAYER_VERIFY`, `PLAYER_STATUS_MANAGE`,
`REWARD_CAMPAIGN_MANAGE`, and `GAME_CLAIM_RECOVERY`.

Run this read-only check before either recovery procedure. Proceed only when
it returns one row with `system_protected=1`, `active=1`, and both permission
counts equal to 24. A missing row, any extra permission, or any missing
template permission is a stop condition; fix catalog drift only through a
reviewed forward migration.

```sql
select role.system_protected,
       role.active,
       count(distinct mapping.permission_key) as actual_permission_count,
       count(distinct case
           when mapping.permission_key in (
               'DASHBOARD_VIEW', 'DASHBOARD_SYSTEM_HEALTH_VIEW', 'GAME_SESSION_VIEW',
               'PLAYER_VIEW', 'SUPPORT_TICKET_VIEW', 'REPORT_VIEW', 'ADMIN_USER_VIEW',
               'ADMIN_USER_CREATE', 'ADMIN_USER_STATUS_MANAGE', 'ADMIN_ROLE_VIEW',
               'ADMIN_ROLE_MANAGE', 'ADMIN_ROLE_ASSIGN', 'ADMIN_ROLE_ASSIGN_SENSITIVE',
               'ADMIN_PLAYER_APP_MANAGE', 'ADMIN_APK_MANAGE', 'ADMIN_SCHEDULER_MANAGE',
               'ADMIN_AUDIT_VIEW', 'GAME_POLICY_MANAGE', 'NOTIFICATION_TEMPLATE_MANAGE',
               'NOTIFICATION_RULE_MANAGE', 'PLAYER_VERIFY', 'PLAYER_STATUS_MANAGE',
               'REWARD_CAMPAIGN_MANAGE', 'GAME_CLAIM_RECOVERY'
           ) then mapping.permission_key
       end) as template_permission_count
from staff_roles role
left join staff_role_permissions mapping on mapping.role_key = role.role_key
where role.role_key = 'SYSTEM_ADMIN'
group by role.role_key, role.system_protected, role.active;
```

## Establishing a second administrator for initial dual control

When an installation has exactly one active `SYSTEM_ADMIN`, normal application
approval cannot create the independent reviewer needed for a sensitive grant.
Use this one-time, externally authorized bootstrap only to add a second
administrator before normal role operations. It is not a hidden account
creation path or an alternative application endpoint. V164 enforces one
successful use through the singleton
`staff_rbac_initial_dual_control_recovery` marker; if it already exists, do
not repeat this procedure even if the installation later returns to one
administrator.

1. Open a change/incident record and obtain approvals from two distinct
   authorized people. Independently verify the proposed administrator's
   identity and authorization; use an existing active `STAFF` account only.
   Never create an account, change credentials/status/identity, or select a
   user solely because they are an operator or database principal.
2. Take and verify a restorable backup. Connect through the controlled
   database-operator path. Confirm there is exactly one active administrator,
   the target is exactly one existing active `STAFF` identity, the operator
   and approver are different people, and the exact SYSTEM_ADMIN template
   check above passes. Confirm
   `staff_rbac_initial_dual_control_recovery` has no row. Stop if any check is
   ambiguous.
3. In one transaction, lock the singleton initialization row, then the
   `SYSTEM_ADMIN` role row, then the verified target user row. Increment the target's
   `security_token_version`, add only the `SYSTEM_ADMIN` assignment, and write
   one `staff_rbac_recovery_audit` row plus the one-time
   `staff_rbac_initial_dual_control_recovery` evidence row. Both preserve
   distinct operator and approver identities, identity-verification reference,
   unique approval reference, reason, database actor, and previous/resulting
   token versions. Substitute reviewed values for the placeholders below.
   Stop and roll back unless the prechecks pass, each guarded update affects
   exactly one row, and all postchecks pass.

   ```sql
   start transaction;

   select singleton_id
   from staff_rbac_initialization_state
   where singleton_id = 1
   for update;

   select role_key
   from staff_roles
   where role_key = 'SYSTEM_ADMIN'
     and system_protected = true
     and active = true
   for update;

   select security_token_version
   into @previous_token_version
   from users
   where id = :verified_target_user_id
     and lower(trim(email)) = lower(trim(:verified_target_email))
     and identity_type = 'STAFF'
     and status = 'ACTIVE'
   for update;

   select count(distinct userAccount.id) as active_system_admin_count
   from users userAccount
   join user_staff_roles assignment on assignment.user_id = userAccount.id
   join staff_roles role on role.role_key = assignment.role_key
   where userAccount.identity_type = 'STAFF'
     and userAccount.status = 'ACTIVE'
     and role.role_key = 'SYSTEM_ADMIN'
     and role.active = true;

   -- Run the exact SYSTEM_ADMIN template check above; require 24/24.

   select count(*) as prior_initial_dual_control_recovery
   from staff_rbac_initial_dual_control_recovery;

   select count(*) as existing_target_assignment_count
   from user_staff_roles
   where user_id = :verified_target_user_id
     and role_key = 'SYSTEM_ADMIN';

   -- Proceed only with one active admin, an exact 24/24 template, no prior
   -- initial dual-control recovery, and no existing target assignment.
   update users
   set security_token_version = security_token_version + 1
   where id = :verified_target_user_id
     and lower(trim(email)) = lower(trim(:verified_target_email))
     and identity_type = 'STAFF'
     and status = 'ACTIVE'
     and security_token_version = @previous_token_version;

   -- Verify ROW_COUNT() is exactly 1 before inserting the role assignment.
   insert into user_staff_roles (user_id, role_key)
   values (:verified_target_user_id, 'SYSTEM_ADMIN');

   insert into staff_rbac_recovery_audit
       (target_user_id, role_key, authorized_operator, approving_operator,
        identity_verification_reference, approval_reference, reason, database_actor,
        previous_security_token_version, resulting_security_token_version, created_at)
   values
       (:verified_target_user_id, 'SYSTEM_ADMIN', :operator_identity, :approver_identity,
        :identity_verification_reference, :unique_approval_reference, :reason, current_user(),
        @previous_token_version, @previous_token_version + 1, current_timestamp(6));

   insert into staff_rbac_initial_dual_control_recovery
       (singleton_id, target_user_id, authorized_operator, approving_operator,
        identity_verification_reference, approval_reference, reason, database_actor,
        previous_security_token_version, resulting_security_token_version, created_at)
   values
       (1, :verified_target_user_id, :operator_identity, :approver_identity,
        :identity_verification_reference, :unique_approval_reference, :reason, current_user(),
        @previous_token_version, @previous_token_version + 1, current_timestamp(6));

   select count(distinct userAccount.id) as active_system_admin_count
   from users userAccount
   join user_staff_roles assignment on assignment.user_id = userAccount.id
   join staff_roles role on role.role_key = assignment.role_key
   where userAccount.identity_type = 'STAFF'
     and userAccount.status = 'ACTIVE'
     and role.role_key = 'SYSTEM_ADMIN'
     and role.active = true;

   -- Commit only when the count is exactly two and both audit rows exist.
   commit;
   ```

   The operator must manually issue `ROLLBACK` instead of `COMMIT` if any
   result differs from the stated expectation or the approval/identity
   evidence cannot be confirmed.
4. Verify the active administrator count is now two, the target remains the
   same active staff identity, the target resolves `ADMIN_ROLE_ASSIGN`,
   `ADMIN_ROLE_ASSIGN_SENSITIVE`, and `ADMIN_ROLE_MANAGE`, and the audit row is
   present. Require the target to authenticate again; reject its pre-bootstrap
   token. Record the evidence in the change record.
5. After this bootstrap, perform sensitive grants through the normal maker-
   checker API. Do not repeat this database operation to avoid a rejection,
   stale request, or standard authorization check.

## Recovering an installation without effective administrator permissions

This is a break-glass database operation, not a normal role-assignment path.
It is restricted to the existing designated identity and requires independent
identity verification and two-person approval. Never create an account, change
a password, activate an account, change `identity_type`, or grant
`SYSTEM_ADMIN` to an arbitrary existing user as part of recovery.

1. Stop application writes and deployment retries. Take and verify a restorable
   backup. Open an incident/change record and obtain separate operator and
   approver authorization.
2. Verify the designated person's identity through the organization's
   independently trusted process, not by relying only on the email address in
   this database. Record a non-sensitive verification reference and approval
   reference.
3. Confirm exactly one matching database identity exists, it is `STAFF` and
   `ACTIVE`, and there is no unresolved conflicting legacy identity for it.
   If it is suspended, pending, disabled, or `MIGRATION_HOLD`, stop and use the
   ordinary independently approved account/identity recovery process. Do not
   change its status or identity here.
4. Confirm the protected `SYSTEM_ADMIN` role is active and contains
   the exact 24-permission SYSTEM_ADMIN template shown above. Require
   distinct operator and approver identities and a unique incident/approval
   reference. Do not repair a permission
   catalog mismatch by broad grants; resolve it through a reviewed forward
   Flyway migration.
5. In a controlled SQL session, set the exact target and verify the query
   returns one row before continuing:

   ```sql
   select id, status, identity_type, security_token_version
   from users
   where lower(trim(email)) = 'kirshipay+admin@gmail.com';
   ```

6. With the verified numeric ID, run the assignment and audit together in one
   transaction. Replace all `:...` values with approved values; use the same
   target ID returned above. If any guarded update affects other than one row,
   the active role/permission check fails, or the final effective permission
   query is not exactly one, issue `ROLLBACK` and stop.

   ```sql
   start transaction;

   select security_token_version
   into @previous_token_version
   from users
   where id = :verified_target_user_id
     and lower(trim(email)) = 'kirshipay+admin@gmail.com'
     and identity_type = 'STAFF'
     and status = 'ACTIVE'
   for update;

   -- Verify one active role and one role-management mapping before assignment.
   select count(*) as valid_system_admin_role
   from staff_roles role
   where role.role_key = 'SYSTEM_ADMIN'
     and role.system_protected = true
     and role.active = true;

   select count(distinct mapping.permission_key) as actual_permission_count,
          count(distinct case
              when mapping.permission_key in (
                  'DASHBOARD_VIEW', 'DASHBOARD_SYSTEM_HEALTH_VIEW', 'GAME_SESSION_VIEW',
                  'PLAYER_VIEW', 'SUPPORT_TICKET_VIEW', 'REPORT_VIEW', 'ADMIN_USER_VIEW',
                  'ADMIN_USER_CREATE', 'ADMIN_USER_STATUS_MANAGE', 'ADMIN_ROLE_VIEW',
                  'ADMIN_ROLE_MANAGE', 'ADMIN_ROLE_ASSIGN', 'ADMIN_ROLE_ASSIGN_SENSITIVE',
                  'ADMIN_PLAYER_APP_MANAGE', 'ADMIN_APK_MANAGE', 'ADMIN_SCHEDULER_MANAGE',
                  'ADMIN_AUDIT_VIEW', 'GAME_POLICY_MANAGE', 'NOTIFICATION_TEMPLATE_MANAGE',
                  'NOTIFICATION_RULE_MANAGE', 'PLAYER_VERIFY', 'PLAYER_STATUS_MANAGE',
                  'REWARD_CAMPAIGN_MANAGE', 'GAME_CLAIM_RECOVERY'
              ) then mapping.permission_key
          end) as template_permission_count
   from staff_role_permissions mapping
   where mapping.role_key = 'SYSTEM_ADMIN';

   select count(*) as existing_target_assignment_count
   from user_staff_roles
   where user_id = :verified_target_user_id
     and role_key = 'SYSTEM_ADMIN';

   update users
   set security_token_version = security_token_version + 1
   where id = :verified_target_user_id
     and lower(trim(email)) = 'kirshipay+admin@gmail.com'
     and identity_type = 'STAFF'
     and status = 'ACTIVE'
     and security_token_version = @previous_token_version;

   -- Confirm ROW_COUNT() is exactly 1 before proceeding.
   insert into user_staff_roles (user_id, role_key)
   values (:verified_target_user_id, 'SYSTEM_ADMIN');

   insert into staff_rbac_recovery_audit
       (target_user_id, role_key, authorized_operator, approving_operator,
        identity_verification_reference, approval_reference, reason, database_actor,
        previous_security_token_version, resulting_security_token_version, created_at)
   values
       (:verified_target_user_id, 'SYSTEM_ADMIN', :operator_identity, :approver_identity,
        :identity_verification_reference, :approval_reference, :recovery_reason, current_user(),
        @previous_token_version, @previous_token_version + 1, current_timestamp(6));

   select count(distinct u.id) as effective_system_admin_count
   from users u
   join user_staff_roles assignment on assignment.user_id = u.id
   join staff_roles role on role.role_key = assignment.role_key
   join staff_role_permissions mapping on mapping.role_key = role.role_key
   where u.id = :verified_target_user_id
     and u.identity_type = 'STAFF'
     and u.status = 'ACTIVE'
     and role.role_key = 'SYSTEM_ADMIN'
     and role.active = true
     and mapping.permission_key = 'ADMIN_ROLE_MANAGE';

   -- Commit only after the exact mapping and effective-admin checks pass and
   -- the audit row exists. The unique approval reference prevents replay.
   commit;
   ```

7. Record the change record, recovery-audit row, operator identities, and
   database audit evidence. Restart only through the reviewed deployment
   process. Verify the designated account can log in, resolves current
   permissions, accesses the Admin dashboard, and has the incremented token
   version. Re-authentication is required; the old token must be rejected.

The database account used by the application must not expose this process as
an unauthenticated API or routine. Recovery requires the separately controlled
database operator path and approval evidence.

## MySQL Flyway partial-failure recovery

MySQL DDL can commit independently of the surrounding Flyway statements.
`V153.1`, `V156`, and `V158` therefore must not be treated as transactionally
rollbackable. The callback blocks retry when it detects the V156 review table
or partial V158 objects/columns.

1. Stop the application and all migration retries. Preserve the MySQL error
   log, Flyway history, and a consistent backup.
2. Inspect `flyway_schema_history` (`version`, `description`, `success`,
   `installed_rank`) and `flyway info`/`flyway validate`. Do not delete history
   rows or run `flyway repair` merely to make the next deployment proceed.
3. For a failed V156, compare every V153.1 snapshot account against
   `user_staff_roles`, the open review table, current identity/status, and
   `security_token_version`. Do not rerun V156 while the review table exists.
   Prefer restoring the verified backup taken immediately before V156 while
   writes are stopped, then replaying the normal migration. If that is
   impossible, require a DBA-reviewed reconciliation plan that checks each
   row against the immutable V156 transformation and records any manual
   completion in the recovery/audit evidence. Never mark V156 successful from
   history alone.
4. For a failed V158, inspect each review-resolution column, the singleton
   initialization row, recovery-audit table, and migration history. Restore
   the pre-V158 backup or have a DBA complete the missing DDL/data after
   validating the exact expected state. Do not drop a partially populated
   review or recovery table.
5. For a failed V162, verify the evidence table has the full expected column
   set and `(migration_version, user_id)` primary key. If the object is
   compatible, the migration is idempotent and can resume after the V162
   preflight and Flyway validation pass. Do not repair or replace evidence rows
   that disagree with the V153.1 snapshot, V156 review reason, or successful V156
   installation timestamp; preserve the database state for a DBA-reviewed
   reconciliation instead. V162's captured review status is historical and is
   not rewritten when an open review is later resolved.
6. For a failed V164, inspect all three evidence tables:
   `staff_admin_initial_bootstrap`, `staff_admin_bootstrap_recovery_audit`,
   and `staff_rbac_initial_dual_control_recovery`. Check their exact columns,
   singleton primary keys, unique approval references, distinct operator and
   approver constraints, foreign keys, Flyway history, and whether any
   bootstrap or recovery transaction already committed. Never drop a
   completed bootstrap or recovery record. Restore the pre-V164 backup or
   follow a DBA-reviewed forward repair that preserves committed records; the
   V164 preflight intentionally blocks retries when any partial table exists.
7. Run `flyway repair` only after the restored or reconciled schema has been
   validated against all migrations and the preflight callback passes. Then
   rerun the ordinary migration and post-migration checks; preserve the
   sanitized reconciliation report with the change record.

## Isolated MySQL rehearsal

`StaffRbacMigrationIntegrationTest` rebuilds only the guarded
`bingo_qa_maven_test` schema and is intentionally opt-in. Run it only on an
approved disposable local MySQL 8 instance, with the restricted
`bingo_qa_maven_runner` account, using:

```powershell
$env:BINGO_MAVEN_ISOLATED_MYSQL_INSTANCE = "true"
$env:BINGO_RBAC_MIGRATION_RECREATE_TEST_SCHEMA = "true"
mvn -f bingo-backend/pom.xml -Dtest=StaffRbacMigrationIntegrationTest test
```

The test uses the same URL/username/password guard as the other MySQL
integration tests. Never set the opt-in flag for a production, QA, shared, or
otherwise persistent database.
