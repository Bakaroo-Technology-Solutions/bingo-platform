insert into staff_role_permissions (role_key, permission_key)
values
    ('SYSTEM_ADMIN', 'GAME_POLICY_MANAGE'),
    ('SYSTEM_ADMIN', 'NOTIFICATION_TEMPLATE_MANAGE'),
    ('SYSTEM_ADMIN', 'NOTIFICATION_RULE_MANAGE'),
    ('SYSTEM_ADMIN', 'REWARD_CAMPAIGN_MANAGE'),
    ('SYSTEM_ADMIN', 'PLAYER_VERIFY'),
    ('SYSTEM_ADMIN', 'PLAYER_STATUS_MANAGE'),
    ('FINANCE_APPROVER', 'FINANCE_DEPOSIT_POLICY_MANAGE'),
    ('FINANCE_APPROVER', 'FINANCE_WITHDRAWAL_POLICY_MANAGE'),
    ('FINANCE_APPROVER', 'FINANCE_TRANSFER_POLICY_MANAGE'),
    ('FINANCE_APPROVER', 'FINANCE_LEDGER_BACKFILL_APPLY'),
    ('FINANCE_APPROVER', 'FINANCE_PRIZE_CREDIT_CONTROL'),
    ('FINANCE_APPROVER', 'PLAYER_VERIFY'),
    ('CUSTOMER_SUPPORT', 'FINANCE_DEPOSIT_VIEW'),
    ('CUSTOMER_SUPPORT', 'FINANCE_WITHDRAWAL_VIEW'),
    ('CUSTOMER_SUPPORT', 'GAME_CLAIM_REVIEW'),
    ('CUSTOMER_SUPPORT', 'PLAYER_VERIFY');

create table legacy_staff_role_migration_review (
    user_id bigint not null,
    legacy_roles varchar(100) not null,
    review_reason varchar(80) not null,
    recorded_at timestamp(6) not null default current_timestamp(6),
    constraint pk_legacy_staff_role_migration_review primary key (user_id),
    constraint fk_legacy_staff_role_migration_review_user foreign key (user_id)
        references users (id)
);

create temporary table eligible_legacy_staff_role_migration (
    user_id bigint not null primary key,
    role_key varchar(64) not null
) engine=InnoDB;

insert into eligible_legacy_staff_role_migration (user_id, role_key)
select u.id, 'SYSTEM_ADMIN'
from users u
join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
join staff_roles role on role.role_key = 'SYSTEM_ADMIN' and role.active = true
where lower(trim(u.email)) = 'kirshipay+admin@gmail.com'
    and u.identity_type = 'STAFF'
group by u.id
having count(*) = 1 and max(legacy.role) = 'ADMIN';

insert into eligible_legacy_staff_role_migration (user_id, role_key)
select u.id, 'CUSTOMER_SUPPORT'
from users u
join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
join staff_roles role on role.role_key = 'CUSTOMER_SUPPORT' and role.active = true
where u.identity_type = 'STAFF'
group by u.id
having count(*) = 1 and max(legacy.role) = 'SUPPORT';

update users u
join eligible_legacy_staff_role_migration eligible on eligible.user_id = u.id
set u.security_token_version = u.security_token_version + 1;

insert into user_staff_roles (user_id, role_key)
select eligible.user_id, eligible.role_key
from eligible_legacy_staff_role_migration eligible
where not exists (
    select 1
    from user_staff_roles assigned
    where assigned.user_id = eligible.user_id and assigned.role_key = eligible.role_key
);

insert into legacy_staff_role_migration_review (user_id, legacy_roles, review_reason)
select
    u.id,
    group_concat(legacy.role order by legacy.role separator ','),
    case
        when u.identity_type <> 'STAFF' then 'IDENTITY_REQUIRES_REVIEW'
        when count(*) > 1 then 'CONFLICTING_LEGACY_ROLES'
        when max(legacy.role) = 'ADMIN'
            and lower(trim(coalesce(u.email, ''))) <> 'kirshipay+admin@gmail.com'
            then 'ADMIN_REQUIRES_EXPLICIT_REVIEW'
        when max(legacy.role) = 'ADMIN' then 'DESIGNATED_ADMIN_NOT_MIGRATED'
        when max(legacy.role) = 'SUPPORT' then 'CUSTOMER_SUPPORT_NOT_MIGRATED'
        when max(legacy.role) = 'LEDGER_APPLY' then 'LEDGER_APPLY_REQUIRES_PERMISSION_REVIEW'
        else 'LEGACY_ROLE_REQUIRES_REVIEW'
    end
from users u
join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
left join eligible_legacy_staff_role_migration eligible on eligible.user_id = u.id
where eligible.user_id is null
group by u.id, u.identity_type, u.email;

drop temporary table eligible_legacy_staff_role_migration;
