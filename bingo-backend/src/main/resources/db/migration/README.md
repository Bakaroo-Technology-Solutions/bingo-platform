# Flyway migration locations

The `common` location contains the shared migration history through V115 and
the resumed shared sequence from V143 onward. The current sequence uses V152
and V153 for staff permissions and identity separation. Player claim migrations
that were previously numbered V152 and V153 are now V163 and V171. The local
`dev` profile allows out-of-order migrations so databases that already applied
later versions can catch up on earlier shared migrations; production keeps
Flyway's default strict ordering.

Some local databases may have applied both claim migrations at V152/V153 and
the staff migrations at V152.1/V153.1. For those databases, preserve the
already-applied schema and reconcile the Flyway history rows to the current
script names and versions: old claim V152 -> V163, old claim V153 -> V171,
staff V152.1 -> V152, and staff V153.1 -> V153. Verify each stored checksum
matches the target script and take a database backup first. Do not run
`flyway repair` by itself or rerun those migrations against the existing
schema.
The historical databases then diverged:

- `test` preserves the payment gateway migrations V116–V140 and the bingo
  claim migrations V141–V142 used by the integration test sequence.
- `production` preserves the release branch's bingo claim migrations at
  V116–V117, then applies the payment gateway migrations at V118–V142.

Both hosted AWS databases and the local `dev` profile use the release branch's
V116–V117 history, so they use the `production` location. Integration tests use
the `test` location. Both sequences reach the same schema at V142. Do not
combine these directories or renumber an applied migration. New migrations
from V143 onward belong in `common` so all environments share one sequence
again.

Applied migrations remain immutable. Changes to staff-role permission grants
belong in a new migration; do not edit an applied migration.

V161 restricts `user_roles` to the PLAYER identity role. Staff authorization
uses only active `user_staff_roles` assignments and the permissions mapped to
those roles. The V153.1 migration snapshot and V156 review table remain the
historical record of removed ADMIN, SUPPORT, and LEDGER_APPLY assignments.
V161 fails rather than deleting unexpected non-PLAYER rows; reconcile them
against those preserved records before retrying the migration.

V156 migrates only the explicitly designated legacy ADMIN identity and
unambiguous legacy SUPPORT identities from the V153.1 snapshot. Other legacy
ADMIN, conflicting staff-role, and LEDGER_APPLY assignments are retained in
`legacy_staff_role_migration_review` for explicit review; they are not granted
replacement privileges automatically. On an existing database, preserve the
designated `kirshipay+admin@gmail.com` identity and use normal role approval or
the separately authorized recovery runbook; deployment email settings never
promote an existing account. The migration increments affected security token
versions.

V158 adds an explicit `OPEN`/`RESOLVED` review lifecycle, records whether the
database was empty before staff bootstrap, and creates the recovery audit
table. Before V156, the Flyway callback checks the frozen V155 permission and
protected-role catalog, reports sanitized counts, and, in production and QA,
blocks an existing database if neither an active authorized SYSTEM_ADMIN nor
the active unambiguous designated legacy ADMIN can retain access. It also
stops on incomplete prerequisite tables or partial V156 DDL.

V162 stores immutable per-account evidence of the V156 migration. It copies
the original legacy roles, inferred migration mapping or review outcome, V156
completion time, and the review state captured when evidence is recorded.
Successful migration is inferred from the V156 mapping rules and preserved
review record—not from current staff assignments, status, or identity fields.
The evidence table has update/delete guards. Its forward migration can resume
after compatible partial DDL; malformed partial objects require investigation
before Flyway repair.

After V162, Flyway validates the evidence against the V153.1 snapshot and review
records, checks the protected role mappings against the current application
catalog, and verifies current authorization invariants. Review resolution fields
are mutable operational state; the immutable evidence retains the state captured
when V162 ran and is not compared to later resolutions. Production and QA repeat
only the current authorization validation after their bootstrap flows. Runtime
startup does not reconcile historical mappings against current role assignments,
so later role changes, revocation, suspension, or replacement of the designated
administrator do not rewrite or invalidate the migration record.

V164 adds an immutable singleton record for explicitly authorized initial
production administrator provisioning, append-only evidence for recovery of an
expired initial activation invitation, and a singleton marker for initial
dual-control recovery. The production runner accepts exactly one initial
recipient only when explicitly enabled on a fresh empty database, locks the
durable initialization row to serialize application instances, verifies the
exact protected `SYSTEM_ADMIN` template, and records distinct operator and
approver identities, verification/approval references, and the permission
fingerprint. Once that record exists, later deployments ignore the recipient
configuration and cannot create or promote another administrator. Ordinary
deployments need no `ADMIN_BOOTSTRAP_EMAILS`; remove bootstrap controls after
initialization. If the initial pending account's token expires before activation,
the separate recovery mode only rotates that recorded account's token after
independent identity verification and approval. Normal additional
`SYSTEM_ADMIN` assignments remain subject to independent sensitive-role
approval.

V160 captures the users, assigned roles, identity types, statuses, and legacy
financial permissions affected by the permission split in
`staff_financial_permission_migration_impact` before removing those grants.
The table stores account IDs for controlled impact review but no names,
emails, phone numbers, or financial data. The migration removes the shared
ledger-backfill permission and separates preparation, approval, and execution
into distinct permissions and protected roles. It also moves transaction and
prize-credit policy controls out of `FINANCE_APPROVER`. It does not assign the
replacement roles to any user; explicit, audited role assignment is required.

Produce a sanitized count report after V160 with:

```sql
select permission_key, role_key, identity_type, account_status, role_active,
       count(*) as affected_role_assignments,
       count(distinct user_id) as affected_users
from staff_financial_permission_migration_impact
where migration_version = '160'
group by permission_key, role_key, identity_type, account_status, role_active
order by permission_key, role_key, identity_type, account_status;
```

The migration is safe to retry after partial MySQL DDL because the impact
snapshot and inserted catalog/mapping rows are idempotent. Verify the table
and snapshot before Flyway repair; do not grant replacement permissions based
only on this count report. The preparer, approver, and executor must remain
distinct identities even when a user holds multiple roles.

After deployment, review unresolved assignments with:

```sql
select u.id, u.display_name, u.email, u.status, u.identity_type,
       review.legacy_roles, review.review_reason, review.recorded_at
from legacy_staff_role_migration_review review
join users u on u.id = review.user_id
where review.resolution_status = 'OPEN'
order by u.id;
```

The V162 callback emits sanitized counts from the immutable evidence, including
migrated and review-required outcomes. Historical review records remain
available for investigation and are never used to restore roles
automatically. Before enabling Admin UAT, independently verify that at least
one active staff identity is assigned
the active `SYSTEM_ADMIN` role with role-management permission:

```sql
select count(distinct u.id) as active_system_admins
from users u
join user_staff_roles assignment on assignment.user_id = u.id
join staff_roles role on role.role_key = assignment.role_key
join staff_role_permissions permission on permission.role_key = role.role_key
where u.identity_type = 'STAFF'
  and u.status = 'ACTIVE'
  and role.role_key = 'SYSTEM_ADMIN'
  and role.active = true
  and permission.permission_key = 'ADMIN_ROLE_MANAGE';
```

Stop rollout if the count is zero. Do not activate suspended, disabled, or
pending accounts automatically; resolve them through the approved account
recovery process. See
[the RBAC migration recovery runbook](../../../../../../docs/security/staff-rbac-migration-recovery.md)
for MySQL partial-failure handling and audited administrator recovery.

Do not run migrations against production as an ad-hoc repair. Use the reviewed
release deployment process, verified backup, and the normal Flyway rollout.
