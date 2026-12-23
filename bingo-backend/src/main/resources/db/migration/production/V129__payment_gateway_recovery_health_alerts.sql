ALTER TABLE payment_gateway_operational_alerts
    DROP CHECK ck_payment_gateway_alert_type,
    ADD CONSTRAINT ck_payment_gateway_alert_type CHECK (
        alert_type IN (
            'HEARTBEAT_MISSING',
            'EXTENDED_OFFLINE',
            'DEVICE_QUEUE_GROWING',
            'MESSAGE_DELIVERY_STALLED',
            'PARSER_FAILURES',
            'PROCESSING_BACKLOG',
            'MATCHING_FAILURES'
        )
    );
