ALTER TABLE deposit_claims
    ADD COLUMN recipient_account_suffix CHAR(4) NULL,
    ADD COLUMN player_transaction_at TIMESTAMP(6) NULL,
    ADD CONSTRAINT ck_deposit_claim_recipient_suffix CHECK (
        recipient_account_suffix IS NULL OR recipient_account_suffix REGEXP '^[0-9]{4}$'
    );
