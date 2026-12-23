ALTER TABLE bingo_win_claims
    ADD COLUMN player_initiated BOOLEAN NOT NULL DEFAULT FALSE;
