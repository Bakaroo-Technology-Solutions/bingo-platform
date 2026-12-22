-- Existing journals are left untouched and remain policy-version 0 for the
-- historical discrepancy report. Every new journal must reference evidence.
ALTER TABLE deposit_verification_attempts
    ADD CONSTRAINT uk_deposit_verification_id_claim UNIQUE (id, deposit_claim_id);

ALTER TABLE deposit_accounting_journals
    ADD COLUMN verification_attempt_id BIGINT NULL,
    ADD COLUMN approval_maker_user_id BIGINT NULL,
    ADD COLUMN evidence_policy_version TINYINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT fk_deposit_journal_verification_claim
        FOREIGN KEY (verification_attempt_id, deposit_claim_id)
        REFERENCES deposit_verification_attempts (id, deposit_claim_id),
    ADD CONSTRAINT fk_deposit_journal_approval_maker
        FOREIGN KEY (approval_maker_user_id) REFERENCES users (id);

ALTER TABLE deposit_accounting_journals
    ALTER COLUMN evidence_policy_version SET DEFAULT 1,
    DROP CHECK ck_deposit_journal_separation,
    ADD CONSTRAINT ck_deposit_journal_separation CHECK (
        evidence_policy_version = 0 OR (
            verification_attempt_id IS NOT NULL
            AND approval_maker_user_id IS NOT NULL
            AND player_reference_match = false
            AND verifier_user_id <> approver_user_id
            AND (
                (simulated = true
                    AND (statement_recorded_by_user_id IS NULL
                        OR (statement_recorded_by_user_id <> verifier_user_id
                            AND statement_recorded_by_user_id <> approver_user_id)))
                OR (simulated = false
                    AND statement_recorded_by_user_id IS NOT NULL
                    AND statement_recorded_by_user_id <> verifier_user_id
                    AND statement_recorded_by_user_id <> approver_user_id)
            )
        )
    );

CREATE INDEX ix_deposit_journal_verification_attempt
    ON deposit_accounting_journals (verification_attempt_id);
