# Flyway migration locations

The `common` location contains the shared migration history through V115 and
the resumed shared sequence from V143 onward.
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

Applied migrations remain immutable. In particular, changes to staff-role
permission grants after V156 belong in a new migration such as V157; do not
edit V156 after it has been applied in any environment.

V156 migrates only the explicitly designated legacy ADMIN identity and
unambiguous legacy SUPPORT identities from the V153 snapshot. Other legacy
ADMIN, conflicting staff-role, and LEDGER_APPLY assignments are retained in
`legacy_staff_role_migration_review` for explicit review; they are not granted
replacement privileges automatically. On a fresh database, the designated
account is provisioned only through the existing `ADMIN_BOOTSTRAP_EMAILS`
activation flow. The migration increments affected security token versions.

After deployment, review unresolved assignments with:

```sql
select u.id, u.display_name, u.email, u.status, u.identity_type,
       review.legacy_roles, review.review_reason, review.recorded_at
from legacy_staff_role_migration_review review
join users u on u.id = review.user_id
order by u.id;
```

Before enabling Admin UAT, verify that at least one active staff identity is
assigned the active `SYSTEM_ADMIN` role with role-management permission:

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
recovery process.

Do not run migrations against production as an ad-hoc repair. Use the reviewed
release deployment process, verified backup, and the normal Flyway rollout.
