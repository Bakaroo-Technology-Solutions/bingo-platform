alter table wallet_withdrawal_policies
    add column daily_amount_limit decimal(19, 2) not null default 10000.00 after maximum_amount,
    add column daily_request_limit int not null default 5 after daily_amount_limit,
    add constraint ck_wallet_withdrawal_daily_limits check (daily_amount_limit > 0 and daily_request_limit > 0);
