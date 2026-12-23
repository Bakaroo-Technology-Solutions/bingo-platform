CREATE TABLE scheduled_session_start_policy (
    id TINYINT NOT NULL PRIMARY KEY,
    grace_period_minutes INT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    reason VARCHAR(500) NOT NULL,
    changed_by_user_id BIGINT NULL,
    changed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_scheduled_session_start_policy_grace
        CHECK (grace_period_minutes BETWEEN 1 AND 1440),
    CONSTRAINT fk_scheduled_session_start_policy_actor
        FOREIGN KEY (changed_by_user_id) REFERENCES users(id)
);

INSERT INTO scheduled_session_start_policy
    (id, grace_period_minutes, version, reason, changed_at)
VALUES
    (1, 15, 0, 'Initial 15-minute scheduled start grace period', CURRENT_TIMESTAMP(6));

CREATE INDEX idx_bingo_sessions_state_start_id
    ON bingo_sessions (state, scheduled_start_at, id);
