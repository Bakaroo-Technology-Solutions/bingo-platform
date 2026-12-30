create table staff_role_delegation_permissions (
    role_key varchar(64) not null,
    permission_key varchar(80) not null,
    created_at timestamp(6) not null,
    constraint pk_staff_role_delegation_permissions primary key (role_key, permission_key),
    constraint fk_staff_role_delegation_permissions_role foreign key (role_key)
        references staff_roles (role_key),
    constraint fk_staff_role_delegation_permissions_permission foreign key (permission_key)
        references staff_permissions (permission_key)
);

insert into staff_role_delegation_permissions (role_key, permission_key, created_at)
select 'SYSTEM_ADMIN', permission_key, current_timestamp(6)
from staff_permissions;

insert into staff_role_delegation_permissions (role_key, permission_key, created_at)
select role_permission.role_key, role_permission.permission_key, current_timestamp(6)
from staff_role_permissions role_permission
join staff_roles role on role.role_key = role_permission.role_key
where role.role_key <> 'SYSTEM_ADMIN'
  and role_permission.permission_key not in (
      'ADMIN_ROLE_MANAGE',
      'ADMIN_ROLE_ASSIGN',
      'ADMIN_ROLE_ASSIGN_SENSITIVE'
  );

create table staff_role_access_requests (
    id bigint not null auto_increment,
    target_user_id bigint not null,
    requester_user_id bigint not null,
    approver_user_id bigint null,
    status enum('PENDING', 'APPROVED', 'REJECTED', 'STALE', 'CANCELLED') not null default 'PENDING',
    request_version int unsigned not null default 0,
    expected_security_token_version bigint unsigned not null,
    previous_role_keys json not null,
    expected_role_keys json not null,
    proposed_role_keys json not null,
    previous_permissions json not null,
    expected_permissions json not null,
    proposed_permissions json not null,
    role_versions json not null,
    reason varchar(500) not null,
    decision_reason varchar(500) null,
    submitted_at timestamp(6) not null,
    decided_at timestamp(6) null,
    final_role_keys json null,
    final_permissions json null,
    outcome varchar(80) null,
    pending_target_user_id bigint generated always as (
        case when status = 'PENDING' then target_user_id else null end
    ) stored,
    constraint pk_staff_role_access_requests primary key (id),
    constraint uk_staff_role_access_requests_pending_target unique (pending_target_user_id),
    constraint fk_staff_role_access_requests_target foreign key (target_user_id)
        references users (id),
    constraint fk_staff_role_access_requests_requester foreign key (requester_user_id)
        references users (id),
    constraint fk_staff_role_access_requests_approver foreign key (approver_user_id)
        references users (id),
    constraint chk_staff_role_access_requests_separation check (
        requester_user_id <> target_user_id
        and (approver_user_id is null or (
            approver_user_id <> requester_user_id and approver_user_id <> target_user_id
        ))
    ),
    index idx_staff_role_access_requests_status_submitted (status, submitted_at, id),
    index idx_staff_role_access_requests_target_submitted (target_user_id, submitted_at, id)
);
