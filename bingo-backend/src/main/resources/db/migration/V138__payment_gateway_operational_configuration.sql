ALTER TABLE payment_gateway_health_settings
    ADD COLUMN automatic_matching_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN matching_retry_base_seconds INT NOT NULL DEFAULT 5,
    ADD COLUMN matching_max_attempts INT NOT NULL DEFAULT 8,
    ADD COLUMN processing_backlog_threshold INT NOT NULL DEFAULT 50,
    ADD COLUMN processing_backlog_age_seconds INT NOT NULL DEFAULT 300,
    ADD COLUMN queued_event_alert_threshold INT NOT NULL DEFAULT 100,
    ADD CONSTRAINT ck_gateway_health_operational_ranges CHECK (
        matching_retry_base_seconds BETWEEN 1 AND 3600 AND
        matching_max_attempts BETWEEN 1 AND 20 AND
        processing_backlog_threshold BETWEEN 1 AND 100000 AND
        processing_backlog_age_seconds BETWEEN 1 AND 604800 AND
        queued_event_alert_threshold BETWEEN 1 AND 100000
    );
