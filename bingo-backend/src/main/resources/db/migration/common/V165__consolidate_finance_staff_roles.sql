create table if not exists staff_finance_role_consolidation_impact (
    migration_version varchar(12) not null,
    user_id bigint not null,
    source_role_keys json not null,
    role_mapping_json json not null,
    previous_role_keys json not null,
    proposed_role_keys json not null,
    applied_role_keys json not null,
    previous_permissions json not null,
    applied_permissions json not null,
    retained_permissions json not null,
    removed_permissions json not null,
    additional_permissions json not null,
    approval_required_role_keys json not null,
    migration_outcome enum('MIGRATED', 'APPROVAL_REQUIRED') not null,
    review_status_at_capture enum('NOT_REQUIRED', 'OPEN') not null,
    account_status varchar(20) not null,
    identity_type varchar(20) not null,
    previous_security_token_version bigint unsigned not null,
    resulting_security_token_version bigint unsigned not null,
    database_actor varchar(288) not null,
    audit_operation_id char(36) not null,
    completed_at timestamp(6) not null,
    constraint pk_staff_finance_role_consolidation_impact primary key (migration_version, user_id),
    constraint uk_staff_finance_role_consolidation_audit_operation unique (audit_operation_id),
    constraint fk_staff_finance_role_consolidation_user foreign key (user_id) references users (id),
    index idx_staff_finance_role_consolidation_outcome
        (migration_version, migration_outcome, review_status_at_capture)
);

drop trigger if exists trg_staff_finance_role_consolidation_no_update;
create trigger trg_staff_finance_role_consolidation_no_update
before update on staff_finance_role_consolidation_impact
for each row
signal sqlstate '45000' set message_text = 'Finance role consolidation evidence is immutable';

drop trigger if exists trg_staff_finance_role_consolidation_no_delete;
create trigger trg_staff_finance_role_consolidation_no_delete
before delete on staff_finance_role_consolidation_impact
for each row
signal sqlstate '45000' set message_text = 'Finance role consolidation evidence is immutable';

drop temporary table if exists tmp_finance_role_consolidation_mapping;
create temporary table tmp_finance_role_consolidation_mapping (
    source_role_key varchar(64) not null primary key,
    target_role_key varchar(64) not null
) engine=InnoDB;

insert into tmp_finance_role_consolidation_mapping (source_role_key, target_role_key)
values
    ('FINANCE_OFFICER', 'FINANCE_OFFICER'),
    ('FINANCE_APPROVER', 'FINANCE_MANAGER'),
    ('FINANCE_POLICY_MANAGER', 'FINANCE_MANAGER'),
    ('FINANCE_LEDGER_PREPARER', 'LEDGER_BACKFILL_PREPARER'),
    ('FINANCE_LEDGER_APPROVER', 'LEDGER_BACKFILL_APPROVER'),
    ('FINANCE_LEDGER_EXECUTOR', 'LEDGER_BACKFILL_EXECUTOR');

drop temporary table if exists tmp_finance_role_consolidation_target_permissions;
create temporary table tmp_finance_role_consolidation_target_permissions (
    role_key varchar(64) not null,
    permission_key varchar(80) not null,
    primary key (role_key, permission_key)
) engine=InnoDB;

