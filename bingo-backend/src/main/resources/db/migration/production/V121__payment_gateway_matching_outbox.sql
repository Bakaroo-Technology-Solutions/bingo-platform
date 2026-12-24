CREATE TABLE payment_gateway_matching_outbox (
    id BIGINT NOT NULL AUTO_INCREMENT,
    payment_event_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempt_count INT NOT NULL DEFAULT 0,
    available_at TIMESTAMP(6) NOT NULL,
    last_error_code VARCHAR(64) NULL,
    created_at TIMESTAMP(6) NOT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_matching_outbox_event UNIQUE (payment_event_id),
    CONSTRAINT fk_payment_gateway_matching_outbox_event
        FOREIGN KEY (payment_event_id) REFERENCES payment_gateway_events (id),
    CONSTRAINT ck_payment_gateway_matching_outbox_status
        CHECK (status IN ('PENDING', 'RETRY', 'COMPLETED')),
    CONSTRAINT ck_payment_gateway_matching_outbox_attempts
        CHECK (attempt_count >= 0)
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_matching_outbox_available
    ON payment_gateway_matching_outbox (status, available_at, id);

INSERT INTO payment_gateway_matching_outbox (
    payment_event_id, status, attempt_count, available_at, created_at, updated_at
)
SELECT id, 'PENDING', 0, CURRENT_TIMESTAMP(6), created_at, updated_at
FROM payment_gateway_events
WHERE ingestion_status = 'ACCEPTED'
  AND parsing_status = 'PARSED'
  AND matching_status = 'UNMATCHED'
  AND verification_status = 'UNVERIFIED'
  AND settlement_status = 'UNKNOWN';
