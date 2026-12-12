ALTER TABLE private_games
    ADD COLUMN access_mode VARCHAR(24) NOT NULL DEFAULT 'INVITE_CODE',
    ADD COLUMN start_mode VARCHAR(24) NOT NULL DEFAULT 'SCHEDULED',
    ADD CONSTRAINT ck_private_games_access_mode
        CHECK (access_mode IN ('INVITE_CODE', 'SELECTED_PLAYERS')),
    ADD CONSTRAINT ck_private_games_start_mode
        CHECK (start_mode IN ('MANUAL', 'SCHEDULED'));

ALTER TABLE bingo_sessions
    ADD COLUMN minimum_platform_fee_snapshot DECIMAL(19, 2) NULL,
    ADD COLUMN host_manual_start BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE private_game_invited_players (
    room_id BIGINT NOT NULL,
    player_id BIGINT NOT NULL,
    invited_at TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (room_id, player_id),
    CONSTRAINT fk_private_game_invited_room
        FOREIGN KEY (room_id) REFERENCES private_games(room_id),
    CONSTRAINT fk_private_game_invited_player
        FOREIGN KEY (player_id) REFERENCES users(id)
);

CREATE INDEX idx_private_game_invited_player
    ON private_game_invited_players (player_id, room_id);

CREATE TABLE private_game_policy (
    id TINYINT NOT NULL PRIMARY KEY,
    winner_payout_percentage DECIMAL(5, 2) NOT NULL,
    minimum_platform_fee DECIMAL(19, 2) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    reason VARCHAR(500) NOT NULL,
    changed_by_user_id BIGINT NULL,
    changed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_private_game_policy_percentage
        CHECK (winner_payout_percentage > 0.00 AND winner_payout_percentage <= 100.00),
    CONSTRAINT ck_private_game_policy_fee
        CHECK (minimum_platform_fee >= 0.00),
    CONSTRAINT fk_private_game_policy_actor
        FOREIGN KEY (changed_by_user_id) REFERENCES users(id)
);

INSERT INTO private_game_policy
    (id, winner_payout_percentage, minimum_platform_fee, version, reason, changed_at)
VALUES
    (1, 80.00, 5.00, 0, 'Initial private-game payout policy', CURRENT_TIMESTAMP(6));