insert into tmp_finance_role_consolidation_target_permissions (role_key, permission_key)
values
    ('FINANCE_OFFICER', 'DASHBOARD_VIEW'),
    ('FINANCE_OFFICER', 'FINANCE_DEPOSIT_VIEW'),
    ('FINANCE_OFFICER', 'FINANCE_DEPOSIT_EVIDENCE_RECORD'),
    ('FINANCE_OFFICER', 'FINANCE_DEPOSIT_VERIFY'),
    ('FINANCE_OFFICER', 'FINANCE_DEPOSIT_APPROVAL_PREPARE'),
    ('FINANCE_OFFICER', 'FINANCE_WITHDRAWAL_VIEW'),
    ('FINANCE_OFFICER', 'FINANCE_WITHDRAWAL_PREPARE'),
    ('FINANCE_OFFICER', 'FINANCE_TRANSFER_VIEW'),
    ('FINANCE_OFFICER', 'FINANCE_LEDGER_VIEW'),
    ('FINANCE_OFFICER', 'FINANCE_WALLET_ADJUSTMENT_VIEW'),
    ('FINANCE_OFFICER', 'FINANCE_WALLET_ADJUSTMENT_REQUEST'),
    ('FINANCE_OFFICER', 'GAME_CLAIM_REVIEW'),
    ('FINANCE_OFFICER', 'GATEWAY_RECONCILIATION_VIEW'),
    ('FINANCE_OFFICER', 'REPORT_VIEW'),
    ('FINANCE_MANAGER', 'DASHBOARD_VIEW'),
    ('FINANCE_MANAGER', 'FINANCE_DEPOSIT_VIEW'),
    ('FINANCE_MANAGER', 'FINANCE_DEPOSIT_CONFIRM'),
    ('FINANCE_MANAGER', 'FINANCE_DEPOSIT_REJECT'),
    ('FINANCE_MANAGER', 'FINANCE_WITHDRAWAL_VIEW'),
    ('FINANCE_MANAGER', 'FINANCE_WITHDRAWAL_CONFIRM'),
    ('FINANCE_MANAGER', 'FINANCE_WITHDRAWAL_REJECT'),
    ('FINANCE_MANAGER', 'FINANCE_TRANSFER_VIEW'),
    ('FINANCE_MANAGER', 'FINANCE_LEDGER_VIEW'),
    ('FINANCE_MANAGER', 'FINANCE_WALLET_ADJUSTMENT_VIEW'),
    ('FINANCE_MANAGER', 'FINANCE_WALLET_ADJUSTMENT_APPROVE'),
    ('FINANCE_MANAGER', 'FINANCE_WALLET_ADJUSTMENT_REJECT'),
    ('FINANCE_MANAGER', 'GAME_CLAIM_REVIEW'),
    ('FINANCE_MANAGER', 'GAME_CLAIM_APPROVE'),
    ('FINANCE_MANAGER', 'GAME_CLAIM_REJECT'),
    ('FINANCE_MANAGER', 'FINANCE_DEPOSIT_POLICY_MANAGE'),
    ('FINANCE_MANAGER', 'FINANCE_WITHDRAWAL_POLICY_MANAGE'),
    ('FINANCE_MANAGER', 'FINANCE_TRANSFER_POLICY_MANAGE'),
    ('FINANCE_MANAGER', 'FINANCE_PRIZE_CREDIT_CONTROL'),
    ('FINANCE_MANAGER', 'GATEWAY_RECONCILIATION_VIEW'),
    ('FINANCE_MANAGER', 'REPORT_VIEW'),
    ('LEDGER_BACKFILL_PREPARER', 'FINANCE_LEDGER_VIEW'),
    ('LEDGER_BACKFILL_PREPARER', 'FINANCE_LEDGER_BACKFILL_PREVIEW'),
    ('LEDGER_BACKFILL_PREPARER', 'FINANCE_LEDGER_BACKFILL_PREPARE'),
    ('LEDGER_BACKFILL_APPROVER', 'FINANCE_LEDGER_VIEW'),
    ('LEDGER_BACKFILL_APPROVER', 'FINANCE_LEDGER_BACKFILL_APPROVE'),
    ('LEDGER_BACKFILL_EXECUTOR', 'FINANCE_LEDGER_VIEW'),
    ('LEDGER_BACKFILL_EXECUTOR', 'FINANCE_LEDGER_BACKFILL_EXECUTE');

