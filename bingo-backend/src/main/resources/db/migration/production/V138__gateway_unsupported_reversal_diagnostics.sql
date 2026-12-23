ALTER TABLE payment_gateway_devices
    ADD COLUMN unsupported_reversal_count INT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_gateway_unsupported_reversal_count
        CHECK (unsupported_reversal_count >= 0);
