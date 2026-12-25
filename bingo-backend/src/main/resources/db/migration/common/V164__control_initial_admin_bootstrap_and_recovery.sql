create table staff_admin_initial_bootstrap (
    singleton_id tinyint not null,
    target_user_id bigint not null,
    target_email varchar(255) not null,
    authorized_operator varchar(120) not null,
    approving_operator varchar(120) not null,
    identity_verification_reference varchar(128) not null,
    approval_reference varchar(128) not null,
    system_admin_permissions_sha256 char(64) not null,
    completed_at timestamp(6) not null,
    constraint pk_staff_admin_initial_bootstrap primary key (singleton_id),
    constraint uk_staff_admin_initial_bootstrap_user unique (target_user_id),
    constraint uk_staff_admin_initial_bootstrap_approval unique (approval_reference),
    constraint chk_staff_admin_initial_bootstrap_singleton check (singleton_id = 1),
    constraint chk_staff_admin_initial_bootstrap_approvers
        check (lower(trim(authorized_operator)) <> lower(trim(approving_operator))),
    constraint fk_staff_admin_initial_bootstrap_user foreign key (target_user_id)
        references users (id)
);

create table staff_admin_bootstrap_recovery_audit (
    id bigint not null auto_increment,
    target_user_id bigint not null,
    authorized_operator varchar(120) not null,
    approving_operator varchar(120) not null,
    identity_verification_reference varchar(128) not null,
    approval_reference varchar(128) not null,
    reason varchar(500) not null,
    database_actor varchar(255) not null,
    previous_activation_expires_at timestamp(6) not null,
    resulting_activation_expires_at timestamp(6) not null,
    created_at timestamp(6) not null,
    constraint pk_staff_admin_bootstrap_recovery_audit primary key (id),
    constraint uk_staff_admin_bootstrap_recovery_approval unique (approval_reference),
    constraint chk_staff_admin_bootstrap_recovery_approvers
        check (lower(trim(authorized_operator)) <> lower(trim(approving_operator))),
    constraint fk_staff_admin_bootstrap_recovery_user foreign key (target_user_id)
        references users (id)
);

create index idx_staff_admin_bootstrap_recovery_target_created
    on staff_admin_bootstrap_recovery_audit (target_user_id, created_at desc);

create table staff_rbac_initial_dual_control_recovery (
    singleton_id tinyint not null,
    target_user_id bigint not null,
    authorized_operator varchar(120) not null,
    approving_operator varchar(120) not null,
    identity_verification_reference varchar(128) not null,
    approval_reference varchar(128) not null,
    reason varchar(500) not null,
    database_actor varchar(255) not null,
    previous_security_token_version bigint not null,
    resulting_security_token_version bigint not null,
    created_at timestamp(6) not null,
    constraint pk_staff_rbac_initial_dual_control_recovery primary key (singleton_id),
    constraint uk_staff_rbac_initial_dual_control_approval unique (approval_reference),
    constraint chk_staff_rbac_initial_dual_control_singleton check (singleton_id = 1),
    constraint chk_staff_rbac_initial_dual_control_approvers
        check (lower(trim(authorized_operator)) <> lower(trim(approving_operator))),
    constraint fk_staff_rbac_initial_dual_control_user foreign key (target_user_id)
        references users (id)
);

drop trigger if exists trg_staff_admin_initial_bootstrap_no_update;
create trigger trg_staff_admin_initial_bootstrap_no_update
before update on staff_admin_initial_bootstrap
for each row
signal sqlstate '45000' set message_text = 'Initial administrator bootstrap evidence is immutable';

drop trigger if exists trg_staff_admin_initial_bootstrap_no_delete;
create trigger trg_staff_admin_initial_bootstrap_no_delete
before delete on staff_admin_initial_bootstrap
for each row
signal sqlstate '45000' set message_text = 'Initial administrator bootstrap evidence is immutable';

drop trigger if exists trg_staff_admin_bootstrap_recovery_no_update;
create trigger trg_staff_admin_bootstrap_recovery_no_update
before update on staff_admin_bootstrap_recovery_audit
for each row
signal sqlstate '45000' set message_text = 'Initial administrator recovery audit is append-only';

drop trigger if exists trg_staff_admin_bootstrap_recovery_no_delete;
create trigger trg_staff_admin_bootstrap_recovery_no_delete
before delete on staff_admin_bootstrap_recovery_audit
for each row
signal sqlstate '45000' set message_text = 'Initial administrator recovery audit is append-only';

drop trigger if exists trg_staff_rbac_initial_dual_control_no_update;
create trigger trg_staff_rbac_initial_dual_control_no_update
before update on staff_rbac_initial_dual_control_recovery
for each row
signal sqlstate '45000' set message_text = 'Initial dual-control recovery evidence is immutable';

drop trigger if exists trg_staff_rbac_initial_dual_control_no_delete;
create trigger trg_staff_rbac_initial_dual_control_no_delete
before delete on staff_rbac_initial_dual_control_recovery
for each row
signal sqlstate '45000' set message_text = 'Initial dual-control recovery evidence is immutable';
