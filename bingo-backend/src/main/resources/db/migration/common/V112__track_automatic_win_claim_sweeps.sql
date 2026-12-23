ALTER TABLE bingo_sessions
    ADD COLUMN automatic_claim_sweep_completed_at TIMESTAMP(6) NULL;

UPDATE bingo_sessions
SET automatic_claim_sweep_completed_at = UTC_TIMESTAMP(6)
WHERE state = 'CLOSED';
