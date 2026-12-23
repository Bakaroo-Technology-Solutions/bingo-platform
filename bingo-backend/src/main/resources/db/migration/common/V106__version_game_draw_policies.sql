CREATE TABLE game_draw_policy_control (
    id TINYINT NOT NULL PRIMARY KEY,
    next_version BIGINT NOT NULL
);

INSERT INTO game_draw_policy_control (id, next_version) VALUES (1, 2);

CREATE TABLE game_draw_policy_versions (
    policy_version BIGINT NOT NULL PRIMARY KEY,
    standard_interval_seconds INT NOT NULL,
    periodic_pause_enabled BOOLEAN NOT NULL,
    calls_between_pauses INT NOT NULL,
    periodic_pause_interval_seconds INT NOT NULL,
    effective_at DATETIME(6) NOT NULL,
    status VARCHAR(16) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    created_by_user_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    activated_by_user_id BIGINT NULL,
    activated_at DATETIME(6) NULL,
    status_changed_by_user_id BIGINT NULL,
    status_changed_at DATETIME(6) NOT NULL,
    active_policy_guard TINYINT GENERATED ALWAYS AS (
        CASE WHEN status = 'ACTIVE' THEN 1 ELSE NULL END
    ) STORED,
    scheduled_policy_guard TINYINT GENERATED ALWAYS AS (
        CASE WHEN status = 'SCHEDULED' THEN 1 ELSE NULL END
    ) STORED,
    CONSTRAINT fk_game_draw_policy_created_by FOREIGN KEY (created_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_game_draw_policy_activated_by FOREIGN KEY (activated_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_game_draw_policy_status_changed_by FOREIGN KEY (status_changed_by_user_id) REFERENCES users (id),
    CONSTRAINT chk_game_draw_policy_status CHECK (status IN ('DRAFT', 'SCHEDULED', 'ACTIVE', 'INACTIVE')),
    CONSTRAINT chk_game_draw_policy_standard_interval CHECK (standard_interval_seconds >= 1),
    CONSTRAINT chk_game_draw_policy_pause_count CHECK (calls_between_pauses BETWEEN 1 AND 75),
    CONSTRAINT chk_game_draw_policy_pause_interval CHECK (periodic_pause_interval_seconds >= 1),
    UNIQUE KEY uk_game_draw_policy_single_active (active_policy_guard),
    UNIQUE KEY uk_game_draw_policy_single_scheduled (scheduled_policy_guard)
);

INSERT INTO game_draw_policy_versions (
    policy_version,
    standard_interval_seconds,
    periodic_pause_enabled,
    calls_between_pauses,
    periodic_pause_interval_seconds,
    effective_at,
    status,
    reason,
    created_at,
    activated_at,
    status_changed_at
) VALUES (
    1,
    10,
    TRUE,
    10,
    20,
    '1970-01-01 00:00:00.000000',
    'ACTIVE',
    'Migration default preserving the legacy 10-second draw interval and 20-second pause after every 10 calls.',
    CURRENT_TIMESTAMP(6),
    CURRENT_TIMESTAMP(6),
    CURRENT_TIMESTAMP(6)
);

ALTER TABLE bingo_sessions
    ADD COLUMN draw_policy_version BIGINT NOT NULL DEFAULT 1,
    ADD COLUMN draw_interval_seconds INT NOT NULL DEFAULT 10,
    ADD COLUMN periodic_pause_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN calls_between_pauses INT NOT NULL DEFAULT 10,
    ADD COLUMN periodic_pause_interval_seconds INT NOT NULL DEFAULT 20,
    ADD CONSTRAINT fk_bingo_sessions_draw_policy_version
        FOREIGN KEY (draw_policy_version) REFERENCES game_draw_policy_versions (policy_version);
