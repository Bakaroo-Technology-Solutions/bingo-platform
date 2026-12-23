ALTER TABLE payment_gateway_events
    DROP CHECK ck_payment_gateway_event_payer_mask,
    MODIFY COLUMN payer_phone_masked VARCHAR(40) NULL,
    ADD CONSTRAINT ck_payment_gateway_event_payer_mask CHECK (
        payer_phone_masked IS NULL
        OR payer_phone_masked REGEXP '^\\*{3}[0-9]{4}$'
        OR payer_phone_masked REGEXP '^[0-9]{2,6}[*xX•]{1,12}[0-9]{2,6}$'
    );

ALTER TABLE deposit_payment_matches
    ADD COLUMN payer_validation_status VARCHAR(32) NULL,
    ADD CONSTRAINT ck_deposit_payment_match_payer_validation CHECK (
        payer_validation_status IS NULL OR payer_validation_status IN (
            'FULL_NUMBER_MATCH', 'MASKED_NUMBER_CONSISTENT', 'NUMBER_MISMATCH',
            'NUMBER_UNAVAILABLE', 'INVALID_MASKED_NUMBER'
        )
    );

ALTER TABLE payment_gateway_provider_settings
    DROP CHECK ck_payment_gateway_provider_settings_parser,
    ADD CONSTRAINT ck_payment_gateway_provider_settings_parser
        CHECK (supported_parser_version IN (
            'telebirr-incoming-template-v1',
            'telebirr-incoming-template-v2'
        ));

UPDATE payment_gateway_provider_settings
SET supported_parser_version='telebirr-incoming-template-v2',
    configuration_version=configuration_version + 1,
    updated_at=UTC_TIMESTAMP(6)
WHERE provider_name='TELEBIRR'
  AND supported_parser_version='telebirr-incoming-template-v1';

ALTER TABLE payment_gateway_provider_settings
    DROP CHECK ck_payment_gateway_provider_settings_parser,
    ADD CONSTRAINT ck_payment_gateway_provider_settings_parser
        CHECK (supported_parser_version = 'telebirr-incoming-template-v2');
