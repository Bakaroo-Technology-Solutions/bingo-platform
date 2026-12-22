-- v3 extracts the reference token independently of line layout. Keep legacy event
-- versions accepted by the ingestion service while gateways drain durable queues.
ALTER TABLE payment_gateway_provider_settings
    DROP CHECK ck_payment_gateway_provider_settings_parser,
    ADD CONSTRAINT ck_payment_gateway_provider_settings_parser
        CHECK (supported_parser_version IN (
            'telebirr-incoming-template-v2',
            'telebirr-incoming-template-v3'
        ));

UPDATE payment_gateway_provider_settings
SET supported_parser_version='telebirr-incoming-template-v3',
    configuration_version=configuration_version + 1,
    updated_at=UTC_TIMESTAMP(6)
WHERE provider_name='TELEBIRR'
  AND supported_parser_version='telebirr-incoming-template-v2';

ALTER TABLE payment_gateway_provider_settings
    DROP CHECK ck_payment_gateway_provider_settings_parser,
    ADD CONSTRAINT ck_payment_gateway_provider_settings_parser
        CHECK (supported_parser_version = 'telebirr-incoming-template-v3');
