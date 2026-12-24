ALTER TABLE deposit_receiving_bank_accounts
    ADD COLUMN account_type VARCHAR(32) NULL,
    ADD COLUMN internal_description VARCHAR(500) NULL,
    ADD COLUMN gateway_assignment_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN configuration_version INT NOT NULL DEFAULT 1,
    ADD COLUMN account_identifier_fingerprint CHAR(64) NULL,
    ADD CONSTRAINT ck_receiving_account_configuration_version CHECK (configuration_version > 0);

UPDATE deposit_receiving_bank_accounts
SET gateway_assignment_enabled = active AND player_deposits_enabled;

CREATE UNIQUE INDEX uk_receiving_accounts_provider_identifier_fingerprint
    ON deposit_receiving_bank_accounts (payment_provider_code, account_identifier_fingerprint);

CREATE INDEX ix_receiving_accounts_provider_availability
    ON deposit_receiving_bank_accounts
       (payment_provider_code, active, player_deposits_enabled, gateway_assignment_enabled, currency);
