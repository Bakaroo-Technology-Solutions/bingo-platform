-- Preserve SMS as untrusted evidence. This migration adds candidate/selection
-- integrity without changing existing wallet balances or deposit journals.

ALTER TABLE payment_gateway_events
    ADD COLUMN payer_phone_fingerprint_expires_at TIMESTAMP(6) NULL,
    ADD INDEX ix_payment_gateway_event_pii_retention (payer_phone_fingerprint_expires_at, id),
    ADD CONSTRAINT ck_payment_gateway_event_phone_retention CHECK (
        (payer_phone_fingerprint IS NULL
            AND payer_phone_fingerprint_key_id IS NULL
            AND payer_phone_fingerprint_expires_at IS NULL)
        OR
        (payer_phone_fingerprint IS NOT NULL
            AND payer_phone_fingerprint_key_id IS NOT NULL
            AND payer_phone_fingerprint_expires_at IS NOT NULL
            AND payer_phone_fingerprint_expires_at >= backend_received_at)
    ),
    MODIFY COLUMN message_fingerprint CHAR(64) NULL
        COMMENT 'HMAC of canonical minimal event only; never hash or store raw SMS text';

-- Preserve the deposit-claim foreign key's supporting index when replacing
-- the single-match uniqueness rule with a selectable candidate set.
CREATE INDEX ix_deposit_payment_match_claim
    ON deposit_payment_matches (deposit_claim_id);

ALTER TABLE deposit_payment_matches
    DROP INDEX uk_deposit_payment_match_claim,
    DROP INDEX uk_deposit_payment_match_event,
    ADD CONSTRAINT uk_deposit_payment_match_event_claim_result
        UNIQUE (payment_event_id, deposit_claim_id, matching_result);

CREATE TABLE deposit_payment_match_selections (
    deposit_claim_id BIGINT NOT NULL,
    payment_event_id BIGINT NOT NULL,
    matching_result VARCHAR(24) NOT NULL,
    selected_at TIMESTAMP(6) NOT NULL,
    selected_by_user_id BIGINT NULL,
    selected_by_system VARCHAR(80) NULL,
    selection_reason VARCHAR(500) NOT NULL,
    PRIMARY KEY (deposit_claim_id),
    CONSTRAINT uk_deposit_payment_selection_event UNIQUE (payment_event_id),
    CONSTRAINT uk_deposit_payment_selection_pair UNIQUE (payment_event_id, deposit_claim_id),
    CONSTRAINT fk_deposit_payment_selection_match
        FOREIGN KEY (payment_event_id, deposit_claim_id, matching_result)
        REFERENCES deposit_payment_matches (payment_event_id, deposit_claim_id, matching_result),
    CONSTRAINT fk_deposit_payment_selection_user
        FOREIGN KEY (selected_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_deposit_payment_selection_result
        CHECK (matching_result IN ('EXACT', 'MANUAL_LINK')),
    CONSTRAINT ck_deposit_payment_selection_actor
        CHECK ((selected_by_user_id IS NOT NULL) <> (selected_by_system IS NOT NULL))
) ENGINE=InnoDB;

-- Preserve only selections already evidenced by an existing financial journal.
-- This does not change any historical journal or wallet record.
INSERT INTO deposit_payment_match_selections (
    deposit_claim_id,
    payment_event_id,
    matching_result,
    selected_at,
    selected_by_system,
    selection_reason
)
SELECT journal.deposit_claim_id,
       journal.payment_event_id,
       match_row.matching_result,
       journal.created_at,
       'V117_JOURNAL_LINK',
       'Preserved pre-existing deposit journal event association'
FROM deposit_accounting_journals journal
JOIN deposit_payment_matches match_row
  ON match_row.deposit_claim_id = journal.deposit_claim_id
 AND match_row.payment_event_id = journal.payment_event_id
WHERE journal.payment_event_id IS NOT NULL;

ALTER TABLE deposit_accounting_journals
    ADD CONSTRAINT fk_deposit_journal_payment_selection
        FOREIGN KEY (payment_event_id, deposit_claim_id)
        REFERENCES deposit_payment_match_selections (payment_event_id, deposit_claim_id);

-- Repeated review attempts may refer to the same event. A matched SMS event
-- remains non-authoritative; independent verification has no SMS event link.
ALTER TABLE deposit_verification_attempts
    DROP INDEX uk_deposit_verification_payment_event,
    DROP CHECK ck_deposit_verification_actor,
    ADD CONSTRAINT ck_deposit_verification_actor CHECK (
        (reviewer_user_id IS NOT NULL) <> (responsible_system IS NOT NULL)
    ),
    ADD CONSTRAINT ck_deposit_verification_sms_not_verified
        CHECK (payment_event_id IS NULL OR outcome <> 'MATCHED');

ALTER TABLE payment_gateway_exceptions
    ADD CONSTRAINT ck_payment_gateway_exception_resolved_actor CHECK (
        (status = 'OPEN' AND resolved_at IS NULL AND resolved_by_user_id IS NULL)
        OR
        (status IN ('RESOLVED', 'IGNORED')
            AND resolved_at IS NOT NULL
            AND resolved_by_user_id IS NOT NULL)
    );

-- Existing transaction idempotency is operation-scoped. This additional key
-- prevents another operation ID from crediting the same deposit claim twice.
ALTER TABLE wallet_transactions
    ADD COLUMN deposit_claim_credit_reference_id BIGINT
        GENERATED ALWAYS AS (
            CASE
                WHEN transaction_type = 'DEPOSIT_CREDIT'
                    AND reference_type = 'DEPOSIT_CLAIM'
                THEN reference_id
                ELSE NULL
            END
        ) STORED,
    ADD CONSTRAINT uk_wallet_deposit_claim_credit
        UNIQUE (deposit_claim_credit_reference_id),
    ADD CONSTRAINT ck_wallet_deposit_credit_claim_reference CHECK (
        transaction_type <> 'DEPOSIT_CREDIT'
        OR reference_type IS NULL
        OR reference_type <> 'DEPOSIT_CLAIM'
        OR reference_id IS NOT NULL
    );
