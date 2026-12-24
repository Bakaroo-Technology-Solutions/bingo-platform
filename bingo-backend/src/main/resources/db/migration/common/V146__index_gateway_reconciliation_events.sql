CREATE INDEX ix_payment_gateway_event_reconciliation
    ON payment_gateway_events (
        payment_provider,
        event_kind,
        transaction_direction,
        ingestion_status,
        currency,
        provider_transaction_at
    );