drop temporary table if exists tmp_finance_role_consolidation_affected_users;
create temporary table tmp_finance_role_consolidation_affected_users (
    user_id bigint not null primary key
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_previous_roles;
create temporary table tmp_finance_role_consolidation_previous_roles (
    user_id bigint not null,
    role_key varchar(64) not null,
    primary key (user_id, role_key)
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_previous_permissions;
create temporary table tmp_finance_role_consolidation_previous_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_candidate_roles;
create temporary table tmp_finance_role_consolidation_candidate_roles (
    user_id bigint not null,
    source_role_key varchar(64) not null,
    target_role_key varchar(64) not null,
    primary key (user_id, source_role_key)
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_safe_roles;
create temporary table tmp_finance_role_consolidation_safe_roles (
    user_id bigint not null,
    role_key varchar(64) not null,
    primary key (user_id, role_key)
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_proposed_roles;
create temporary table tmp_finance_role_consolidation_proposed_roles (
    user_id bigint not null,
    role_key varchar(64) not null,
    primary key (user_id, role_key)
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_applied_roles;
create temporary table tmp_finance_role_consolidation_applied_roles (
    user_id bigint not null,
    role_key varchar(64) not null,
    primary key (user_id, role_key)
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_proposed_permissions;
create temporary table tmp_finance_role_consolidation_proposed_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_applied_permissions;
create temporary table tmp_finance_role_consolidation_applied_permissions (
    user_id bigint not null,
    permission_key varchar(80) not null,
    primary key (user_id, permission_key)
) engine=InnoDB;

drop temporary table if exists tmp_finance_role_consolidation_impact_snapshot;
create temporary table tmp_finance_role_consolidation_impact_snapshot (
    user_id bigint not null primary key,
    source_role_keys json null,
    role_mapping_json json null,
    previous_role_keys json null,
    proposed_role_keys json null,
    applied_role_keys json null,
    previous_permissions json null,
    applied_permissions json null,
    retained_permissions json null,
    removed_permissions json null,
    additional_permissions json null,
    approval_required_role_keys json null,
    migration_outcome enum('MIGRATED', 'APPROVAL_REQUIRED') null,
    review_status_at_capture enum('NOT_REQUIRED', 'OPEN') null,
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
    'SYSTEM_ADMIN', 'FINANCE_OFFICER', 'FINANCE_APPROVER', 'FINANCE_POLICY_MANAGER',
    'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
)
for update;

insert into tmp_finance_role_consolidation_affected_users (user_id)
select distinct assignment.user_id
from user_staff_roles assignment
join tmp_finance_role_consolidation_mapping mapping
  on mapping.source_role_key = assignment.role_key;

select account.id
from users account
join tmp_finance_role_consolidation_affected_users affected on affected.user_id = account.id
for update;

insert into tmp_finance_role_consolidation_previous_roles (user_id, role_key)
select assignment.user_id, assignment.role_key
from user_staff_roles assignment
join tmp_finance_role_consolidation_affected_users affected on affected.user_id = assignment.user_id;

insert into tmp_finance_role_consolidation_previous_permissions (user_id, permission_key)
select distinct assignment.user_id, role_permission.permission_key
from user_staff_roles assignment
join tmp_finance_role_consolidation_affected_users affected on affected.user_id = assignment.user_id
join staff_roles role on role.role_key = assignment.role_key and role.active = true
join staff_role_permissions role_permission on role_permission.role_key = role.role_key;

insert into tmp_finance_role_consolidation_candidate_roles (user_id, source_role_key, target_role_key)
select previous.user_id, previous.role_key, mapping.target_role_key
from tmp_finance_role_consolidation_previous_roles previous
join tmp_finance_role_consolidation_mapping mapping on mapping.source_role_key = previous.role_key;

insert into tmp_finance_role_consolidation_safe_roles (user_id, role_key)
select distinct candidate.user_id, candidate.target_role_key
from tmp_finance_role_consolidation_candidate_roles candidate
where not exists (
    select 1
    from tmp_finance_role_consolidation_target_permissions required_permission
    where required_permission.role_key = candidate.target_role_key
      and not exists (
          select 1
          from tmp_finance_role_consolidation_previous_permissions previous_permission
          where previous_permission.user_id = candidate.user_id
            and previous_permission.permission_key = required_permission.permission_key
      )
);

insert into tmp_finance_role_consolidation_proposed_roles (user_id, role_key)
select previous.user_id, previous.role_key
from tmp_finance_role_consolidation_previous_roles previous
left join tmp_finance_role_consolidation_mapping mapping on mapping.source_role_key = previous.role_key
where mapping.source_role_key is null
union
select candidate.user_id, candidate.target_role_key
from tmp_finance_role_consolidation_candidate_roles candidate;

insert into tmp_finance_role_consolidation_applied_roles (user_id, role_key)
select previous.user_id, previous.role_key
from tmp_finance_role_consolidation_previous_roles previous
left join tmp_finance_role_consolidation_mapping mapping on mapping.source_role_key = previous.role_key
where mapping.source_role_key is null
union
select safe_role.user_id, safe_role.role_key
from tmp_finance_role_consolidation_safe_roles safe_role;

insert into tmp_finance_role_consolidation_proposed_permissions (user_id, permission_key)
select distinct proposed.user_id,
       coalesce(target_permission.permission_key, existing_permission.permission_key)
from tmp_finance_role_consolidation_proposed_roles proposed
left join tmp_finance_role_consolidation_target_permissions target_permission
  on target_permission.role_key = proposed.role_key
left join staff_role_permissions existing_permission
  on target_permission.role_key is null
 and existing_permission.role_key = proposed.role_key
where target_permission.permission_key is not null
   or existing_permission.permission_key is not null;

insert into tmp_finance_role_consolidation_applied_permissions (user_id, permission_key)
select distinct applied.user_id,
       coalesce(target_permission.permission_key, existing_permission.permission_key)
from tmp_finance_role_consolidation_applied_roles applied
left join tmp_finance_role_consolidation_target_permissions target_permission
  on target_permission.role_key = applied.role_key
left join staff_role_permissions existing_permission
  on target_permission.role_key is null
 and existing_permission.role_key = applied.role_key
where target_permission.permission_key is not null
   or existing_permission.permission_key is not null;

insert into tmp_finance_role_consolidation_impact_snapshot (
    user_id, account_status, identity_type, previous_security_token_version,
    resulting_security_token_version, database_actor, audit_operation_id, completed_at
)
select affected.user_id,
       account.status,
       account.identity_type,
       account.security_token_version,
       account.security_token_version + 1,
       current_user(),
       uuid(),
       current_timestamp(6)
from tmp_finance_role_consolidation_affected_users affected
join users account on account.id = affected.user_id;

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.source_role_keys = coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select candidate.source_role_key as role_key
            from tmp_finance_role_consolidation_candidate_roles candidate
            where candidate.user_id = evidence.user_id
            order by candidate.source_role_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.role_mapping_json = coalesce((
        select json_objectagg(candidate.source_role_key, candidate.target_role_key)
        from tmp_finance_role_consolidation_candidate_roles candidate
        where candidate.user_id = evidence.user_id
    ), json_object());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.previous_role_keys = coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select previous.role_key
            from tmp_finance_role_consolidation_previous_roles previous
            where previous.user_id = evidence.user_id
            order by previous.role_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.proposed_role_keys = coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select proposed.role_key
            from tmp_finance_role_consolidation_proposed_roles proposed
            where proposed.user_id = evidence.user_id
            order by proposed.role_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.applied_role_keys = coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select applied.role_key
            from tmp_finance_role_consolidation_applied_roles applied
            where applied.user_id = evidence.user_id
            order by applied.role_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.previous_permissions = coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select previous.permission_key
            from tmp_finance_role_consolidation_previous_permissions previous
            where previous.user_id = evidence.user_id
            order by previous.permission_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.applied_permissions = coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select applied.permission_key
            from tmp_finance_role_consolidation_applied_permissions applied
            where applied.user_id = evidence.user_id
            order by applied.permission_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.retained_permissions = coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select applied.permission_key
            from tmp_finance_role_consolidation_applied_permissions applied
            join tmp_finance_role_consolidation_previous_permissions previous
              on previous.user_id = applied.user_id
             and previous.permission_key = applied.permission_key
            where applied.user_id = evidence.user_id
            order by applied.permission_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.removed_permissions = coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select previous.permission_key
            from tmp_finance_role_consolidation_previous_permissions previous
            left join tmp_finance_role_consolidation_applied_permissions applied
              on applied.user_id = previous.user_id
             and applied.permission_key = previous.permission_key
            where previous.user_id = evidence.user_id
              and applied.permission_key is null
            order by previous.permission_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.additional_permissions = coalesce((
        select json_arrayagg(ordered.permission_key)
        from (
            select proposed.permission_key
            from tmp_finance_role_consolidation_proposed_permissions proposed
            left join tmp_finance_role_consolidation_previous_permissions previous
              on previous.user_id = proposed.user_id
             and previous.permission_key = proposed.permission_key
            where proposed.user_id = evidence.user_id
              and previous.permission_key is null
            order by proposed.permission_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.approval_required_role_keys = coalesce((
        select json_arrayagg(ordered.role_key)
        from (
            select distinct candidate.target_role_key as role_key
            from tmp_finance_role_consolidation_candidate_roles candidate
            left join tmp_finance_role_consolidation_safe_roles safe_role
              on safe_role.user_id = candidate.user_id
             and safe_role.role_key = candidate.target_role_key
            where candidate.user_id = evidence.user_id
              and safe_role.role_key is null
            order by role_key
        ) ordered
    ), json_array());

update tmp_finance_role_consolidation_impact_snapshot evidence
set evidence.migration_outcome =
        if(json_length(evidence.approval_required_role_keys) > 0, 'APPROVAL_REQUIRED', 'MIGRATED'),
    evidence.review_status_at_capture =
        if(json_length(evidence.approval_required_role_keys) > 0, 'OPEN', 'NOT_REQUIRED');

insert ignore into staff_finance_role_consolidation_impact (
    migration_version, user_id, source_role_keys, role_mapping_json,
    previous_role_keys, proposed_role_keys, applied_role_keys,
    previous_permissions, applied_permissions, retained_permissions,
    removed_permissions, additional_permissions, approval_required_role_keys,
    migration_outcome, review_status_at_capture, account_status, identity_type,
    previous_security_token_version, resulting_security_token_version,
    database_actor, audit_operation_id, completed_at
)
select
    '165',
    evidence.user_id,
    evidence.source_role_keys,
    evidence.role_mapping_json,
    evidence.previous_role_keys,
    evidence.proposed_role_keys,
    evidence.applied_role_keys,
    evidence.previous_permissions,
    evidence.applied_permissions,
    evidence.retained_permissions,
    evidence.removed_permissions,
    evidence.additional_permissions,
    evidence.approval_required_role_keys,
    evidence.migration_outcome,
    evidence.review_status_at_capture,
    evidence.account_status,
    evidence.identity_type,
    evidence.previous_security_token_version,
    evidence.resulting_security_token_version,
    evidence.database_actor,
    evidence.audit_operation_id,
    evidence.completed_at
from tmp_finance_role_consolidation_impact_snapshot evidence;

insert ignore into audit_log_entries (
    actor_user_id, action, target_type, target_id, reason, operation_id, metadata_json, created_at
)
select
    null,
    'FINANCE_ROLE_CONSOLIDATION',
    'USER',
    impact.user_id,
    'Standard finance staff roles consolidated by Flyway V165.',
    impact.audit_operation_id,
    json_object(
        'migrationVersion', impact.migration_version,
        'roleMapping', impact.role_mapping_json,
        'previousRoleKeys', impact.previous_role_keys,
        'proposedRoleKeys', impact.proposed_role_keys,
        'appliedRoleKeys', impact.applied_role_keys,
        'previousPermissions', impact.previous_permissions,
        'appliedPermissions', impact.applied_permissions,
        'retainedPermissions', impact.retained_permissions,
        'removedPermissions', impact.removed_permissions,
        'additionalPermissions', impact.additional_permissions,
        'approvalRequiredRoleKeys', impact.approval_required_role_keys,
        'outcome', impact.migration_outcome,
        'reviewStatusAtCapture', impact.review_status_at_capture
    ),
    impact.completed_at
from staff_finance_role_consolidation_impact impact
where impact.migration_version = '165';

update staff_role_access_requests request
join tmp_finance_role_consolidation_affected_users affected on affected.user_id = request.target_user_id
set request.status = 'STALE',
    request.decided_at = current_timestamp(6),
    request.decision_reason =
        'The finance role catalog changed in V165. Submit a new request for the reviewed replacement roles.',
    request.final_role_keys = (
        select impact.applied_role_keys
        from staff_finance_role_consolidation_impact impact
        where impact.migration_version = '165' and impact.user_id = affected.user_id
    ),
    request.final_permissions = (
        select impact.applied_permissions
        from staff_finance_role_consolidation_impact impact
        where impact.migration_version = '165' and impact.user_id = affected.user_id
    ),
    request.outcome = 'FINANCE_ROLE_CONSOLIDATION_V165'
where request.status = 'PENDING';

insert into staff_roles
    (role_key, display_name, description, system_protected, active, version, created_at, updated_at)
values
    ('FINANCE_MANAGER', 'Finance manager',
     'Independently approve financial transactions and claims, manage financial policies, and review reports.',
     true, true, 0, current_timestamp(6), current_timestamp(6)),
    ('LEDGER_BACKFILL_PREPARER', 'Ledger backfill preparer',
     'Preview evidence and prepare an immutable ledger backfill plan.',
     false, true, 0, current_timestamp(6), current_timestamp(6)),
    ('LEDGER_BACKFILL_APPROVER', 'Ledger backfill approver',
     'Independently approve a prepared ledger backfill plan with reconciliation evidence.',
     false, true, 0, current_timestamp(6), current_timestamp(6)),
    ('LEDGER_BACKFILL_EXECUTOR', 'Ledger backfill executor',
     'Execute an independently approved ledger backfill plan.',
     false, true, 0, current_timestamp(6), current_timestamp(6))
on duplicate key update role_key = values(role_key);

update staff_roles role
set role.display_name = 'Finance officer',
    role.description =
        'Review deposits and withdrawals, record and verify deposit evidence, prepare transactions, investigate wallet activity, review claims, and view financial reports.',
    role.version = role.version + 1,
    role.updated_at = current_timestamp(6)
where role.role_key = 'FINANCE_OFFICER'
  and (
      role.display_name <> 'Finance officer'
      or role.description <>
          'Review deposits and withdrawals, record and verify deposit evidence, prepare transactions, investigate wallet activity, review claims, and view financial reports.'
      or exists (
          select permission.permission_key
          from (
              select existing.permission_key, 'CURRENT' as source
              from staff_role_permissions existing
              where existing.role_key = 'FINANCE_OFFICER'
              union all
              select target.permission_key, 'TARGET' as source
              from tmp_finance_role_consolidation_target_permissions target
              where target.role_key = 'FINANCE_OFFICER'
          ) permission
          group by permission.permission_key
          having count(distinct permission.source) = 1
      )
  );

delete from staff_role_permissions where role_key = 'FINANCE_OFFICER';
insert into staff_role_permissions (role_key, permission_key)
select role_key, permission_key
from tmp_finance_role_consolidation_target_permissions
where role_key = 'FINANCE_OFFICER';

delete from staff_role_permissions
where role_key in (
    'FINANCE_MANAGER', 'LEDGER_BACKFILL_PREPARER',
    'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR'
);
insert into staff_role_permissions (role_key, permission_key)
select role_key, permission_key
from tmp_finance_role_consolidation_target_permissions
where role_key in (
    'FINANCE_MANAGER', 'LEDGER_BACKFILL_PREPARER',
    'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR'
);

update staff_roles
set system_protected = false,
    active = false,
    version = version + 1,
    updated_at = current_timestamp(6)
where role_key in (
    'FINANCE_APPROVER', 'FINANCE_POLICY_MANAGER', 'FINANCE_LEDGER_PREPARER',
    'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
)
  and (system_protected = true or active = true);

delete from user_staff_roles
where role_key in (
    'FINANCE_OFFICER', 'FINANCE_APPROVER', 'FINANCE_POLICY_MANAGER',
    'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
);

insert into user_staff_roles (user_id, role_key)
select safe_role.user_id, safe_role.role_key
from tmp_finance_role_consolidation_safe_roles safe_role;

update users account
join tmp_finance_role_consolidation_affected_users affected on affected.user_id = account.id
set account.security_token_version = account.security_token_version + 1,
    account.updated_at = current_timestamp(6);

delete from staff_role_delegation_permissions
where role_key in (
    'FINANCE_OFFICER', 'FINANCE_APPROVER', 'FINANCE_POLICY_MANAGER',
    'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR',
    'FINANCE_MANAGER', 'LEDGER_BACKFILL_PREPARER',
    'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR'
);

insert into staff_role_delegation_permissions (role_key, permission_key, created_at)
select role_permission.role_key, role_permission.permission_key, current_timestamp(6)
from staff_role_permissions role_permission
where role_permission.role_key in (
    'FINANCE_OFFICER', 'FINANCE_MANAGER', 'LEDGER_BACKFILL_PREPARER',
    'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR'
)
  and role_permission.permission_key not in (
      'ADMIN_ROLE_MANAGE', 'ADMIN_ROLE_ASSIGN', 'ADMIN_ROLE_ASSIGN_SENSITIVE'
  );

commit;
