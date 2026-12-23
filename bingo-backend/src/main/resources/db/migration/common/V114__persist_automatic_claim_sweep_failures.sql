CREATE TABLE bingo_automatic_claim_sweep_failures (
    session_id BIGINT NOT NULL PRIMARY KEY,
    consecutive_failures INT NOT NULL DEFAULT 1,
    first_failed_at TIMESTAMP(6) NOT NULL,
    last_failed_at TIMESTAMP(6) NOT NULL,
    last_draw_sequence INT NULL,
    eligible_claims_awaiting_creation BIGINT NULL,
    error_code VARCHAR(64) NOT NULL,
    error_description VARCHAR(255) NOT NULL,
    last_duration_millis BIGINT NOT NULL,
    resolved_at TIMESTAMP(6) NULL,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_automatic_claim_sweep_failure_session
        FOREIGN KEY (session_id) REFERENCES bingo_sessions (id),
    INDEX idx_automatic_claim_sweep_open_age (resolved_at, first_failed_at),
    INDEX idx_automatic_claim_sweep_persistent (resolved_at, consecutive_failures, last_failed_at)
);
