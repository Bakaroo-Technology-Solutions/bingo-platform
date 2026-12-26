create table if not exists staff_ledger_permission_grant_history (
    migration_version varchar(12) not null,
    user_id bigint not null,
    permission_key varchar(80) not null,
    originally_granted_at timestamp(6) not null,
    retired_at timestamp(6) not null,
    constraint pk_staff_ledger_permission_grant_history
        primary key (migration_version, user_id, permission_key),
    constraint fk_staff_ledger_permission_grant_history_user
        foreign key (user_id) references users (id),
    constraint fk_staff_ledger_permission_grant_history_permission
        foreign key (permission_key) references staff_permissions (permission_key),
    index idx_staff_ledger_permission_grant_history_user (user_id, retired_at)
) engine=InnoDB;

drop trigger if exists trg_staff_ledger_permission_grant_history_no_update;
create trigger trg_staff_ledger_permission_grant_history_no_update
before update on staff_ledger_permission_grant_history
for each row
signal sqlstate '45000' set message_text = 'Retired ledger permission grant history is immutable';

drop trigger if exists trg_staff_ledger_permission_grant_history_no_delete;
create trigger trg_staff_ledger_permission_grant_history_no_delete
before delete on staff_ledger_permission_grant_history
for each row
signal sqlstate '45000' set message_text = 'Retired ledger permission grant history is immutable';

create table if not exists staff_ledger_permission_consolidation_impact (
    migration_version varchar(12) not null,
    user_id bigint not null,
    previous_role_keys json not null,
    resulting_role_keys json not null,
    previous_effective_permissions json not null,
    resulting_effective_permissions json not null,
    retired_direct_permissions json not null,
    permissions_added json not null,
    permissions_removed json not null,
    review_required boolean not null,
    review_reason varchar(500) null,
    previous_security_token_version bigint unsigned not null,
    resulting_security_token_version bigint unsigned not null,
    database_actor varchar(288) not null,
    audit_operation_id char(36) not null,
    completed_at timestamp(6) not null,
    constraint pk_staff_ledger_permission_consolidation_impact primary key (migration_version, user_id),
    constraint uk_staff_ledger_permission_consolidation_audit_operation unique (audit_operation_id),
    constraint fk_staff_ledger_permission_consolidation_user foreign key (user_id) references users (id),
    index idx_staff_ledger_permission_consolidation_review (migration_version, review_required)
) engine=InnoDB;

drop trigger if exists trg_staff_ledger_permission_consolidation_no_update;
create trigger trg_staff_ledger_permission_consolidation_no_update
before update on staff_ledger_permission_consolidation_impact
for each row
signal sqlstate '45000' set message_text = 'Ledger permission consolidation evidence is immutable';

drop trigger if exists trg_staff_ledger_permission_consolidation_no_delete;
create trigger trg_staff_ledger_permission_consolidation_no_delete
before delete on staff_ledger_permission_consolidation_impact
for each row
signal sqlstate '45000' set message_text = 'Ledger permission consolidation evidence is immutable';

drop temporary table if exists tmp_v167_affected_users;
create temporary table tmp_v167_affected_users (
    user_id bigint not null primary key
) engine=InnoDB;

