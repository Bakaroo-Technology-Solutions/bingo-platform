-- Authenticated device heartbeats distribute this audited provider configuration.
CREATE TABLE payment_gateway_provider_settings (
    provider_name VARCHAR(32) NOT NULL,
    enabled BOOLEAN NOT NULL,
    authorized_sms_sender_identifiers JSON NOT NULL,
    currency CHAR(3) NOT NULL,
    provider_timezone VARCHAR(64) NOT NULL,
    supported_parser_version VARCHAR(40) NOT NULL,
    configuration_version INT NOT NULL,
    updated_by_user_id BIGINT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (provider_name),
    CONSTRAINT fk_payment_gateway_provider_settings_actor
        FOREIGN KEY (updated_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_payment_gateway_provider_settings_provider
        CHECK (provider_name = 'TELEBIRR'),
    CONSTRAINT ck_payment_gateway_provider_settings_currency
        CHECK (currency = 'ETB'),
    CONSTRAINT ck_payment_gateway_provider_settings_version
        CHECK (configuration_version > 0),
    CONSTRAINT ck_payment_gateway_provider_settings_parser
        CHECK (supported_parser_version = 'telebirr-incoming-template-v1')
) ENGINE=InnoDB;

INSERT INTO payment_gateway_provider_settings
    (provider_name, enabled, authorized_sms_sender_identifiers, currency, provider_timezone,
     supported_parser_version, configuration_version, updated_by_user_id, updated_at)
VALUES
    ('TELEBIRR', TRUE, JSON_ARRAY('127'), 'ETB', 'Africa/Addis_Ababa',
     'telebirr-incoming-template-v1', 1, NULL, UTC_TIMESTAMP(6));
