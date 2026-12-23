ALTER TABLE payment_gateway_events
    ADD COLUMN payer_phone_masked VARCHAR(7) NULL,
    ADD CONSTRAINT ck_payment_gateway_event_payer_mask CHECK (
        payer_phone_masked IS NULL OR payer_phone_masked REGEXP '^\\*{3}[0-9]{4}$'
    );

ALTER TABLE deposit_claims
    ADD COLUMN submission_method VARCHAR(16) NOT NULL DEFAULT 'MANUAL',
    ADD CONSTRAINT ck_deposit_claim_submission_method
        CHECK (submission_method IN ('MANUAL', 'SMS_PASTE'));
