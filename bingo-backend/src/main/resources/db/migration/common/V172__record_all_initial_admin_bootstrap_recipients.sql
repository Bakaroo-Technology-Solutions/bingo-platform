create table staff_admin_initial_bootstrap_targets (
    target_user_id bigint not null,
    target_email varchar(255) not null,
    recipient_order smallint not null,
    authorized_operator varchar(120) not null,
    approving_operator varchar(120) not null,
    identity_verification_reference varchar(128) not null,
    approval_reference varchar(128) not null,
    system_admin_permissions_sha256 char(64) not null,
    completed_at timestamp(6) not null,
    constraint pk_staff_admin_initial_bootstrap_targets primary key (target_user_id),
    constraint uk_staff_admin_initial_bootstrap_target_email unique (target_email),
    constraint uk_staff_admin_initial_bootstrap_recipient_order unique (recipient_order),
    constraint chk_staff_admin_initial_bootstrap_recipient_order check (recipient_order between 1 and 2),
    constraint chk_staff_admin_initial_bootstrap_target_approvers
        check (lower(trim(authorized_operator)) <> lower(trim(approving_operator))),
    constraint fk_staff_admin_initial_bootstrap_target_user foreign key (target_user_id)
        references users (id)
);

insert into staff_admin_initial_bootstrap_targets
    (target_user_id, target_email, recipient_order, authorized_operator, approving_operator,
     identity_verification_reference, approval_reference, system_admin_permissions_sha256, completed_at)
select target_user_id, target_email, 1, authorized_operator, approving_operator,
       identity_verification_reference, approval_reference, system_admin_permissions_sha256, completed_at
from staff_admin_initial_bootstrap;

drop trigger if exists trg_staff_admin_initial_bootstrap_targets_no_update;
create trigger trg_staff_admin_initial_bootstrap_targets_no_update
before update on staff_admin_initial_bootstrap_targets
for each row
signal sqlstate '45000' set message_text = 'Initial administrator bootstrap recipient evidence is immutable';

drop trigger if exists trg_staff_admin_initial_bootstrap_targets_no_delete;
create trigger trg_staff_admin_initial_bootstrap_targets_no_delete
before delete on staff_admin_initial_bootstrap_targets
for each row
signal sqlstate '45000' set message_text = 'Initial administrator bootstrap recipient evidence is immutable';
