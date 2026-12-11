create table wallet_deposit_policies (
    id bigint not null auto_increment primary key,
    maximum_amount decimal(19, 2) not null,
    currency varchar(3) not null,
    effective_from timestamp(6) not null,
    changed_by_user_id bigint null,
    reason varchar(500) null,
    created_at timestamp(6) not null,
    updated_at timestamp(6) not null,
    constraint ck_wallet_deposit_policy_maximum check (maximum_amount > 0),
    constraint fk_wallet_deposit_policies_changed_by foreign key (changed_by_user_id) references users (id) on delete set null
);

create index idx_wallet_deposit_policies_effective on wallet_deposit_policies (effective_from, id);
