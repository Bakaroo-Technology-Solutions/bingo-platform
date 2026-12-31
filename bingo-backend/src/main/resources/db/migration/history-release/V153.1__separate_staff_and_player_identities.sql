alter table users
    add column identity_type varchar(20) not null default 'MIGRATION_HOLD';

create table legacy_staff_role_migration_snapshot (
    user_id bigint not null,
    role varchar(20) not null,
    captured_at timestamp(6) not null default current_timestamp(6),
    constraint pk_legacy_staff_role_migration_snapshot primary key (user_id, role),
    constraint fk_legacy_staff_role_migration_snapshot_user foreign key (user_id)
        references users (id)
);

insert into legacy_staff_role_migration_snapshot (user_id, role)
select user_id, role
from user_roles
where role in ('ADMIN', 'SUPPORT', 'LEDGER_APPLY');

create temporary table user_identity_migration as
select u.id as user_id,
case
    when exists (
        select 1 from user_roles ur
        where ur.user_id = u.id and ur.role = 'PLAYER'
    ) and exists (
        select 1 from user_roles ur
        where ur.user_id = u.id and ur.role in ('ADMIN', 'SUPPORT', 'LEDGER_APPLY')
    ) then 'MIGRATION_HOLD'
    when exists (
        select 1 from user_roles ur
        where ur.user_id = u.id and ur.role in ('ADMIN', 'SUPPORT', 'LEDGER_APPLY')
    ) then 'STAFF'
    when exists (
        select 1 from user_roles ur
        where ur.user_id = u.id and ur.role = 'PLAYER'
    ) then 'PLAYER'
    else 'MIGRATION_HOLD'
end as identity_type
from users u;

update users u
join user_identity_migration migration on migration.user_id = u.id
set u.identity_type = migration.identity_type;

drop temporary table user_identity_migration;

delete from user_roles
where role in ('ADMIN', 'SUPPORT', 'LEDGER_APPLY');

create index idx_users_identity_type_status on users (identity_type, status);
