CREATE TABLE prize_settlement_policy (
    id tinyint NOT NULL PRIMARY KEY,
    enabled boolean NOT NULL DEFAULT false,
    version bigint NOT NULL DEFAULT 0,
    reason varchar(500) NOT NULL,
    changed_by_user_id bigint NULL,
    changed_at datetime(6) NOT NULL,
    resume_request_id char(36) NULL,
    resume_requested_by_user_id bigint NULL,
    resume_reason varchar(500) NULL,
    resume_requested_at datetime(6) NULL,
    CONSTRAINT chk_prize_settlement_policy_singleton CHECK (id = 1),
    CONSTRAINT fk_prize_settlement_policy_actor FOREIGN KEY (changed_by_user_id) REFERENCES users(id),
    CONSTRAINT fk_prize_settlement_resume_actor FOREIGN KEY (resume_requested_by_user_id) REFERENCES users(id)
);

-- Unknown deployment state is fail closed. Operators explicitly initialize this
-- row after verifying the existing environment-level gate and business decision.
INSERT INTO prize_settlement_policy (id, enabled, version, reason, changed_at)
VALUES (1, false, 0, 'Initial migration state: paused pending environment verification', CURRENT_TIMESTAMP(6));
