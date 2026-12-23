-- Gateway records are evidence and matching metadata only. SMS data is never
-- authoritative verification and these tables do not post wallet/ledger entries.

CREATE TABLE payment_gateway_devices (
    id BIGINT NOT NULL AUTO_INCREMENT,
    device_identifier VARCHAR(100) NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    payment_provider VARCHAR(32) NOT NULL,
    receiving_bank_account_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    application_version VARCHAR(40) NULL,
    last_heartbeat_at TIMESTAMP(6) NULL,
    registered_at TIMESTAMP(6) NOT NULL,
    revoked_at TIMESTAMP(6) NULL,
    credential_type VARCHAR(32) NULL,
    credential_key_id VARCHAR(120) NULL,
    credential_fingerprint CHAR(64) NULL,
    registered_by_user_id BIGINT NULL,
    revoked_by_user_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_device_identifier UNIQUE (device_identifier),
    CONSTRAINT uk_payment_gateway_device_account_provider
        UNIQUE (id, receiving_bank_account_id, payment_provider),
    CONSTRAINT uk_payment_gateway_credential_fingerprint UNIQUE (credential_fingerprint),
    CONSTRAINT fk_payment_gateway_device_account
        FOREIGN KEY (receiving_bank_account_id) REFERENCES deposit_receiving_bank_accounts (id),
    CONSTRAINT fk_payment_gateway_device_registered_by
        FOREIGN KEY (registered_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_payment_gateway_device_revoked_by
        FOREIGN KEY (revoked_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_payment_gateway_device_provider
        CHECK (payment_provider = UPPER(payment_provider)),
    CONSTRAINT ck_payment_gateway_device_status
        CHECK (status IN ('PENDING', 'ACTIVE', 'DISABLED', 'REVOKED', 'QUARANTINED')),
    CONSTRAINT ck_payment_gateway_device_revocation
        CHECK ((status = 'REVOKED' AND revoked_at IS NOT NULL)
            OR (status <> 'REVOKED' AND revoked_at IS NULL)),
    CONSTRAINT ck_payment_gateway_device_credential_fingerprint
        CHECK (credential_fingerprint IS NULL OR credential_fingerprint REGEXP '^[0-9A-Fa-f]{64}$')
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_device_account_status
    ON payment_gateway_devices (receiving_bank_account_id, status);
CREATE INDEX ix_payment_gateway_device_heartbeat
    ON payment_gateway_devices (status, last_heartbeat_at);

CREATE TABLE payment_gateway_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_identifier CHAR(36) NOT NULL,
    gateway_device_id BIGINT NOT NULL,
    payment_provider VARCHAR(32) NOT NULL,
    receiving_bank_account_id BIGINT NOT NULL,
    provider_transaction_reference VARCHAR(120) NULL,
    normalized_transaction_reference VARCHAR(120) NULL,
    event_kind VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN',
    amount DECIMAL(19,2) NULL,
    currency VARCHAR(3) NULL,
    payer_phone_fingerprint CHAR(64) NULL,
    payer_phone_fingerprint_key_id VARCHAR(40) NULL,
    provider_transaction_at TIMESTAMP(6) NULL,
    sms_received_at TIMESTAMP(6) NULL,
    backend_received_at TIMESTAMP(6) NOT NULL,
    ingestion_status VARCHAR(20) NOT NULL DEFAULT 'ACCEPTED',
    parsing_status VARCHAR(20) NOT NULL DEFAULT 'RECEIVED',
    matching_status VARCHAR(20) NOT NULL DEFAULT 'UNMATCHED',
    verification_status VARCHAR(20) NOT NULL DEFAULT 'UNVERIFIED',
    settlement_status VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN',
    exception_code VARCHAR(64) NULL,
    message_fingerprint CHAR(64) NULL,
    parser_version VARCHAR(40) NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_event_identifier UNIQUE (event_identifier),
    -- Telebirr references are reserved per receiving account; other providers
    -- share the same provider/account scope until their own semantics are known.
    CONSTRAINT uk_payment_gateway_provider_reference
        UNIQUE (payment_provider, receiving_bank_account_id, normalized_transaction_reference),
    CONSTRAINT uk_payment_gateway_event_device_account_provider
        UNIQUE (id, receiving_bank_account_id, payment_provider),
    CONSTRAINT fk_payment_gateway_event_device_scope
        FOREIGN KEY (gateway_device_id, receiving_bank_account_id, payment_provider)
        REFERENCES payment_gateway_devices (id, receiving_bank_account_id, payment_provider),
    CONSTRAINT fk_payment_gateway_event_account
        FOREIGN KEY (receiving_bank_account_id) REFERENCES deposit_receiving_bank_accounts (id),
    CONSTRAINT ck_payment_gateway_event_provider
        CHECK (payment_provider = UPPER(payment_provider)),
    CONSTRAINT ck_payment_gateway_event_amount
        CHECK (amount IS NULL OR amount > 0),
    CONSTRAINT ck_payment_gateway_event_kind
        CHECK (event_kind IN ('PAYMENT', 'REVERSAL', 'CORRECTION', 'UNKNOWN')),
    CONSTRAINT ck_payment_gateway_event_currency
        CHECK (currency IS NULL OR currency = UPPER(currency)),
    CONSTRAINT ck_payment_gateway_event_normalized_reference
        CHECK (normalized_transaction_reference IS NULL
            OR normalized_transaction_reference = UPPER(normalized_transaction_reference)),
    CONSTRAINT ck_payment_gateway_event_ingestion
        CHECK (ingestion_status IN ('ACCEPTED', 'QUARANTINED', 'REJECTED')),
    CONSTRAINT ck_payment_gateway_event_parsing
        CHECK (parsing_status IN ('RECEIVED', 'PARSED', 'FAILED', 'UNKNOWN')),
    CONSTRAINT ck_payment_gateway_event_matching
        CHECK (matching_status IN ('UNMATCHED', 'MATCHED', 'EXCEPTION')),
    CONSTRAINT ck_payment_gateway_event_parsed_fields
        CHECK (parsing_status <> 'PARSED' OR (
            provider_transaction_reference IS NOT NULL
            AND normalized_transaction_reference IS NOT NULL
            AND amount IS NOT NULL
            AND currency IS NOT NULL
        )),
    CONSTRAINT ck_payment_gateway_event_matched_fields
        CHECK (matching_status <> 'MATCHED' OR parsing_status = 'PARSED'),
    -- SMS gateway events are never authoritative verification records.
    CONSTRAINT ck_payment_gateway_event_verification
        CHECK (verification_status = 'UNVERIFIED'),
    CONSTRAINT ck_payment_gateway_event_settlement
        CHECK (settlement_status = 'UNKNOWN'),
    CONSTRAINT ck_payment_gateway_event_exception_code CHECK (exception_code IS NULL OR exception_code IN (
        'UNKNOWN_FORMAT', 'INVALID_EVENT', 'DUPLICATE_REFERENCE', 'REFERENCE_MISMATCH',
        'ACCOUNT_MISMATCH', 'AMOUNT_MISMATCH', 'CURRENCY_MISMATCH', 'PAYER_MISMATCH',
        'AMBIGUOUS_CANDIDATE', 'UNBOUND_ACCOUNT', 'DEVICE_REVOKED', 'OTHER'
    )),
    CONSTRAINT ck_payment_gateway_event_fingerprints
        CHECK ((message_fingerprint IS NULL OR message_fingerprint REGEXP '^[0-9A-Fa-f]{64}$')
            AND (payer_phone_fingerprint IS NULL OR payer_phone_fingerprint REGEXP '^[0-9A-Fa-f]{64}$'))
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_event_matching
    ON payment_gateway_events (matching_status, backend_received_at, id);
CREATE INDEX ix_payment_gateway_event_verification
    ON payment_gateway_events (verification_status, settlement_status, id);
CREATE INDEX ix_payment_gateway_event_account_time
    ON payment_gateway_events (receiving_bank_account_id, backend_received_at, id);

CREATE TABLE payment_gateway_exceptions (
    id BIGINT NOT NULL AUTO_INCREMENT,
    payment_event_id BIGINT NOT NULL,
    deposit_claim_id BIGINT NULL,
    exception_code VARCHAR(64) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    created_at TIMESTAMP(6) NOT NULL,
    resolved_at TIMESTAMP(6) NULL,
    resolved_by_user_id BIGINT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_payment_gateway_exception_event
        FOREIGN KEY (payment_event_id) REFERENCES payment_gateway_events (id),
    CONSTRAINT fk_payment_gateway_exception_claim
        FOREIGN KEY (deposit_claim_id) REFERENCES deposit_claims (id),
    CONSTRAINT fk_payment_gateway_exception_resolver
        FOREIGN KEY (resolved_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_payment_gateway_exception_code CHECK (exception_code IN (
        'UNKNOWN_FORMAT', 'INVALID_EVENT', 'DUPLICATE_REFERENCE', 'REFERENCE_MISMATCH',
        'ACCOUNT_MISMATCH', 'AMOUNT_MISMATCH', 'CURRENCY_MISMATCH', 'PAYER_MISMATCH',
        'AMBIGUOUS_CANDIDATE', 'UNBOUND_ACCOUNT', 'DEVICE_REVOKED', 'OTHER'
    )),
    CONSTRAINT ck_payment_gateway_exception_status CHECK (status IN ('OPEN', 'RESOLVED', 'IGNORED')),
    CONSTRAINT ck_payment_gateway_exception_resolution CHECK (
        (status = 'OPEN' AND resolved_at IS NULL AND resolved_by_user_id IS NULL)
        OR (status IN ('RESOLVED', 'IGNORED') AND resolved_at IS NOT NULL)
    )
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_exception_open
    ON payment_gateway_exceptions (status, created_at, id);
CREATE INDEX ix_payment_gateway_exception_claim
    ON payment_gateway_exceptions (deposit_claim_id, status, created_at);

CREATE TABLE deposit_payment_matches (
    id BIGINT NOT NULL AUTO_INCREMENT,
    deposit_claim_id BIGINT NOT NULL,
    payment_event_id BIGINT NOT NULL,
    matching_result VARCHAR(24) NOT NULL,
    matching_failure_reason VARCHAR(64) NULL,
    matched_at TIMESTAMP(6) NOT NULL,
    verification_evidence_reference VARCHAR(120) NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_deposit_payment_match_claim UNIQUE (deposit_claim_id),
    CONSTRAINT uk_deposit_payment_match_event UNIQUE (payment_event_id),
    CONSTRAINT uk_deposit_payment_match_pair UNIQUE (payment_event_id, deposit_claim_id),
    CONSTRAINT fk_deposit_payment_match_claim
        FOREIGN KEY (deposit_claim_id) REFERENCES deposit_claims (id),
    CONSTRAINT fk_deposit_payment_match_event
        FOREIGN KEY (payment_event_id) REFERENCES payment_gateway_events (id),
    CONSTRAINT ck_deposit_payment_match_result
        CHECK (matching_result IN ('EXACT', 'MISMATCH', 'AMBIGUOUS', 'MANUAL_LINK')),
    CONSTRAINT ck_deposit_payment_match_failure
        CHECK (matching_failure_reason IS NULL OR matching_failure_reason IN (
            'REFERENCE_MISMATCH', 'ACCOUNT_MISMATCH', 'AMOUNT_MISMATCH',
            'CURRENCY_MISMATCH', 'PAYER_MISMATCH', 'DUPLICATE_REFERENCE',
            'AMBIGUOUS_CANDIDATE', 'UNBOUND_ACCOUNT', 'OTHER'
        )),
    CONSTRAINT ck_deposit_payment_match_exact
        CHECK (matching_result NOT IN ('EXACT', 'MANUAL_LINK') OR matching_failure_reason IS NULL)
) ENGINE=InnoDB;

CREATE INDEX ix_deposit_payment_match_result_time
    ON deposit_payment_matches (matching_result, matched_at, id);

-- Reuse the established verification-attempt workflow and evidence provenance;
-- SMS matches are deliberately not inserted here as successful verifications.
ALTER TABLE deposit_verification_attempts
    MODIFY COLUMN reviewer_user_id BIGINT NULL,
    ADD COLUMN payment_event_id BIGINT NULL,
    ADD COLUMN verification_method VARCHAR(40) NULL,
    ADD COLUMN evidence_reference VARCHAR(120) NULL,
    ADD COLUMN verified_at TIMESTAMP(6) NULL,
    ADD COLUMN responsible_system VARCHAR(80) NULL,
    ADD CONSTRAINT uk_deposit_verification_payment_event UNIQUE (payment_event_id),
    ADD CONSTRAINT fk_deposit_verification_payment_event
        FOREIGN KEY (payment_event_id) REFERENCES payment_gateway_events (id),
    ADD CONSTRAINT fk_deposit_verification_payment_match
        FOREIGN KEY (payment_event_id, deposit_claim_id)
        REFERENCES deposit_payment_matches (payment_event_id, deposit_claim_id),
    ADD CONSTRAINT ck_deposit_verification_actor
        CHECK (reviewer_user_id IS NOT NULL OR responsible_system IS NOT NULL),
    ADD CONSTRAINT ck_deposit_verification_method
        CHECK (verification_method IS NULL OR verification_method IN (
            'MANUAL_STATEMENT', 'MANUAL_PROVIDER_PORTAL',
            'PROVIDER_API', 'PROVIDER_SETTLEMENT_FILE', 'LEGACY'
        ));

CREATE INDEX ix_deposit_verification_event_result
    ON deposit_verification_attempts (payment_event_id, outcome, verified_at);

-- Carry the matched event identity into the existing deposit journal. The
-- uniqueness constraints prevent one event from backing two deposit credits.
ALTER TABLE deposit_accounting_journals
    ADD COLUMN payment_event_id BIGINT NULL,
    ADD CONSTRAINT uk_deposit_journal_payment_event UNIQUE (payment_event_id),
    ADD CONSTRAINT fk_deposit_journal_payment_match
        FOREIGN KEY (payment_event_id, deposit_claim_id)
        REFERENCES deposit_payment_matches (payment_event_id, deposit_claim_id);
