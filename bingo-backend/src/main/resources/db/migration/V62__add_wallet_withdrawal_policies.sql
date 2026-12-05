create table wallet_withdrawal_policies (
    id bigint not null auto_increment primary key,
    enabled bit(1) not null,
    minimum_amount decimal(19, 2) not null,
    maximum_amount decimal(19, 2) not null,
    currency varchar(3) not null,
    effective_from timestamp(6) not null,
    effective_until timestamp(6) null,
    changed_by_user_id bigint null,
    reason varchar(500) null,
    created_at timestamp(6) not null,
    updated_at timestamp(6) not null,
    constraint ck_wallet_withdrawal_policy_range check (minimum_amount > 0 and maximum_amount >= minimum_amount),
    constraint fk_wallet_withdrawal_policies_changed_by foreign key (changed_by_user_id) references users (id) on delete set null
);

create index idx_wallet_withdrawal_policies_created_at on wallet_withdrawal_policies (created_at desc);
create index idx_wallet_withdrawal_policies_effective on wallet_withdrawal_policies (enabled, effective_from, effective_until);
