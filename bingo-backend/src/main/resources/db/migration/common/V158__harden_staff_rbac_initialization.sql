alter table legacy_staff_role_migration_review
    add column resolution_status enum('OPEN', 'RESOLVED') not null default 'OPEN',
    add column resolved_at timestamp(6) null,
    add column resolved_by_user_id bigint null,
    add column resolution_reason varchar(500) null,
    add constraint fk_legacy_staff_role_migration_review_resolver foreign key (resolved_by_user_id)
        references users (id);

create table staff_rbac_initialization_state (
    singleton_id tinyint not null,
    initialization_mode enum('FRESH', 'EXISTING') not null,
    users_at_migration bigint unsigned not null,
    legacy_assignments_at_migration bigint unsigned not null,
    created_at timestamp(6) not null,
    constraint pk_staff_rbac_initialization_state primary key (singleton_id),
    constraint chk_staff_rbac_initialization_state_singleton check (singleton_id = 1)
);

insert into staff_rbac_initialization_state
    (singleton_id, initialization_mode, users_at_migration, legacy_assignments_at_migration, created_at)
select
    1,
    case when counts.user_count = 0 then 'FRESH' else 'EXISTING' end,
    counts.user_count,
    counts.legacy_assignment_count,
    current_timestamp(6)
from (
    select
        (select count(*) from users) as user_count,
        (select count(*) from legacy_staff_role_migration_snapshot) as legacy_assignment_count
) counts;

create table staff_rbac_recovery_audit (
    id bigint not null auto_increment,
    target_user_id bigint not null,
    role_key varchar(64) not null,
    authorized_operator varchar(120) not null,
    approving_operator varchar(120) not null,
    identity_verification_reference varchar(128) not null,
    approval_reference varchar(128) not null,
    reason varchar(500) not null,
    database_actor varchar(255) not null,
    previous_security_token_version bigint not null,
    resulting_security_token_version bigint not null,
    created_at timestamp(6) not null,
    constraint pk_staff_rbac_recovery_audit primary key (id),
    constraint uk_staff_rbac_recovery_audit_approval unique (approval_reference),
    constraint chk_staff_rbac_recovery_audit_admin_role check (role_key = 'SYSTEM_ADMIN'),
    constraint fk_staff_rbac_recovery_audit_user foreign key (target_user_id)
        references users (id)
);

create index idx_staff_rbac_recovery_audit_target_created
    on staff_rbac_recovery_audit (target_user_id, created_at desc);
