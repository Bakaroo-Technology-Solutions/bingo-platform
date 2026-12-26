insert into staff_role_permissions (role_key, permission_key)
select additions.role_key, additions.permission_key
from (
    select 'SYSTEM_ADMIN' as role_key, 'PLAYER_VERIFY' as permission_key
    union all select 'SYSTEM_ADMIN', 'PLAYER_STATUS_MANAGE'
    union all select 'FINANCE_APPROVER', 'FINANCE_DEPOSIT_POLICY_MANAGE'
    union all select 'FINANCE_APPROVER', 'FINANCE_WITHDRAWAL_POLICY_MANAGE'
    union all select 'FINANCE_APPROVER', 'FINANCE_TRANSFER_POLICY_MANAGE'
    union all select 'FINANCE_APPROVER', 'FINANCE_LEDGER_BACKFILL_APPLY'
    union all select 'FINANCE_APPROVER', 'FINANCE_PRIZE_CREDIT_CONTROL'
    union all select 'FINANCE_APPROVER', 'PLAYER_VERIFY'
    union all select 'CUSTOMER_SUPPORT', 'PLAYER_VERIFY'
) additions
where not exists (
    select 1
    from staff_role_permissions existing
    where existing.role_key = additions.role_key
      and existing.permission_key = additions.permission_key
);
