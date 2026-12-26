create table user_staff_permission_grants (
    user_id bigint not null,
    permission_key varchar(80) not null,
    granted_at timestamp(6) not null default current_timestamp(6),
    constraint pk_user_staff_permission_grants primary key (user_id, permission_key),
    constraint fk_user_staff_permission_grants_user foreign key (user_id) references users (id),
    constraint fk_user_staff_permission_grants_permission foreign key (permission_key)
        references staff_permissions (permission_key)
) engine=InnoDB;

alter table staff_role_access_requests
    add column request_type enum('ROLE_ASSIGNMENT', 'DIRECT_PERMISSION') not null default 'ROLE_ASSIGNMENT',
    add column requested_direct_permissions json null;

update staff_role_access_requests
set requested_direct_permissions = json_array()
where requested_direct_permissions is null;

create table staff_ledger_role_consolidation_impact (
    migration_version varchar(12) not null,
    user_id bigint not null,
    source_role_keys json not null,
    recommended_finance_roles json not null,
    applied_role_keys json not null,
    previous_permissions json not null,
    applied_permissions json not null,
    retained_permissions json not null,
    removed_permissions json not null,
    additional_permissions json not null,
    migrated_direct_permissions json not null,
    migration_outcome enum('MIGRATED', 'APPROVAL_REQUIRED') not null,
    review_status_at_capture enum('NOT_REQUIRED', 'OPEN') not null,
    account_status varchar(20) not null,
    identity_type varchar(20) not null,
    previous_security_token_version bigint unsigned not null,
    resulting_security_token_version bigint unsigned not null,
    database_actor varchar(288) not null,
    audit_operation_id char(36) not null,
    completed_at timestamp(6) not null,
    constraint pk_staff_ledger_role_consolidation_impact primary key (migration_version, user_id),
    constraint uk_staff_ledger_role_consolidation_audit_operation unique (audit_operation_id),
    constraint fk_staff_ledger_role_consolidation_user foreign key (user_id) references users (id),
    index idx_staff_ledger_role_consolidation_outcome
        (migration_version, migration_outcome, review_status_at_capture)
) engine=InnoDB;

drop trigger if exists trg_staff_ledger_role_consolidation_no_update;
create trigger trg_staff_ledger_role_consolidation_no_update
before update on staff_ledger_role_consolidation_impact
for each row
signal sqlstate '45000' set message_text = 'Ledger role consolidation evidence is immutable';

drop trigger if exists trg_staff_ledger_role_consolidation_no_delete;
create trigger trg_staff_ledger_role_consolidation_no_delete
before delete on staff_ledger_role_consolidation_impact
for each row
signal sqlstate '45000' set message_text = 'Ledger role consolidation evidence is immutable';

drop temporary table if exists tmp_v166_ledger_role_mapping;
create temporary table tmp_v166_ledger_role_mapping (
    source_role_key varchar(64) not null primary key,
    target_role_key varchar(64) not null
) engine=InnoDB;

insert into tmp_v166_ledger_role_mapping (source_role_key, target_role_key)
values
    ('LEDGER_BACKFILL_PREPARER', 'FINANCE_OFFICER'),
    ('LEDGER_BACKFILL_APPROVER', 'FINANCE_MANAGER'),
    ('LEDGER_BACKFILL_EXECUTOR', 'FINANCE_OFFICER'),
    ('FINANCE_LEDGER_PREPARER', 'FINANCE_OFFICER'),
    ('FINANCE_LEDGER_APPROVER', 'FINANCE_MANAGER'),
    ('FINANCE_LEDGER_EXECUTOR', 'FINANCE_OFFICER');

drop temporary table if exists tmp_v166_affected_users;
create temporary table tmp_v166_affected_users (
    user_id bigint not null primary key
) engine=InnoDB;

drop temporary table if exists tmp_v166_previous_roles;
create temporary table tmp_v166_previous_roles (
    user_id bigint not null,
    role_key varchar(64) not null,
    primary key (user_id, role_key)
) engine=InnoDB;

