ALTER TABLE bingo_sessions
    ADD COLUMN automatic_claim_last_evaluated_draw_sequence INT NOT NULL DEFAULT 0,
    ADD COLUMN automatic_claim_last_evaluated_ticket_count BIGINT NOT NULL DEFAULT -1;
