CREATE TABLE private_game_policy_items (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    winner_payout_percentage DECIMAL(5, 2) NOT NULL,
    minimum_platform_fee DECIMAL(19, 2) NOT NULL,
    status VARCHAR(16) NOT NULL,
    active_policy_guard TINYINT GENERATED ALWAYS AS (
        CASE WHEN status = 'ACTIVE' THEN 1 ELSE NULL END
    ) STORED,
    version BIGINT NOT NULL DEFAULT 0,
    reason VARCHAR(500) NOT NULL,
    created_by_user_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    status_changed_by_user_id BIGINT NULL,
    status_changed_at TIMESTAMP(6) NOT NULL,
    activated_at TIMESTAMP(6) NULL,
    CONSTRAINT ck_private_game_policy_items_payout
        CHECK (winner_payout_percentage > 0.00 AND winner_payout_percentage <= 100.00),
    CONSTRAINT ck_private_game_policy_items_fee
        CHECK (minimum_platform_fee >= 0.00),
    CONSTRAINT ck_private_game_policy_items_status
        CHECK (status IN ('DRAFT', 'ACTIVE', 'INACTIVE')),
    CONSTRAINT fk_private_game_policy_items_creator
        FOREIGN KEY (created_by_user_id) REFERENCES users(id),
    CONSTRAINT fk_private_game_policy_items_status_actor
        FOREIGN KEY (status_changed_by_user_id) REFERENCES users(id),
    CONSTRAINT uk_private_game_policy_items_active
        UNIQUE (active_policy_guard)
) ENGINE=InnoDB;

CREATE INDEX idx_private_game_policy_items_history
    ON private_game_policy_items (created_at DESC, id DESC);

INSERT INTO private_game_policy_items (
    winner_payout_percentage,
    minimum_platform_fee,
    status,
    version,
    reason,
    created_by_user_id,
    created_at,
    status_changed_by_user_id,
    status_changed_at,
    activated_at
)
SELECT
    CAST(JSON_UNQUOTE(JSON_EXTRACT(a.metadata_json, '$.newWinnerPayoutPercentage')) AS DECIMAL(5, 2)),
    CAST(JSON_UNQUOTE(JSON_EXTRACT(a.metadata_json, '$.newMinimumPlatformFee')) AS DECIMAL(19, 2)),
    'INACTIVE',
    CAST(JSON_UNQUOTE(JSON_EXTRACT(a.metadata_json, '$.newVersion')) AS UNSIGNED),
    COALESCE(a.reason, 'Previous private-game policy'),
    a.actor_user_id,
    a.created_at,
    a.actor_user_id,
    a.created_at,
    a.created_at
FROM audit_log_entries a
JOIN private_game_policy current_policy ON current_policy.id = 1
WHERE a.action = 'UPDATE_PRIVATE_GAME_POLICY'
  AND a.target_type = 'PRIVATE_GAME_POLICY'
  AND a.target_id = 1
  AND JSON_EXTRACT(a.metadata_json, '$.newWinnerPayoutPercentage') IS NOT NULL
  AND JSON_EXTRACT(a.metadata_json, '$.newMinimumPlatformFee') IS NOT NULL
  AND JSON_EXTRACT(a.metadata_json, '$.newVersion') IS NOT NULL
  AND CAST(JSON_UNQUOTE(JSON_EXTRACT(a.metadata_json, '$.newVersion')) AS UNSIGNED)
      < current_policy.version;

INSERT INTO private_game_policy_items (
    winner_payout_percentage,
    minimum_platform_fee,
    status,
    version,
    reason,
    created_by_user_id,
    created_at,
    status_changed_by_user_id,
    status_changed_at,
    activated_at
)
SELECT
    winner_payout_percentage,
    minimum_platform_fee,
    'ACTIVE',
    version,
    reason,
    changed_by_user_id,
    changed_at,
    changed_by_user_id,
    changed_at,
    changed_at
FROM private_game_policy
WHERE id = 1;