drop temporary table if exists tmp_v166_previous_permissions;
create temporary table tmp_v166_previous_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v166_recommended_roles;
create temporary table tmp_v166_recommended_roles (
    user_id bigint not null,
    role_key varchar(64) not null,
    primary key (user_id, role_key)
) engine=InnoDB;

drop temporary table if exists tmp_v166_direct_permissions;
create temporary table tmp_v166_direct_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v166_additional_permissions;
create temporary table tmp_v166_additional_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_v166_impact;
create temporary table tmp_v166_impact (
    user_id bigint not null primary key,
    source_role_keys json not null,
    recommended_finance_roles json not null,
    applied_role_keys json not null,
    previous_permissions json not null,
    applied_permissions json not null,
    retained_permissions json not null,
    removed_permissions json not null,
    additional_permissions json not null,
    migrated_direct_permissions json not null,
    migration_outcome enum('MIGRATED', 'APPROVAL_REQUIRED') not null,
    review_status_at_capture enum('NOT_REQUIRED', 'OPEN') not null,
    account_status varchar(20) not null,
    identity_type varchar(20) not null,
    previous_security_token_version bigint unsigned not null,
    resulting_security_token_version bigint unsigned not null,
    database_actor varchar(288) not null,
    audit_operation_id char(36) not null,
    completed_at timestamp(6) not null
) engine=InnoDB;

start transaction;

select role_key
from staff_roles
where role_key in (
    'SYSTEM_ADMIN', 'FINANCE_OFFICER', 'FINANCE_MANAGER',
    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR'
)
for update;

insert into tmp_v166_affected_users (user_id)
select distinct assignment.user_id
from user_staff_roles assignment
left join staff_role_permissions role_permission on role_permission.role_key = assignment.role_key
where assignment.role_key in (
        'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
        'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
    )
   or role_permission.permission_key in (
        'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
        'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
    );

select account.id
from users account
join tmp_v166_affected_users affected on affected.user_id = account.id
for update;

insert into tmp_v166_previous_roles (user_id, role_key)
select assignment.user_id, assignment.role_key
from user_staff_roles assignment
join tmp_v166_affected_users affected on affected.user_id = assignment.user_id;

insert into tmp_v166_previous_permissions (user_id, permission_key)
select distinct assignment.user_id, role_permission.permission_key
from user_staff_roles assignment
join tmp_v166_affected_users affected on affected.user_id = assignment.user_id
join staff_roles role on role.role_key = assignment.role_key and role.active = true
join staff_role_permissions role_permission on role_permission.role_key = role.role_key;

insert into tmp_v166_recommended_roles (user_id, role_key)
select distinct previous.user_id, mapping.target_role_key
from tmp_v166_previous_roles previous
join tmp_v166_ledger_role_mapping mapping on mapping.source_role_key = previous.role_key
union
select distinct previous.user_id,
       case previous.permission_key
           when 'FINANCE_LEDGER_BACKFILL_APPROVE' then 'FINANCE_MANAGER'
           else 'FINANCE_OFFICER'
       end
from tmp_v166_previous_permissions previous
where previous.permission_key in (
    'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
    'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
);

create temporary table tmp_v166_direct_existing_roles as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_direct_finance_officer_roles as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_direct_finance_manager_roles as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_direct_previous_permissions as select * from tmp_v166_previous_permissions;

insert into tmp_v166_direct_permissions (user_id, permission_key)
select distinct previous.user_id, previous.permission_key
from tmp_v166_previous_permissions previous
join tmp_v166_previous_roles source_role on source_role.user_id = previous.user_id
join tmp_v166_ledger_role_mapping mapping on mapping.source_role_key = source_role.role_key
where previous.permission_key = 'FINANCE_LEDGER_VIEW'
  and not exists (
      select 1
      from tmp_v166_direct_existing_roles existing
      join staff_role_permissions role_permission on role_permission.role_key = existing.role_key
      where existing.user_id = previous.user_id
        and existing.role_key not in (
            'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
            'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
        )
        and role_permission.permission_key = 'FINANCE_LEDGER_VIEW'
  )
