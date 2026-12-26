create table if not exists staff_financial_permission_migration_impact (
    migration_version varchar(12) not null,
    user_id bigint not null,
    role_key varchar(64) not null,
    permission_key varchar(80) not null,
    identity_type varchar(32) not null,
    account_status varchar(32) not null,
    role_active boolean not null,
    captured_at timestamp(6) not null,
    constraint pk_staff_financial_permission_migration_impact
        primary key (migration_version, user_id, role_key, permission_key),
    index idx_staff_financial_permission_migration_impact_report
        (migration_version, permission_key, identity_type, account_status)
);

insert into staff_financial_permission_migration_impact
    (migration_version, user_id, role_key, permission_key, identity_type, account_status, role_active, captured_at)
select '160', user_role.user_id, user_role.role_key, role_permission.permission_key,
       user_identity.identity_type, user_identity.status, role.active, current_timestamp(6)
from user_staff_roles user_role
join staff_role_permissions role_permission on role_permission.role_key = user_role.role_key
join staff_roles role on role.role_key = user_role.role_key
join users user_identity on user_identity.id = user_role.user_id
where role_permission.permission_key in (
    'FINANCE_LEDGER_BACKFILL_APPLY',
    'FINANCE_DEPOSIT_POLICY_MANAGE',
    'FINANCE_WITHDRAWAL_POLICY_MANAGE',
    'FINANCE_TRANSFER_POLICY_MANAGE',
    'FINANCE_PRIZE_CREDIT_CONTROL'
)
  and not exists (
      select 1
      from staff_financial_permission_migration_impact captured
      where captured.migration_version = '160'
        and captured.user_id = user_role.user_id
        and captured.role_key = user_role.role_key
        and captured.permission_key = role_permission.permission_key
  );

insert into staff_permissions (permission_key, business_domain, description, is_sensitive)
select additions.permission_key, 'Finance', additions.description, true
from (
    select 'FINANCE_LEDGER_BACKFILL_PREVIEW' as permission_key,
           'Preview historical ledger backfills without posting journals' as description
    union all select 'FINANCE_LEDGER_BACKFILL_PREPARE' as permission_key,
           'Prepare an immutable historical ledger backfill plan' as description
    union all select 'FINANCE_LEDGER_BACKFILL_APPROVE' as permission_key,
           'Approve a prepared ledger backfill with reconciliation evidence' as description
    union all select 'FINANCE_LEDGER_BACKFILL_EXECUTE' as permission_key,
           'Execute an approved historical ledger backfill plan' as description
) additions
where not exists (
    select 1 from staff_permissions existing
    where existing.permission_key = additions.permission_key
);

insert into staff_roles
    (role_key, display_name, description, system_protected, active, version, created_at, updated_at)
select additions.role_key, additions.display_name, additions.description,
       true, true, 0, current_timestamp(6), current_timestamp(6)
from (
    select 'FINANCE_POLICY_MANAGER' as role_key, 'Finance policy manager' as display_name,
           'Manage financial transaction policies and prize-credit controls without routine transaction approval.' as description
    union all select 'FINANCE_LEDGER_PREPARER', 'Finance ledger preparer',
           'Preview and prepare historical ledger backfill plans.'
    union all select 'FINANCE_LEDGER_APPROVER', 'Finance ledger approver',
           'Independently approve prepared historical ledger backfill plans.'
    union all select 'FINANCE_LEDGER_EXECUTOR', 'Finance ledger executor',
           'Execute approved historical ledger backfill plans.'
) additions
where not exists (
    select 1 from staff_roles existing
    where existing.role_key = additions.role_key
);

delete from staff_role_permissions
where role_key = 'FINANCE_APPROVER'
  and permission_key in (
      'FINANCE_DEPOSIT_POLICY_MANAGE',
      'FINANCE_WITHDRAWAL_POLICY_MANAGE',
      'FINANCE_TRANSFER_POLICY_MANAGE',
      'FINANCE_PRIZE_CREDIT_CONTROL'
  );

delete from staff_role_permissions
where permission_key = 'FINANCE_LEDGER_BACKFILL_APPLY';

delete from staff_role_delegation_permissions
where permission_key = 'FINANCE_LEDGER_BACKFILL_APPLY';

delete from staff_permissions
where permission_key = 'FINANCE_LEDGER_BACKFILL_APPLY';

insert into staff_role_permissions (role_key, permission_key)
select additions.role_key, additions.permission_key
from (
    select 'FINANCE_POLICY_MANAGER' as role_key, 'FINANCE_DEPOSIT_POLICY_MANAGE' as permission_key
    union all select 'FINANCE_POLICY_MANAGER', 'FINANCE_WITHDRAWAL_POLICY_MANAGE'
    union all select 'FINANCE_POLICY_MANAGER', 'FINANCE_TRANSFER_POLICY_MANAGE'
    union all select 'FINANCE_POLICY_MANAGER', 'FINANCE_PRIZE_CREDIT_CONTROL'
    union all select 'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_VIEW'
    union all select 'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_BACKFILL_PREVIEW'
    union all select 'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_BACKFILL_PREPARE'
    union all select 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_VIEW'
    union all select 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_BACKFILL_APPROVE'
    union all select 'FINANCE_LEDGER_EXECUTOR', 'FINANCE_LEDGER_VIEW'
    union all select 'FINANCE_LEDGER_EXECUTOR', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
) additions
where not exists (
    select 1
    from staff_role_permissions existing
    where existing.role_key = additions.role_key
      and existing.permission_key = additions.permission_key
);

insert into staff_role_delegation_permissions (role_key, permission_key, created_at)
select 'SYSTEM_ADMIN', additions.permission_key, current_timestamp(6)
from (
    select 'FINANCE_LEDGER_BACKFILL_PREVIEW' as permission_key
    union all select 'FINANCE_LEDGER_BACKFILL_PREPARE'
    union all select 'FINANCE_LEDGER_BACKFILL_APPROVE'
    union all select 'FINANCE_LEDGER_BACKFILL_EXECUTE'
) additions
where not exists (
    select 1
    from staff_role_delegation_permissions existing
    where existing.role_key = 'SYSTEM_ADMIN'
      and existing.permission_key = additions.permission_key
);
