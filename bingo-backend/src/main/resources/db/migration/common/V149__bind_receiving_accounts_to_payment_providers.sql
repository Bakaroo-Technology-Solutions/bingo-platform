ALTER TABLE deposit_receiving_bank_accounts
    ADD COLUMN payment_provider_code VARCHAR(32) NULL;

UPDATE deposit_receiving_bank_accounts
SET payment_provider_code = 'TELEBIRR'
WHERE UPPER(TRIM(bank_name)) = 'TELEBIRR';

CREATE INDEX idx_deposit_receiving_accounts_provider_eligibility
    ON deposit_receiving_bank_accounts
       (payment_provider_code, currency, active, player_deposits_enabled);