union
select previous.user_id, previous.permission_key
from tmp_v166_direct_previous_permissions previous
where (
        previous.permission_key in (
            'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
            'FINANCE_LEDGER_BACKFILL_EXECUTE'
        )
        and exists (
            select 1 from tmp_v166_direct_finance_officer_roles finance_role
            where finance_role.user_id = previous.user_id and finance_role.role_key = 'FINANCE_OFFICER'
        )
    )
    or (
        previous.permission_key = 'FINANCE_LEDGER_BACKFILL_APPROVE'
        and exists (
            select 1 from tmp_v166_direct_finance_manager_roles finance_role
            where finance_role.user_id = previous.user_id and finance_role.role_key = 'FINANCE_MANAGER'
        )
    );

insert into tmp_v166_additional_permissions (user_id, permission_key)
select distinct recommended.user_id, role_permission.permission_key
from tmp_v166_recommended_roles recommended
join staff_role_permissions role_permission on role_permission.role_key = recommended.role_key
left join tmp_v166_previous_permissions previous
    on previous.user_id = recommended.user_id
   and previous.permission_key = role_permission.permission_key
where previous.permission_key is null;

insert ignore into user_staff_permission_grants (user_id, permission_key)
select user_id, permission_key
from tmp_v166_direct_permissions;

update staff_roles
set system_protected = false,
    active = false,
    version = version + 1,
    updated_at = current_timestamp(6)
where role_key in (
    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
    'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
)
  and (system_protected = true or active = true);

delete from user_staff_roles
where role_key in (
    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
    'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
);

delete from staff_role_permissions
where role_key in (
    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
    'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
)
   or permission_key in (
        'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
        'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
    );

delete from staff_role_delegation_permissions
where permission_key in (
    'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
    'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
);

insert into staff_role_delegation_permissions (role_key, permission_key, created_at)
select 'SYSTEM_ADMIN', permission_key, current_timestamp(6)
from staff_permissions
where permission_key in (
    'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
    'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
);

create temporary table tmp_v166_impact_roles_01 as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_impact_roles_02 as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_impact_roles_03 as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_impact_roles_04 as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_impact_roles_05 as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_impact_roles_06 as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_impact_roles_07 as select * from tmp_v166_previous_roles;
create temporary table tmp_v166_impact_permissions_01 as select * from tmp_v166_previous_permissions;
create temporary table tmp_v166_impact_permissions_02 as select * from tmp_v166_previous_permissions;
create temporary table tmp_v166_impact_permissions_03 as select * from tmp_v166_previous_permissions;
create temporary table tmp_v166_impact_permissions_04 as select * from tmp_v166_previous_permissions;
create temporary table tmp_v166_impact_permissions_05 as select * from tmp_v166_previous_permissions;
create temporary table tmp_v166_impact_direct_01 as select * from tmp_v166_direct_permissions;
create temporary table tmp_v166_impact_direct_02 as select * from tmp_v166_direct_permissions;
create temporary table tmp_v166_impact_direct_03 as select * from tmp_v166_direct_permissions;
create temporary table tmp_v166_impact_direct_04 as select * from tmp_v166_direct_permissions;
create temporary table tmp_v166_impact_direct_05 as select * from tmp_v166_direct_permissions;
create temporary table tmp_v166_impact_direct_06 as select * from tmp_v166_direct_permissions;
create temporary table tmp_v166_impact_recommended_01 as select * from tmp_v166_recommended_roles;
create temporary table tmp_v166_impact_recommended_02 as select * from tmp_v166_recommended_roles;
create temporary table tmp_v166_impact_recommended_03 as select * from tmp_v166_recommended_roles;

