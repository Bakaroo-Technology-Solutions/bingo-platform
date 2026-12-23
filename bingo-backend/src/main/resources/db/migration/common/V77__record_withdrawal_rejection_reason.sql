ALTER TABLE wallet_withdrawal_requests
    ADD COLUMN rejection_reason varchar(64) NULL;
