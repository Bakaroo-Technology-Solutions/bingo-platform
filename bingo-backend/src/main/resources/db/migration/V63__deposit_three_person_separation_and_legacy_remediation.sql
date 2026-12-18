-- Preserve historic journal values. A production journal can only acquire a
-- statement recorder from the matched statement entry already referenced by
-- its verification attempt. Rows predating three-person separation that lack
-- this evidence are explicitly grandfathered; new rows default to false and
-- remain subject to the full separation constraint below.
ALTER TABLE deposit_accounting_journals
    ADD COLUMN statement_recorded_by_user_id bigint NULL,
    ADD COLUMN legacy_separation_exception boolean NOT NULL DEFAULT false;

UPDATE deposit_accounting_journals j
JOIN deposit_verification_attempts v
  ON v.deposit_claim_id = j.deposit_claim_id
 AND v.outcome = 'MATCHED'
JOIN deposit_bank_statement_entries s
  ON s.id = v.statement_entry_id
SET j.statement_recorded_by_user_id = s.recorded_by_user_id
WHERE j.simulated = false
  AND j.statement_recorded_by_user_id IS NULL;

UPDATE deposit_accounting_journals j
SET j.legacy_separation_exception = true
WHERE j.verifier_user_id = j.approver_user_id
   OR (j.simulated = false AND NOT EXISTS (
        SELECT 1
        FROM deposit_verification_attempts v
        JOIN deposit_bank_statement_entries s
          ON s.id = v.statement_entry_id
        WHERE v.deposit_claim_id = j.deposit_claim_id
          AND v.outcome = 'MATCHED'
          AND s.recorded_by_user_id IS NOT NULL
          AND s.recorded_by_user_id <> j.verifier_user_id
          AND s.recorded_by_user_id <> j.approver_user_id
   ));

ALTER TABLE deposit_accounting_journals
    ADD CONSTRAINT fk_deposit_journal_statement_recorder
        FOREIGN KEY (statement_recorded_by_user_id) REFERENCES users (id),
    ADD CONSTRAINT ck_deposit_journal_separation CHECK (
        legacy_separation_exception = true OR (
          verifier_user_id <> approver_user_id
          AND (
            (simulated = true AND statement_recorded_by_user_id IS NULL)
            OR
            (simulated = false
                AND statement_recorded_by_user_id IS NOT NULL
                AND statement_recorded_by_user_id <> verifier_user_id
                AND statement_recorded_by_user_id <> approver_user_id)
          )
        )
    );

CREATE TABLE deposit_claim_receiving_account_remediations (
    id bigint NOT NULL AUTO_INCREMENT,
    deposit_claim_id bigint NOT NULL,
    receiving_bank_account_id bigint NOT NULL,
    actor_user_id bigint NOT NULL,
    supporting_evidence_reference varchar(120) NOT NULL,
    created_at timestamp(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_deposit_account_remediation_claim
        FOREIGN KEY (deposit_claim_id) REFERENCES deposit_claims (id),
    CONSTRAINT fk_deposit_account_remediation_account
        FOREIGN KEY (receiving_bank_account_id) REFERENCES deposit_receiving_bank_accounts (id),
    CONSTRAINT fk_deposit_account_remediation_actor
        FOREIGN KEY (actor_user_id) REFERENCES users (id),
    CONSTRAINT uk_deposit_account_remediation_claim UNIQUE (deposit_claim_id)
) ENGINE=InnoDB;
