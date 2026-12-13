ALTER TABLE deposit_accounting_journals
    ADD COLUMN player_reference_match boolean NOT NULL DEFAULT false;

ALTER TABLE deposit_accounting_journals
    DROP CHECK ck_deposit_journal_separation,
    ADD CONSTRAINT ck_deposit_journal_separation CHECK (
        legacy_separation_exception = true OR (
            (
                verifier_user_id <> approver_user_id
                OR (simulated = false AND player_reference_match = true)
            )
            AND (
                (
                    simulated = true
                    AND player_reference_match = false
                    AND statement_recorded_by_user_id IS NULL
                )
                OR (
                    simulated = false
                    AND (
                        (
                            player_reference_match = true
                            AND statement_recorded_by_user_id IS NULL
                        )
                        OR (
                            player_reference_match = false
                            AND statement_recorded_by_user_id IS NOT NULL
                            AND statement_recorded_by_user_id <> verifier_user_id
                            AND statement_recorded_by_user_id <> approver_user_id
                        )
                    )
                )
            )
        )
    );
