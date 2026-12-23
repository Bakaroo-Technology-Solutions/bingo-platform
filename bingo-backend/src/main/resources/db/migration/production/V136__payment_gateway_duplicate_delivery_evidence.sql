ALTER TABLE payment_gateway_events
    ADD COLUMN duplicate_delivery_count BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN conflicting_delivery_count BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_payment_gateway_duplicate_delivery_count CHECK (duplicate_delivery_count >= 0),
    ADD CONSTRAINT ck_payment_gateway_conflicting_delivery_count CHECK (conflicting_delivery_count >= 0);

CREATE TABLE payment_gateway_event_delivery_conflicts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    payment_event_id BIGINT NOT NULL,
    incoming_event_identifier VARCHAR(64) NOT NULL,
    gateway_device_id BIGINT NOT NULL,
    payment_provider VARCHAR(32) NOT NULL,
    receiving_bank_account_id BIGINT NOT NULL,
    normalized_transaction_reference VARCHAR(120) NOT NULL,
    event_kind VARCHAR(20) NOT NULL,
    transaction_direction VARCHAR(12) NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    payer_phone_fingerprint CHAR(64) NULL,
    payer_phone_fingerprint_key_id VARCHAR(40) NULL,
    payer_phone_masked VARCHAR(40) NULL,
    provider_transaction_at TIMESTAMP(6) NULL,
    message_fingerprint CHAR(64) NOT NULL,
    parser_version VARCHAR(40) NOT NULL,
    conflict_code VARCHAR(40) NOT NULL,
    observed_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_gateway_delivery_conflict_event FOREIGN KEY (payment_event_id)
        REFERENCES payment_gateway_events(id),
    CONSTRAINT fk_gateway_delivery_conflict_device FOREIGN KEY (gateway_device_id)
        REFERENCES payment_gateway_devices(id),
    CONSTRAINT fk_gateway_delivery_conflict_account FOREIGN KEY (receiving_bank_account_id)
        REFERENCES deposit_receiving_bank_accounts(id),
    CONSTRAINT ck_gateway_delivery_conflict_kind CHECK (event_kind IN ('PAYMENT','REVERSAL')),
    CONSTRAINT ck_gateway_delivery_conflict_direction CHECK (transaction_direction IN ('INCOMING','OUTGOING','UNKNOWN')),
    CONSTRAINT ck_gateway_delivery_conflict_amount CHECK (amount > 0),
    CONSTRAINT ck_gateway_delivery_conflict_payer CHECK (
        (payer_phone_fingerprint IS NULL AND payer_phone_fingerprint_key_id IS NULL)
        OR (payer_phone_fingerprint IS NOT NULL AND payer_phone_fingerprint_key_id IS NOT NULL)
    )
) ENGINE=InnoDB;

CREATE INDEX ix_gateway_delivery_conflicts_event_time
    ON payment_gateway_event_delivery_conflicts (payment_event_id, observed_at, id);
CREATE INDEX ix_gateway_delivery_conflicts_reference
    ON payment_gateway_event_delivery_conflicts (payment_provider, receiving_bank_account_id,
        normalized_transaction_reference, observed_at);
