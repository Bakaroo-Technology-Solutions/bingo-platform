UPDATE users u
SET u.status = 'DISABLED',
    u.updated_at = CURRENT_TIMESTAMP(6)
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

DELETE FROM user_roles
WHERE role = 'AGENT';
