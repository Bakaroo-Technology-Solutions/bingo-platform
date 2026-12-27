insert ignore into staff_role_delegation_permissions (role_key, permission_key, created_at)
values
    ('FINANCE_MANAGER', 'ADMIN_AUDIT_VIEW', current_timestamp(6)),
    ('AUDITOR', 'GATEWAY_RECONCILIATION_VIEW', current_timestamp(6));
