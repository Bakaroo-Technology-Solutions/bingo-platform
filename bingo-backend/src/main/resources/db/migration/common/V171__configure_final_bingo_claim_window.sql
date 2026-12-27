ALTER TABLE game_draw_policy_versions
    ADD COLUMN claim_window_seconds INT NOT NULL DEFAULT 30,
    ADD CONSTRAINT chk_game_draw_policy_claim_window
        CHECK (claim_window_seconds BETWEEN 1 AND 86400);