insert into tmp_v166_impact (
    user_id, source_role_keys, recommended_finance_roles, applied_role_keys,
    previous_permissions, applied_permissions, retained_permissions, removed_permissions,
    additional_permissions, migrated_direct_permissions, migration_outcome, review_status_at_capture,
    account_status, identity_type, previous_security_token_version,
    resulting_security_token_version, database_actor, audit_operation_id, completed_at
)
select
    affected.user_id,
    coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select previous.role_key
            from tmp_v166_impact_roles_01 previous
            join tmp_v166_ledger_role_mapping mapping on mapping.source_role_key = previous.role_key
            where previous.user_id = affected.user_id
            order by previous.role_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select recommended.role_key
            from tmp_v166_impact_recommended_01 recommended
            where recommended.user_id = affected.user_id
            order by recommended.role_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select previous.role_key
            from tmp_v166_impact_roles_02 previous
            where previous.user_id = affected.user_id
              and previous.role_key not in (
                  'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
                  'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
              )
            order by previous.role_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select previous.permission_key
            from tmp_v166_impact_permissions_01 previous
            where previous.user_id = affected.user_id
            order by previous.permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select distinct permission.permission_key
            from (
                select role_permission.permission_key
                from tmp_v166_impact_roles_03 assigned
                join staff_roles role on role.role_key = assigned.role_key and role.active = true
                join staff_role_permissions role_permission on role_permission.role_key = role.role_key
                where assigned.user_id = affected.user_id
                  and assigned.role_key not in (
                      'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
                      'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                  )
                union
                select direct.permission_key
                from tmp_v166_impact_direct_01 direct
                where direct.user_id = affected.user_id
            ) permission
            order by permission.permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select applied.permission_key
            from (
                select role_permission.permission_key
                from tmp_v166_impact_roles_04 assigned
                join staff_roles role on role.role_key = assigned.role_key and role.active = true
                join staff_role_permissions role_permission on role_permission.role_key = role.role_key
                where assigned.user_id = affected.user_id
                  and assigned.role_key not in (
                      'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
                      'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                  )
                union
                select direct.permission_key
                from tmp_v166_impact_direct_02 direct
                where direct.user_id = affected.user_id
            ) applied
            join tmp_v166_impact_permissions_02 previous
              on previous.user_id = affected.user_id
             and previous.permission_key = applied.permission_key
            order by applied.permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select previous.permission_key
            from tmp_v166_impact_permissions_03 previous
            where previous.user_id = affected.user_id
              and not exists (
                  select 1
                  from (
                      select role_permission.permission_key
                      from tmp_v166_impact_roles_05 assigned
                      join staff_roles role on role.role_key = assigned.role_key and role.active = true
                      join staff_role_permissions role_permission on role_permission.role_key = role.role_key
                      where assigned.user_id = affected.user_id
                        and assigned.role_key not in (
                            'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
                            'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                        )
                      union
                      select direct.permission_key
                      from tmp_v166_impact_direct_03 direct
                      where direct.user_id = affected.user_id
                  ) applied
                  where applied.permission_key = previous.permission_key
              )
            order by previous.permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select additional.permission_key
            from tmp_v166_additional_permissions additional
            where additional.user_id = affected.user_id
            order by additional.permission_key
        ) ordered
    ), json_array()),
    coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select direct.permission_key
            from tmp_v166_impact_direct_04 direct
            where direct.user_id = affected.user_id
            order by direct.permission_key
        ) ordered
    ), json_array()),
    if(
        exists (
            select 1
            from tmp_v166_impact_recommended_02 recommended
            where recommended.user_id = affected.user_id
              and not exists (
                  select 1
                  from tmp_v166_impact_roles_06 previous
                  where previous.user_id = affected.user_id
                    and previous.role_key = recommended.role_key
              )
        )
        or exists (
            select 1
            from tmp_v166_impact_permissions_04 previous
            where previous.user_id = affected.user_id
              and previous.permission_key in (
                  'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                  'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
              )
              and not exists (
                  select 1 from tmp_v166_impact_direct_05 direct
                  where direct.user_id = affected.user_id
                    and direct.permission_key = previous.permission_key
              )
        ),
        'APPROVAL_REQUIRED', 'MIGRATED'),
    if(
        exists (
            select 1
            from tmp_v166_impact_recommended_03 recommended
            where recommended.user_id = affected.user_id
              and not exists (
                  select 1
                  from tmp_v166_impact_roles_07 previous
                  where previous.user_id = affected.user_id
                    and previous.role_key = recommended.role_key
              )
        )
        or exists (
            select 1
            from tmp_v166_impact_permissions_05 previous
            where previous.user_id = affected.user_id
              and previous.permission_key in (
                  'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                  'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
              )
              and not exists (
                  select 1 from tmp_v166_impact_direct_06 direct
                  where direct.user_id = affected.user_id
                    and direct.permission_key = previous.permission_key
              )
        ),
        'OPEN', 'NOT_REQUIRED'),
    account.status,
    account.identity_type,
    account.security_token_version,
    account.security_token_version + 1,
    current_user(),
    uuid(),
    current_timestamp(6)
