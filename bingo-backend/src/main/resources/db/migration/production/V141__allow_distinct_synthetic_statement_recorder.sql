-- Preserve forward-only migration history: V132 remains byte-for-byte aligned
-- with the version already applied to the development schema. Synthetic QA
-- evidence may now retain a distinct recorder, while real statement evidence
-- continues to require a recorder separate from verifier and approver.
ALTER TABLE deposit_accounting_journals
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
