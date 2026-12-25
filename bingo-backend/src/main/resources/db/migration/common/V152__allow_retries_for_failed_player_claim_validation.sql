-- Technical validation failures must remain retryable at the same draw snapshot.
-- Validated-claim duplication is guarded in the locked session transaction, while
-- failed attempts remain available as separate audit records.
ALTER TABLE bingo_win_claims
    ADD INDEX ix_bingo_win_claims_ticket_pattern_sequence
        (ticket_id, claimed_pattern, draw_sequence_snapshot);

ALTER TABLE bingo_win_claims
    DROP INDEX uk_bingo_win_claims_ticket_pattern_sequence;