from tmp_v166_affected_users affected
join users account on account.id = affected.user_id;

insert ignore into staff_ledger_role_consolidation_impact (
    migration_version, user_id, source_role_keys, recommended_finance_roles, applied_role_keys,
    previous_permissions, applied_permissions, retained_permissions, removed_permissions,
    additional_permissions, migrated_direct_permissions, migration_outcome, review_status_at_capture,
    account_status, identity_type, previous_security_token_version, resulting_security_token_version,
    database_actor, audit_operation_id, completed_at
)
select
    '166', user_id, source_role_keys, recommended_finance_roles, applied_role_keys,
    previous_permissions, applied_permissions, retained_permissions, removed_permissions,
    additional_permissions, migrated_direct_permissions, migration_outcome, review_status_at_capture,
    account_status, identity_type, previous_security_token_version, resulting_security_token_version,
    database_actor, audit_operation_id, completed_at
from tmp_v166_impact;

update users account
join tmp_v166_affected_users affected on affected.user_id = account.id
set account.security_token_version = account.security_token_version + 1,
    account.updated_at = current_timestamp(6);

insert ignore into audit_log_entries (
    actor_user_id, action, target_type, target_id, reason, operation_id, metadata_json, created_at
)
select
    null,
    'LEDGER_ROLE_CONSOLIDATION',
    'USER',
    impact.user_id,
    'Ledger backfill roles consolidated by Flyway V166.',
    impact.audit_operation_id,
    json_object(
        'migrationVersion', impact.migration_version,
        'sourceRoleKeys', impact.source_role_keys,
        'recommendedFinanceRoles', impact.recommended_finance_roles,
        'appliedRoleKeys', impact.applied_role_keys,
        'previousPermissions', impact.previous_permissions,
        'appliedPermissions', impact.applied_permissions,
        'retainedPermissions', impact.retained_permissions,
        'removedPermissions', impact.removed_permissions,
        'additionalPermissions', impact.additional_permissions,
        'migratedDirectPermissions', impact.migrated_direct_permissions,
        'outcome', impact.migration_outcome,
        'reviewStatusAtCapture', impact.review_status_at_capture
    ),
    impact.completed_at
from staff_ledger_role_consolidation_impact impact
where impact.migration_version = '166';

update staff_role_access_requests request
set request.status = 'STALE',
    request.request_version = request.request_version + 1,
    request.decided_at = current_timestamp(6),
    request.decision_reason =
        'The ledger role catalog changed in V166. Submit a new request for reviewed finance eligibility and direct access.',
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
            select distinct permission.permission_key
            from (
                select role_permission.permission_key
                from user_staff_roles assignment
                join staff_roles role on role.role_key = assignment.role_key and role.active = true
                join staff_role_permissions role_permission on role_permission.role_key = role.role_key
                where assignment.user_id = request.target_user_id
                union
                select direct_grant.permission_key
                from user_staff_permission_grants direct_grant
                where direct_grant.user_id = request.target_user_id
            ) permission
            order by permission.permission_key
        ) ordered
    ), json_array()),
    request.outcome = 'LEDGER_ROLE_CONSOLIDATION_V166'
where request.status = 'PENDING'
  and (
      exists (
          select 1 from tmp_v166_affected_users affected
          where affected.user_id = request.target_user_id
      )
      or json_overlaps(
          request.proposed_role_keys,
          json_array(
              'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
              'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
          )
      )
      or json_overlaps(
          request.proposed_permissions,
          json_array(
              'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
              'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
          )
      )
  );

commit;
