CREATE TABLE payment_provider_registry (
    provider_code VARCHAR(32) NOT NULL,
    display_name VARCHAR(80) NOT NULL,
    description VARCHAR(500) NOT NULL,
    integration_status VARCHAR(24) NOT NULL,
    administratively_enabled BOOLEAN NOT NULL,
    supported_currencies JSON NOT NULL,
    supported_integration_methods JSON NOT NULL,
    sms_parsing_supported BOOLEAN NOT NULL,
    payment_matching_supported BOOLEAN NOT NULL,
    trusted_verification_supported BOOLEAN NOT NULL,
    automatic_approval_eligible BOOLEAN NOT NULL,
    reconciliation_supported BOOLEAN NOT NULL,
    deposits_available BOOLEAN NOT NULL,
    withdrawals_available BOOLEAN NOT NULL,
    configuration_version INT NOT NULL DEFAULT 1,
    updated_by_user_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (provider_code),
    CONSTRAINT fk_payment_provider_registry_actor
        FOREIGN KEY (updated_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_payment_provider_registry_status CHECK (
        integration_status IN ('READY', 'NOT_INTEGRATED', 'SUSPENDED')
    ),
    CONSTRAINT ck_payment_provider_registry_version CHECK (configuration_version > 0),
    CONSTRAINT ck_payment_provider_registry_unintegrated CHECK (
        integration_status <> 'NOT_INTEGRATED'
        OR (administratively_enabled = FALSE
            AND JSON_LENGTH(supported_currencies) = 0
            AND JSON_LENGTH(supported_integration_methods) = 0
            AND sms_parsing_supported = FALSE
            AND payment_matching_supported = FALSE
            AND trusted_verification_supported = FALSE
            AND automatic_approval_eligible = FALSE
            AND reconciliation_supported = FALSE
            AND deposits_available = FALSE
            AND withdrawals_available = FALSE)
    )
) ENGINE=InnoDB;

INSERT INTO payment_provider_registry (
    provider_code, display_name, description, integration_status, administratively_enabled,
    supported_currencies, supported_integration_methods, sms_parsing_supported,
    payment_matching_supported, trusted_verification_supported, automatic_approval_eligible,
    reconciliation_supported, deposits_available, withdrawals_available,
    configuration_version, created_at, updated_at
) VALUES
    ('TELEBIRR', 'Telebirr', 'Integrated payment provider. SMS is untrusted evidence and never authorizes a wallet credit.',
     'READY', TRUE, JSON_ARRAY('ETB'), JSON_ARRAY('SMS_GATEWAY', 'PROVIDER_STATEMENT_IMPORT'),
     TRUE, TRUE, FALSE, FALSE, TRUE, TRUE, FALSE, 1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('CBE_BIRR', 'CBE Birr', 'Registered provider; no production or test adapter is integrated.',
     'NOT_INTEGRATED', FALSE, JSON_ARRAY(), JSON_ARRAY(),
     FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, 1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('M_PESA', 'M-PESA', 'Registered provider; no production or test adapter is integrated.',
     'NOT_INTEGRATED', FALSE, JSON_ARRAY(), JSON_ARRAY(),
     FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, 1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6));

ALTER TABLE deposit_receiving_bank_accounts
    ADD CONSTRAINT fk_deposit_receiving_account_provider
        FOREIGN KEY (payment_provider_code) REFERENCES payment_provider_registry (provider_code);

ALTER TABLE deposit_claims
    ADD COLUMN payment_provider VARCHAR(32) NOT NULL DEFAULT 'TELEBIRR' AFTER receiving_bank_account_id,
    ADD COLUMN normalized_payment_reference VARCHAR(120) NULL AFTER normalized_telebirr_reference;

UPDATE deposit_claims d
LEFT JOIN deposit_receiving_bank_accounts a ON a.id=d.receiving_bank_account_id
SET d.payment_provider=COALESCE(a.payment_provider_code, 'TELEBIRR'),
    d.normalized_payment_reference=d.normalized_telebirr_reference;

ALTER TABLE deposit_claims
    MODIFY COLUMN normalized_payment_reference VARCHAR(120) NOT NULL,
    MODIFY COLUMN normalized_telebirr_reference VARCHAR(120) NULL,
    DROP INDEX uk_deposit_claims_reference,
    ADD CONSTRAINT uk_deposit_claims_provider_reference
        UNIQUE (payment_provider, normalized_payment_reference),
    ADD CONSTRAINT fk_deposit_claim_provider
        FOREIGN KEY (payment_provider) REFERENCES payment_provider_registry (provider_code);

ALTER TABLE deposit_payment_claim_conflicts
    ADD COLUMN payment_provider VARCHAR(32) NOT NULL DEFAULT 'TELEBIRR' AFTER id,
    DROP INDEX ix_deposit_payment_claim_conflict_reference,
    ADD CONSTRAINT fk_deposit_payment_claim_conflict_provider
        FOREIGN KEY (payment_provider) REFERENCES payment_provider_registry (provider_code);

CREATE INDEX ix_deposit_payment_claim_conflict_reference
    ON deposit_payment_claim_conflicts
        (payment_provider, normalized_transaction_reference, status, created_at, id);

ALTER TABLE payment_gateway_enrollment_invitations
    DROP CHECK ck_payment_gateway_invitation_provider,
    ADD CONSTRAINT ck_payment_gateway_invitation_provider
        CHECK (payment_provider = UPPER(payment_provider));

ALTER TABLE payment_gateway_device_assignments
    DROP CHECK ck_payment_gateway_assignment_provider,
    ADD CONSTRAINT ck_payment_gateway_assignment_provider
        CHECK (payment_provider = UPPER(payment_provider));

ALTER TABLE payment_gateway_devices
    ADD CONSTRAINT fk_payment_gateway_device_provider
        FOREIGN KEY (payment_provider) REFERENCES payment_provider_registry (provider_code);

ALTER TABLE payment_gateway_enrollment_invitations
    ADD CONSTRAINT fk_payment_gateway_invitation_provider
        FOREIGN KEY (payment_provider) REFERENCES payment_provider_registry (provider_code);

ALTER TABLE payment_gateway_device_assignments
    ADD CONSTRAINT fk_payment_gateway_assignment_provider
        FOREIGN KEY (payment_provider) REFERENCES payment_provider_registry (provider_code);

ALTER TABLE payment_gateway_events
    ADD CONSTRAINT fk_payment_gateway_event_provider
        FOREIGN KEY (payment_provider) REFERENCES payment_provider_registry (provider_code);

ALTER TABLE payment_gateway_provider_settings
    ADD CONSTRAINT fk_payment_gateway_settings_provider
        FOREIGN KEY (provider_name) REFERENCES payment_provider_registry (provider_code);

ALTER TABLE payment_gateway_provider_configuration_history
    ADD CONSTRAINT fk_payment_gateway_provider_history_provider
        FOREIGN KEY (provider_name) REFERENCES payment_provider_registry (provider_code);
