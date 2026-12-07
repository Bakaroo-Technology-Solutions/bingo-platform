CREATE TABLE signup_reward_device_registrations (
    device_fingerprint VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    first_player_id BIGINT NULL,
    registered_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_signup_reward_device_first_player
        FOREIGN KEY (first_player_id) REFERENCES users(id) ON DELETE SET NULL,
    INDEX idx_signup_reward_device_first_player (first_player_id)
);
