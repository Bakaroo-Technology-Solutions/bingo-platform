ALTER TABLE payment_gateway_matching_outbox
    DROP CHECK ck_payment_gateway_matching_outbox_status,
    ADD CONSTRAINT ck_payment_gateway_matching_outbox_status
        CHECK (status IN ('PENDING', 'RETRY', 'COMPLETED', 'FAILED'));

CREATE TABLE payment_gateway_job_leases (
    process_key VARCHAR(64) NOT NULL,
    owner_token CHAR(36) NULL,
    lease_expires_at TIMESTAMP(6) NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (process_key),
    CONSTRAINT ck_payment_gateway_job_lease_owner CHECK (
        (owner_token IS NULL AND lease_expires_at IS NULL)
        OR (owner_token IS NOT NULL AND lease_expires_at IS NOT NULL)
    )
) ENGINE=InnoDB;

INSERT INTO payment_gateway_job_leases (process_key, updated_at)
VALUES
    ('payment-gateway-matching-recovery', UTC_TIMESTAMP(6)),
    ('payment-gateway-daily-reconciliation', UTC_TIMESTAMP(6));

CREATE TABLE payment_gateway_processing_runs (
    id BIGINT NOT NULL AUTO_INCREMENT,
    process_key VARCHAR(64) NOT NULL,
    trigger_type VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    triggered_by_user_id BIGINT NULL,
    started_at TIMESTAMP(6) NOT NULL,
    completed_at TIMESTAMP(6) NULL,
    recovered_outbox_count INT NOT NULL DEFAULT 0,
    processed_event_count INT NOT NULL DEFAULT 0,
    retryable_failure_count INT NOT NULL DEFAULT 0,
    unrecovered_failure_count INT NOT NULL DEFAULT 0,
    backlog_count BIGINT NULL,
    oldest_backlog_at TIMESTAMP(6) NULL,
    error_code VARCHAR(64) NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_payment_gateway_run_actor
        FOREIGN KEY (triggered_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_payment_gateway_run_trigger
        CHECK (trigger_type IN ('SCHEDULED', 'MANUAL')),
    CONSTRAINT ck_payment_gateway_run_status
        CHECK (status IN ('RUNNING', 'SUCCEEDED', 'DEGRADED', 'FAILED', 'SKIPPED')),
    CONSTRAINT ck_payment_gateway_run_counts
        CHECK (recovered_outbox_count >= 0 AND processed_event_count >= 0
            AND retryable_failure_count >= 0 AND unrecovered_failure_count >= 0)
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_processing_runs_recent
    ON payment_gateway_processing_runs (process_key, started_at DESC, id DESC);
CREATE INDEX ix_payment_gateway_processing_runs_status
    ON payment_gateway_processing_runs (status, started_at, id);

CREATE TABLE payment_gateway_operational_alerts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    alert_type VARCHAR(40) NOT NULL,
    subject_key VARCHAR(120) NOT NULL,
    gateway_device_id BIGINT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    first_seen_at TIMESTAMP(6) NOT NULL,
    last_seen_at TIMESTAMP(6) NOT NULL,
    occurrence_count BIGINT NOT NULL DEFAULT 1,
    resolved_at TIMESTAMP(6) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_alert_dedupe UNIQUE (alert_type, subject_key),
    CONSTRAINT fk_payment_gateway_alert_device
        FOREIGN KEY (gateway_device_id) REFERENCES payment_gateway_devices (id),
    CONSTRAINT ck_payment_gateway_alert_type CHECK (
        alert_type IN ('HEARTBEAT_MISSING', 'EXTENDED_OFFLINE', 'DEVICE_QUEUE_GROWING')
    ),
    CONSTRAINT ck_payment_gateway_alert_status CHECK (status IN ('OPEN', 'RESOLVED')),
    CONSTRAINT ck_payment_gateway_alert_occurrences CHECK (occurrence_count > 0),
    CONSTRAINT ck_payment_gateway_alert_resolution CHECK (
        (status = 'OPEN' AND resolved_at IS NULL)
        OR (status = 'RESOLVED' AND resolved_at IS NOT NULL)
    )
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_alert_open
    ON payment_gateway_operational_alerts (status, last_seen_at, id);

CREATE TABLE payment_gateway_provider_report_imports (
    id BIGINT NOT NULL AUTO_INCREMENT,
    receiving_bank_account_id BIGINT NOT NULL,
    report_reference VARCHAR(120) NOT NULL,
    idempotency_key VARCHAR(80) NOT NULL,
    request_fingerprint CHAR(64) NOT NULL,
    coverage_start TIMESTAMP(6) NOT NULL,
    coverage_end TIMESTAMP(6) NOT NULL,
    imported_by_user_id BIGINT NOT NULL,
    imported_at TIMESTAMP(6) NOT NULL,
    transaction_count INT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_provider_report_actor_key
        UNIQUE (imported_by_user_id, idempotency_key),
    CONSTRAINT uk_payment_gateway_provider_report_reference
        UNIQUE (receiving_bank_account_id, report_reference),
    CONSTRAINT fk_payment_gateway_provider_report_account
        FOREIGN KEY (receiving_bank_account_id) REFERENCES deposit_receiving_bank_accounts (id),
    CONSTRAINT fk_payment_gateway_provider_report_actor
        FOREIGN KEY (imported_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_payment_gateway_provider_report_coverage
        CHECK (coverage_end > coverage_start),
    CONSTRAINT ck_payment_gateway_provider_report_count CHECK (transaction_count >= 0),
    CONSTRAINT ck_payment_gateway_provider_report_fingerprint
        CHECK (request_fingerprint REGEXP '^[0-9A-Fa-f]{64}$')
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_provider_report_coverage
    ON payment_gateway_provider_report_imports
        (receiving_bank_account_id, coverage_start, coverage_end, imported_at);

CREATE TABLE payment_gateway_provider_report_rows (
    id BIGINT NOT NULL AUTO_INCREMENT,
    import_id BIGINT NOT NULL,
    source_row_number INT NOT NULL,
    normalized_transaction_reference VARCHAR(120) NOT NULL,
    event_kind VARCHAR(20) NOT NULL,
    transaction_direction VARCHAR(12) NOT NULL,
    amount DECIMAL(19,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    provider_transaction_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_provider_report_row UNIQUE (import_id, source_row_number),
    CONSTRAINT fk_payment_gateway_provider_report_row_import
        FOREIGN KEY (import_id) REFERENCES payment_gateway_provider_report_imports (id),
    CONSTRAINT ck_payment_gateway_provider_report_row_number CHECK (source_row_number > 0),
    CONSTRAINT ck_payment_gateway_provider_report_row_kind
        CHECK (event_kind IN ('PAYMENT', 'REVERSAL')),
    CONSTRAINT ck_payment_gateway_provider_report_row_direction
        CHECK (transaction_direction IN ('INCOMING', 'OUTGOING')),
    CONSTRAINT ck_payment_gateway_provider_report_row_amount CHECK (amount > 0),
    CONSTRAINT ck_payment_gateway_provider_report_row_currency CHECK (currency = UPPER(currency)),
    CONSTRAINT ck_payment_gateway_provider_report_row_reference
        CHECK (normalized_transaction_reference = UPPER(normalized_transaction_reference))
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_provider_report_row_reference
    ON payment_gateway_provider_report_rows (normalized_transaction_reference, event_kind, import_id);
CREATE INDEX ix_payment_gateway_provider_report_row_time
    ON payment_gateway_provider_report_rows (provider_transaction_at, import_id);

CREATE TABLE payment_gateway_daily_reconciliation_reports (
    id BIGINT NOT NULL AUTO_INCREMENT,
    business_date DATE NOT NULL,
    status VARCHAR(24) NOT NULL,
    provider_evidence_count BIGINT NOT NULL DEFAULT 0,
    gateway_event_count BIGINT NOT NULL DEFAULT 0,
    matched_deposit_count BIGINT NOT NULL DEFAULT 0,
    verified_deposit_count BIGINT NOT NULL DEFAULT 0,
    wallet_credit_count BIGINT NOT NULL DEFAULT 0,
    ledger_entry_count BIGINT NOT NULL DEFAULT 0,
    open_exception_count BIGINT NOT NULL DEFAULT 0,
    provider_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    gateway_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    verified_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    wallet_credit_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    ledger_amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    generated_at TIMESTAMP(6) NOT NULL,
    generated_by_user_id BIGINT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_daily_reconciliation_date UNIQUE (business_date),
    CONSTRAINT fk_payment_gateway_daily_reconciliation_actor
        FOREIGN KEY (generated_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_payment_gateway_daily_reconciliation_status
        CHECK (status IN ('NO_PROVIDER_COVERAGE', 'RECONCILED', 'DISCREPANCIES')),
    CONSTRAINT ck_payment_gateway_daily_reconciliation_counts CHECK (
        provider_evidence_count >= 0 AND gateway_event_count >= 0 AND matched_deposit_count >= 0
        AND verified_deposit_count >= 0 AND wallet_credit_count >= 0
        AND ledger_entry_count >= 0 AND open_exception_count >= 0
    )
) ENGINE=InnoDB;

CREATE INDEX ix_payment_gateway_daily_reconciliation_generated
    ON payment_gateway_daily_reconciliation_reports (generated_at, business_date);

CREATE TABLE payment_gateway_daily_reconciliation_findings (
    id BIGINT NOT NULL AUTO_INCREMENT,
    report_id BIGINT NOT NULL,
    finding_code VARCHAR(64) NOT NULL,
    record_count BIGINT NOT NULL,
    amount DECIMAL(19,2) NOT NULL DEFAULT 0.00,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_gateway_daily_reconciliation_finding
        UNIQUE (report_id, finding_code),
    CONSTRAINT fk_payment_gateway_daily_reconciliation_finding_report
        FOREIGN KEY (report_id) REFERENCES payment_gateway_daily_reconciliation_reports (id),
    CONSTRAINT ck_payment_gateway_daily_reconciliation_finding_count CHECK (record_count >= 0)
) ENGINE=InnoDB;
