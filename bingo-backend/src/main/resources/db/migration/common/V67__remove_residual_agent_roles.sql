CREATE TEMPORARY TABLE v67_agent_only_users (
    user_id BIGINT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

INSERT INTO v67_agent_only_users (user_id)
SELECT u.id
FROM users u
WHERE EXISTS (
    SELECT 1
    FROM user_roles agent_role
    WHERE agent_role.user_id = u.id
      AND agent_role.role = 'AGENT'
)
AND NOT EXISTS (
    SELECT 1
    FROM user_roles supported_role
    WHERE supported_role.user_id = u.id
      AND supported_role.role IN ('ADMIN', 'PLAYER', 'SUPPORT')
);

UPDATE users u
JOIN v67_agent_only_users agent_only ON agent_only.user_id = u.id
SET u.status = 'DISABLED',
    u.updated_at = CURRENT_TIMESTAMP(6);

DROP TEMPORARY TABLE v67_agent_only_users;

DELETE FROM user_roles
WHERE role = 'AGENT';
