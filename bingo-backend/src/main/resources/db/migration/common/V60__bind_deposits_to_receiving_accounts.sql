ALTER TABLE deposit_claims
    ADD COLUMN receiving_bank_account_id bigint NULL,
    ADD CONSTRAINT fk_deposit_claim_receiving_bank_account
        FOREIGN KEY (receiving_bank_account_id) REFERENCES deposit_receiving_bank_accounts (id);
