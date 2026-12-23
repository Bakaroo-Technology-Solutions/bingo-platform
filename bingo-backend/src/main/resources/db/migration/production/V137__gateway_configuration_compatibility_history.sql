ALTER TABLE payment_gateway_events
    ADD COLUMN provider_configuration_version INT NOT NULL DEFAULT 0 AFTER parser_version,
    ADD CONSTRAINT ck_payment_gateway_event_provider_configuration_version
        CHECK (provider_configuration_version >= 0);

ALTER TABLE payment_gateway_devices
    ADD COLUMN reported_parser_version VARCHAR(40) NULL;

CREATE TABLE payment_gateway_provider_configuration_history (
    provider_name VARCHAR(32) NOT NULL,
    configuration_version INT NOT NULL,
    enabled BOOLEAN NOT NULL,
    authorized_sms_sender_identifiers JSON NOT NULL,
    currency VARCHAR(3) NOT NULL,
    provider_timezone VARCHAR(64) NOT NULL,
    supported_parser_version VARCHAR(40) NOT NULL,
    updated_by_user_id BIGINT NULL,
    effective_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (provider_name, configuration_version),
    CONSTRAINT ck_gateway_provider_history_version CHECK (configuration_version > 0),
    CONSTRAINT ck_gateway_provider_history_currency CHECK (currency = 'ETB'),
    CONSTRAINT fk_gateway_provider_history_actor FOREIGN KEY (updated_by_user_id) REFERENCES users(id)
) ENGINE=InnoDB;

INSERT INTO payment_gateway_provider_configuration_history
    (provider_name, configuration_version, enabled, authorized_sms_sender_identifiers,
     currency, provider_timezone, supported_parser_version, updated_by_user_id, effective_at)
SELECT provider_name, configuration_version, enabled, authorized_sms_sender_identifiers,
       currency, provider_timezone, supported_parser_version, updated_by_user_id, updated_at
FROM payment_gateway_provider_settings;

CREATE INDEX ix_gateway_provider_history_effective
    ON payment_gateway_provider_configuration_history (provider_name, effective_at, configuration_version);