drop temporary table if exists tmp_v167_previous_roles;
create temporary table tmp_v167_previous_roles (
    user_id bigint not null,
    role_key varchar(64) not null,
    primary key (user_id, role_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_previous_permissions;
create temporary table tmp_v167_previous_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_direct_permissions;
create temporary table tmp_v167_direct_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_resulting_permissions;
create temporary table tmp_v167_resulting_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_added_permissions;
create temporary table tmp_v167_added_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_removed_permissions;
create temporary table tmp_v167_removed_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_affected_role_users;
create temporary table tmp_v167_affected_role_users (
    user_id bigint not null primary key
) engine=InnoDB;

drop temporary table if exists tmp_v167_affected_direct_users;
create temporary table tmp_v167_affected_direct_users (
    user_id bigint not null primary key
) engine=InnoDB;

drop temporary table if exists tmp_v167_direct_permissions_review;
create temporary table tmp_v167_direct_permissions_review (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_resulting_permissions_review;
create temporary table tmp_v167_resulting_permissions_review (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_direct_permissions_flag;
create temporary table tmp_v167_direct_permissions_flag (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v167_resulting_permissions_flag;
create temporary table tmp_v167_resulting_permissions_flag (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

start transaction;

select role_key
from staff_roles
where role_key in ('SYSTEM_ADMIN', 'FINANCE_OFFICER', 'FINANCE_MANAGER', 'AUDITOR')
for update;

insert ignore into tmp_v167_affected_users (user_id)
select user_id from user_staff_permission_grants
union
select assignment.user_id
from user_staff_roles assignment
where assignment.role_key in ('FINANCE_OFFICER', 'FINANCE_MANAGER', 'AUDITOR')
union
select user_id
from staff_ledger_role_consolidation_impact
where migration_version = '166'
  and migration_outcome = 'APPROVAL_REQUIRED'
  and review_status_at_capture = 'OPEN'
union
select request.target_user_id
from staff_role_access_requests request
where request.status = 'PENDING'
  and (
      request.request_type = 'DIRECT_PERMISSION'
      or json_overlaps(request.proposed_role_keys, json_array('FINANCE_OFFICER', 'FINANCE_MANAGER', 'AUDITOR'))
      or json_overlaps(request.proposed_permissions, json_array(
          'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
          'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
      ))
  );

insert ignore into tmp_v167_affected_role_users (user_id)
select user_id from tmp_v167_affected_users;

insert ignore into tmp_v167_affected_direct_users (user_id)
select user_id from tmp_v167_affected_users;

select account.id
from users account
join tmp_v167_affected_users affected on affected.user_id = account.id
for update;

insert ignore into tmp_v167_previous_roles (user_id, role_key)
select assignment.user_id, assignment.role_key
from user_staff_roles assignment
join tmp_v167_affected_users affected on affected.user_id = assignment.user_id;

insert ignore into tmp_v167_previous_permissions (user_id, permission_key)
select assignment.user_id, role_permission.permission_key
from user_staff_roles assignment
join tmp_v167_affected_role_users affected on affected.user_id = assignment.user_id
join staff_roles role on role.role_key = assignment.role_key and role.active = true
join staff_role_permissions role_permission on role_permission.role_key = role.role_key
union
select direct_grant.user_id, direct_grant.permission_key
from user_staff_permission_grants direct_grant
join tmp_v167_affected_direct_users affected on affected.user_id = direct_grant.user_id;

insert ignore into tmp_v167_direct_permissions (user_id, permission_key)
select direct_grant.user_id, direct_grant.permission_key
from user_staff_permission_grants direct_grant;

insert into staff_ledger_permission_grant_history (
    migration_version, user_id, permission_key, originally_granted_at, retired_at
)
select '167', user_id, permission_key, granted_at, current_timestamp(6)
from user_staff_permission_grants;

insert ignore into staff_role_permissions (role_key, permission_key)
values
    ('FINANCE_OFFICER', 'FINANCE_LEDGER_BACKFILL_PREVIEW'),
    ('FINANCE_OFFICER', 'FINANCE_LEDGER_BACKFILL_PREPARE'),
    ('FINANCE_OFFICER', 'FINANCE_LEDGER_BACKFILL_EXECUTE'),
    ('FINANCE_MANAGER', 'FINANCE_LEDGER_BACKFILL_APPROVE'),
    ('FINANCE_MANAGER', 'ADMIN_AUDIT_VIEW'),
    ('AUDITOR', 'GATEWAY_RECONCILIATION_VIEW');

update staff_roles
set description = case role_key
        when 'FINANCE_OFFICER' then
            'Review financial records, verify and prepare transactions, investigate ledger discrepancies, prepare ledger backfill plans, and execute independently approved plans.'
        when 'FINANCE_MANAGER' then
            'Review financial controls and discrepancies, independently approve ledger backfill plans, approve financial transactions, and review financial audit history.'
        when 'AUDITOR' then
            'Read-only access to financial ledgers, reconciliation results, and audit history.'
    end,
    version = version + 1,
    updated_at = current_timestamp(6)
where role_key in ('FINANCE_OFFICER', 'FINANCE_MANAGER', 'AUDITOR')
  and system_protected = true
  and active = true;

insert ignore into tmp_v167_resulting_permissions (user_id, permission_key)
select assignment.user_id, role_permission.permission_key
from user_staff_roles assignment
join tmp_v167_affected_users affected on affected.user_id = assignment.user_id
join staff_roles role on role.role_key = assignment.role_key and role.active = true
join staff_role_permissions role_permission on role_permission.role_key = role.role_key;

insert ignore into tmp_v167_added_permissions (user_id, permission_key)
select resulting.user_id, resulting.permission_key
from tmp_v167_resulting_permissions resulting
left join tmp_v167_previous_permissions previous
    on previous.user_id = resulting.user_id
   and previous.permission_key = resulting.permission_key
where previous.permission_key is null;

insert ignore into tmp_v167_removed_permissions (user_id, permission_key)
select previous.user_id, previous.permission_key
from tmp_v167_previous_permissions previous
left join tmp_v167_resulting_permissions resulting
    on resulting.user_id = previous.user_id
   and resulting.permission_key = previous.permission_key
where resulting.permission_key is null;

insert ignore into tmp_v167_direct_permissions_review (user_id, permission_key)
select user_id, permission_key from tmp_v167_direct_permissions;

insert ignore into tmp_v167_resulting_permissions_review (user_id, permission_key)
select user_id, permission_key from tmp_v167_resulting_permissions;

insert ignore into tmp_v167_direct_permissions_flag (user_id, permission_key)
select user_id, permission_key from tmp_v167_direct_permissions;

insert ignore into tmp_v167_resulting_permissions_flag (user_id, permission_key)
select user_id, permission_key from tmp_v167_resulting_permissions;

insert into staff_ledger_permission_consolidation_impact (
    migration_version, user_id, previous_role_keys, resulting_role_keys,
    previous_effective_permissions, resulting_effective_permissions, retired_direct_permissions,
    permissions_added, permissions_removed, review_required, review_reason,
    previous_security_token_version, resulting_security_token_version,
    database_actor, audit_operation_id, completed_at
)
select
    '167',
    affected.user_id,
    coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select role_key
            from tmp_v167_previous_roles
            where user_id = affected.user_id
            order by role_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select assignment.role_key
            from user_staff_roles assignment
            where assignment.user_id = affected.user_id
            order by assignment.role_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select permission_key
            from tmp_v167_previous_permissions
            where user_id = affected.user_id
            order by permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select permission_key
            from tmp_v167_resulting_permissions
            where user_id = affected.user_id
            order by permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select permission_key
            from tmp_v167_direct_permissions
            where user_id = affected.user_id
            order by permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select permission_key
            from tmp_v167_added_permissions
            where user_id = affected.user_id
            order by permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select permission_key
            from tmp_v167_removed_permissions
            where user_id = affected.user_id
            order by permission_key
        ) ordered
    ), json_array()),
    exists (
        select 1
        from tmp_v167_direct_permissions_flag direct_permission
        left join tmp_v167_resulting_permissions_flag resulting
            on resulting.user_id = direct_permission.user_id
           and resulting.permission_key = direct_permission.permission_key
        where direct_permission.user_id = affected.user_id
          and resulting.permission_key is null
    ) or exists (
        select 1
        from staff_ledger_role_consolidation_impact prior_impact
        where prior_impact.migration_version = '166'
          and prior_impact.user_id = affected.user_id
          and prior_impact.migration_outcome = 'APPROVAL_REQUIRED'
          and prior_impact.review_status_at_capture = 'OPEN'
    ),
    case
      when exists (
            select 1
            from tmp_v167_direct_permissions_review direct_permission
            left join tmp_v167_resulting_permissions_review resulting
                on resulting.user_id = direct_permission.user_id
               and resulting.permission_key = direct_permission.permission_key
            where direct_permission.user_id = affected.user_id
              and resulting.permission_key is null
        ) then
            'Previous direct permissions are not covered by assigned active roles; no replacement finance roles were assigned.'
      when exists (
            select 1
            from staff_ledger_role_consolidation_impact prior_impact
            where prior_impact.migration_version = '166'
              and prior_impact.user_id = affected.user_id
              and prior_impact.migration_outcome = 'APPROVAL_REQUIRED'
              and prior_impact.review_status_at_capture = 'OPEN'
        ) then
            'V166 role consolidation requires authorized assignment review; no replacement finance roles were assigned.'
      else null
    end,
    account.security_token_version,
    account.security_token_version + 1,
    current_user(),
    uuid(),
    current_timestamp(6)
from tmp_v167_affected_users affected
join users account on account.id = affected.user_id;

update users account
join tmp_v167_affected_users affected on affected.user_id = account.id
set account.security_token_version = account.security_token_version + 1,
    account.updated_at = current_timestamp(6);

insert ignore into audit_log_entries (
    actor_user_id, action, target_type, target_id, reason, operation_id, metadata_json, created_at
)
select
    null,
    'LEDGER_PERMISSION_ROLE_CONSOLIDATION',
    'USER',
    impact.user_id,
    'Ledger authorization consolidated into staff roles by Flyway V167.',
    impact.audit_operation_id,
    json_object(
        'migrationVersion', impact.migration_version,
        'previousRoleKeys', impact.previous_role_keys,
        'resultingRoleKeys', impact.resulting_role_keys,
        'previousEffectivePermissions', impact.previous_effective_permissions,
        'resultingEffectivePermissions', impact.resulting_effective_permissions,
        'retiredDirectPermissions', impact.retired_direct_permissions,
        'permissionsAdded', impact.permissions_added,
        'permissionsRemoved', impact.permissions_removed,
        'reviewRequired', impact.review_required,
        'reviewReason', impact.review_reason,
        'changedBy', impact.database_actor,
        'changedAt', impact.completed_at
    ),
    impact.completed_at
from staff_ledger_permission_consolidation_impact impact
where impact.migration_version = '167';

update staff_role_access_requests request
set request.status = 'STALE',
    request.request_version = request.request_version + 1,
    request.decided_at = current_timestamp(6),
    request.decision_reason = case
        when request.request_type = 'DIRECT_PERMISSION' then
            'Direct ledger permission requests were retired by V167; submit an authorized role assignment request.'
        else
            'Role permissions changed in V167; submit a new role assignment request for review.'
    end,
    request.final_role_keys = coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select assignment.role_key
            from user_staff_roles assignment
            where assignment.user_id = request.target_user_id
            order by assignment.role_key
        ) ordered
    ), json_array()),
    request.final_permissions = coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select permission_key
            from tmp_v167_resulting_permissions
            where user_id = request.target_user_id
            order by permission_key
        ) ordered
    ), json_array()),
    request.outcome = case
        when request.request_type = 'DIRECT_PERMISSION' then 'DIRECT_LEDGER_REQUEST_RETIRED_V167'
        else 'ROLE_PERMISSION_TEMPLATE_CHANGED_V167'
    end
where request.status = 'PENDING'
  and (
      request.request_type = 'DIRECT_PERMISSION'
      or exists (
          select 1
          from tmp_v167_affected_users affected
          where affected.user_id = request.target_user_id
      )
      or json_overlaps(request.proposed_role_keys, json_array('FINANCE_OFFICER', 'FINANCE_MANAGER', 'AUDITOR'))
      or json_overlaps(request.proposed_permissions, json_array(
          'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
          'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
      ))
  );

commit;

drop table user_staff_permission_grants;

alter table staff_role_access_requests
    add constraint ck_staff_role_access_requests_no_pending_direct
    check (request_type = 'ROLE_ASSIGNMENT' or status <> 'PENDING');
