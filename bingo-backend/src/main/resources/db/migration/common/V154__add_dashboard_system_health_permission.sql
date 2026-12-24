insert into staff_permissions (permission_key, business_domain, description, is_sensitive)
values ('DASHBOARD_SYSTEM_HEALTH_VIEW', 'Dashboard', 'View sensitive system health and operational alerts', false);

insert into staff_role_permissions (role_key, permission_key)
values ('SYSTEM_ADMIN', 'DASHBOARD_SYSTEM_HEALTH_VIEW');
