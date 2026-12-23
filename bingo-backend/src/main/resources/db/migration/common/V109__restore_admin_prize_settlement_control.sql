CREATE TABLE prize_settlement_control (
    id TINYINT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0,
    updated_by_user_id BIGINT NULL,
    updated_at TIMESTAMP(6) NOT NULL,
    update_reason VARCHAR(500) NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_prize_settlement_control_user FOREIGN KEY (updated_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_prize_settlement_control_singleton CHECK (id = 1)
) ENGINE=InnoDB;

INSERT INTO prize_settlement_control (id, enabled, version, updated_at, update_reason)
VALUES (1, FALSE, 0, CURRENT_TIMESTAMP(6), 'Restored fail-closed Admin settlement control');
