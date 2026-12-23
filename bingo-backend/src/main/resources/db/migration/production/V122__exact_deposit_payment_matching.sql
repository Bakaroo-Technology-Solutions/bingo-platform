-- Exact matching inputs are retained only as keyed fingerprints. Raw payer
-- phone numbers are never written to the database.
ALTER TABLE deposit_claims
    ADD COLUMN payer_phone_fingerprint CHAR(64) NULL,
    ADD COLUMN payer_phone_fingerprint_key_id VARCHAR(40) NULL,
    ADD COLUMN payer_phone_fingerprint_expires_at TIMESTAMP(6) NULL,
    ADD CONSTRAINT ck_deposit_claim_payer_phone_fingerprint CHECK (
        (payer_phone_fingerprint IS NULL
            AND payer_phone_fingerprint_key_id IS NULL
            AND payer_phone_fingerprint_expires_at IS NULL)
        OR
        (payer_phone_fingerprint IS NOT NULL
            AND payer_phone_fingerprint_key_id IS NOT NULL
            AND payer_phone_fingerprint_expires_at IS NOT NULL)
    ),
    ADD INDEX ix_deposit_claim_payer_phone_retention
        (payer_phone_fingerprint_expires_at, id);

ALTER TABLE payment_gateway_events
    ADD COLUMN transaction_direction VARCHAR(12) NOT NULL DEFAULT 'UNKNOWN' AFTER event_kind,
    DROP INDEX uk_payment_gateway_provider_reference,
    ADD CONSTRAINT uk_payment_gateway_provider_reference
        UNIQUE (payment_provider, receiving_bank_account_id,
                normalized_transaction_reference, event_kind),
    ADD CONSTRAINT ck_payment_gateway_event_direction
        CHECK (transaction_direction IN ('INCOMING', 'OUTGOING', 'UNKNOWN'));

ALTER TABLE payment_gateway_events
    DROP CHECK ck_payment_gateway_event_exception_code,
    ADD CONSTRAINT ck_payment_gateway_event_exception_code CHECK (exception_code IS NULL OR exception_code IN (
        'UNKNOWN_FORMAT', 'INVALID_EVENT', 'DUPLICATE_REFERENCE', 'REFERENCE_MISMATCH',
        'ACCOUNT_MISMATCH', 'AMOUNT_MISMATCH', 'CURRENCY_MISMATCH', 'PAYER_MISMATCH',
        'AMBIGUOUS_CANDIDATE', 'UNBOUND_ACCOUNT', 'DEVICE_REVOKED',
        'PAYMENT_REVERSED', 'MISSING_MATCH_DATA', 'INVALID_TRANSACTION_TIME',
        'COMPETING_CLAIM', 'OTHER'
    ));

ALTER TABLE payment_gateway_exceptions
    DROP CHECK ck_payment_gateway_exception_code,
    ADD CONSTRAINT ck_payment_gateway_exception_code CHECK (exception_code IN (
        'UNKNOWN_FORMAT', 'INVALID_EVENT', 'DUPLICATE_REFERENCE', 'REFERENCE_MISMATCH',
        'ACCOUNT_MISMATCH', 'AMOUNT_MISMATCH', 'CURRENCY_MISMATCH', 'PAYER_MISMATCH',
        'AMBIGUOUS_CANDIDATE', 'UNBOUND_ACCOUNT', 'DEVICE_REVOKED',
        'PAYMENT_REVERSED', 'MISSING_MATCH_DATA', 'INVALID_TRANSACTION_TIME',
        'COMPETING_CLAIM', 'OTHER'
    ));

ALTER TABLE deposit_payment_matches
    DROP CHECK ck_deposit_payment_match_failure,
    ADD CONSTRAINT ck_deposit_payment_match_failure CHECK (
        matching_failure_reason IS NULL OR matching_failure_reason IN (
            'REFERENCE_MISMATCH', 'ACCOUNT_MISMATCH', 'AMOUNT_MISMATCH',
            'CURRENCY_MISMATCH', 'PAYER_MISMATCH', 'DUPLICATE_REFERENCE',
            'AMBIGUOUS_CANDIDATE', 'UNBOUND_ACCOUNT', 'PAYMENT_REVERSED',
            'MISSING_MATCH_DATA', 'INVALID_TRANSACTION_TIME', 'COMPETING_CLAIM', 'OTHER'
        )
    );

CREATE TABLE deposit_payment_claim_conflicts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    normalized_transaction_reference VARCHAR(120) NOT NULL,
    existing_deposit_claim_id BIGINT NOT NULL,
    competing_player_id BIGINT NOT NULL,
    contested_amount DECIMAL(19,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    receiving_bank_account_id BIGINT NULL,
    payer_phone_fingerprint CHAR(64) NULL,
    payer_phone_fingerprint_key_id VARCHAR(40) NULL,
    payer_phone_fingerprint_expires_at TIMESTAMP(6) NULL,
    operation_id CHAR(36) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    created_at TIMESTAMP(6) NOT NULL,
    resolved_at TIMESTAMP(6) NULL,
    resolved_by_user_id BIGINT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_deposit_payment_claim_conflict_operation UNIQUE (operation_id),
    CONSTRAINT fk_deposit_payment_claim_conflict_claim
        FOREIGN KEY (existing_deposit_claim_id) REFERENCES deposit_claims (id),
    CONSTRAINT fk_deposit_payment_claim_conflict_player
        FOREIGN KEY (competing_player_id) REFERENCES users (id),
    CONSTRAINT fk_deposit_payment_claim_conflict_account
        FOREIGN KEY (receiving_bank_account_id) REFERENCES deposit_receiving_bank_accounts (id),
    CONSTRAINT fk_deposit_payment_claim_conflict_resolver
        FOREIGN KEY (resolved_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_deposit_payment_claim_conflict_status
        CHECK (status IN ('OPEN', 'RESOLVED', 'IGNORED')),
    CONSTRAINT ck_deposit_payment_claim_conflict_resolution CHECK (
        (status = 'OPEN' AND resolved_at IS NULL AND resolved_by_user_id IS NULL)
        OR (status IN ('RESOLVED', 'IGNORED')
            AND resolved_at IS NOT NULL AND resolved_by_user_id IS NOT NULL)
    ),
    CONSTRAINT ck_deposit_payment_claim_conflict_phone CHECK (
        (payer_phone_fingerprint IS NULL
            AND payer_phone_fingerprint_key_id IS NULL
            AND payer_phone_fingerprint_expires_at IS NULL)
        OR
        (payer_phone_fingerprint IS NOT NULL
            AND payer_phone_fingerprint_key_id IS NOT NULL
            AND payer_phone_fingerprint_expires_at IS NOT NULL)
    )
) ENGINE=InnoDB;

CREATE INDEX ix_deposit_payment_claim_conflict_reference
    ON deposit_payment_claim_conflicts
        (normalized_transaction_reference, status, created_at, id);
CREATE INDEX ix_deposit_payment_claim_conflict_retention
    ON deposit_payment_claim_conflicts (payer_phone_fingerprint_expires_at, id);
