ALTER TABLE deposit_claims
    ADD COLUMN approval_payment_reference varchar(120) NULL,
    ADD COLUMN approval_reason varchar(64) NULL,
    ADD COLUMN approval_maker_user_id bigint NULL,
    ADD COLUMN approval_submitted_at timestamp(6) NULL,
    ADD CONSTRAINT fk_deposit_claim_approval_maker
        FOREIGN KEY (approval_maker_user_id) REFERENCES users (id),
    ADD CONSTRAINT ck_deposit_claim_completion_pending CHECK (
        status <> 'COMPLETION_PENDING'
        OR (
            approval_payment_reference IS NOT NULL
            AND approval_reason IS NOT NULL
            AND approval_maker_user_id IS NOT NULL
            AND approval_submitted_at IS NOT NULL
        )
    );
