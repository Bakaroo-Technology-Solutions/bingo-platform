ALTER TABLE bingo_rooms
    ADD COLUMN prize_percentage DECIMAL(5, 2) NOT NULL DEFAULT 0.00;

ALTER TABLE bingo_sessions
    ADD COLUMN prize_percentage_snapshot DECIMAL(5, 2) NOT NULL DEFAULT 0.00;
