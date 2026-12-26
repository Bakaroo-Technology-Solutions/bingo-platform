create table if not exists staff_rbac_migration_evidence (
    migration_version varchar(12) not null,
    user_id bigint not null,
    legacy_roles varchar(100) not null,
    mapped_role_key varchar(64) null,
    migration_outcome enum('MIGRATED', 'REVIEW_REQUIRED') not null,
    review_reason varchar(80) null,
    review_status_at_capture enum('NOT_REQUIRED', 'OPEN', 'RESOLVED') not null,
    review_resolved_at timestamp(6) null,
    review_resolved_by_user_id bigint null,
    review_resolution_reason varchar(500) null,
    completed_at timestamp(6) not null,
    recorded_at timestamp(6) not null default current_timestamp(6),
    constraint pk_staff_rbac_migration_evidence primary key (migration_version, user_id),
    constraint fk_staff_rbac_migration_evidence_user foreign key (user_id)
        references users (id),
    constraint fk_staff_rbac_migration_evidence_resolver foreign key (review_resolved_by_user_id)
        references users (id),
    constraint chk_staff_rbac_migration_evidence_mapping check (
        (migration_outcome = 'MIGRATED'
            and mapped_role_key in ('SYSTEM_ADMIN', 'CUSTOMER_SUPPORT')
            and review_status_at_capture = 'NOT_REQUIRED'
            and review_reason is null)
        or (migration_outcome = 'REVIEW_REQUIRED'
            and mapped_role_key is null
            and review_status_at_capture in ('OPEN', 'RESOLVED')
            and review_reason is not null)
    )
);

insert into staff_rbac_migration_evidence (
    migration_version, user_id, legacy_roles, mapped_role_key, migration_outcome,
    review_reason, review_status_at_capture, review_resolved_at,
    review_resolved_by_user_id, review_resolution_reason, completed_at, recorded_at
)
select
    '156',
    legacy.user_id,
    legacy.legacy_roles,
    case
        when review.user_id is null and legacy.legacy_roles = 'ADMIN' then 'SYSTEM_ADMIN'
        when review.user_id is null and legacy.legacy_roles = 'SUPPORT' then 'CUSTOMER_SUPPORT'
        else null
    end,
    case
        when review.user_id is null and legacy.legacy_roles in ('ADMIN', 'SUPPORT') then 'MIGRATED'
        else 'REVIEW_REQUIRED'
    end,
    review.review_reason,
    coalesce(review.resolution_status, 'NOT_REQUIRED'),
    review.resolved_at,
    review.resolved_by_user_id,
    review.resolution_reason,
    history.installed_on,
    current_timestamp(6)
from (
    select user_id, group_concat(role order by role separator ',') as legacy_roles
    from legacy_staff_role_migration_snapshot
    group by user_id
) legacy
left join legacy_staff_role_migration_review review on review.user_id = legacy.user_id
join (
    select installed_on
    from flyway_schema_history
    where version = '156' and success = true
    order by installed_rank
    limit 1
) history on true
where not exists (
    select 1
    from staff_rbac_migration_evidence existing
    where existing.migration_version = '156'
      and existing.user_id = legacy.user_id
);

drop trigger if exists trg_staff_rbac_migration_evidence_no_update;
create trigger trg_staff_rbac_migration_evidence_no_update
before update on staff_rbac_migration_evidence
for each row
signal sqlstate '45000' set message_text = 'Staff RBAC migration evidence is immutable';

drop trigger if exists trg_staff_rbac_migration_evidence_no_delete;
create trigger trg_staff_rbac_migration_evidence_no_delete
before delete on staff_rbac_migration_evidence
for each row
signal sqlstate '45000' set message_text = 'Staff RBAC migration evidence is immutable';
