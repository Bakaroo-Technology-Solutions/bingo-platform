CREATE TABLE deposit_statement_evidence_matches (
    statement_entry_id bigint not null,
    deposit_claim_id bigint not null,
    matched_at timestamp(6) not null,
    primary key (statement_entry_id),
    key ix_deposit_statement_evidence_claim (deposit_claim_id),
    constraint fk_deposit_statement_evidence_statement foreign key (statement_entry_id)
        references deposit_bank_statement_entries (id) on delete cascade,
    constraint fk_deposit_statement_evidence_claim foreign key (deposit_claim_id)
        references deposit_claims (id) on delete cascade
) engine=InnoDB;

INSERT INTO deposit_statement_evidence_matches (statement_entry_id, deposit_claim_id, matched_at)
SELECT statement_entry_id, deposit_claim_id, MIN(created_at)
FROM deposit_verification_attempts
WHERE statement_entry_id IS NOT NULL
  AND outcome = 'MATCHED'
GROUP BY statement_entry_id, deposit_claim_id;

CREATE INDEX ix_deposit_verification_statement_entry
    ON deposit_verification_attempts (statement_entry_id);

ALTER TABLE deposit_verification_attempts
    DROP INDEX uk_deposit_verification_statement;
