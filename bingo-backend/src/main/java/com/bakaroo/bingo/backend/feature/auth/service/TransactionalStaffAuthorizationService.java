package com.bakaroo.bingo.backend.feature.auth.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionalStaffAuthorizationService {
    private final JdbcTemplate jdbc;

    public TransactionalStaffAuthorizationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Set<String> lockCurrentPermissions(BingoUserPrincipal principal) {
        if (principal == null || principal.getUser() == null || principal.getUser().getId() == null) {
            throw new AccessDeniedException("An authenticated staff account is required");
        }

        Long userId = principal.getUser().getId();
        var actors = jdbc.query("""
                select identity_type, status, security_token_version
                from users
                where id = ?
                for update
                """, (rs, row) -> mapActorState(rs), userId);
        if (actors.isEmpty()) {
            throw new AccessDeniedException("The authenticated staff account is no longer available");
        }
        ActorState actor = actors.getFirst();
        if (!"STAFF".equals(actor.identityType())
                || !"ACTIVE".equals(actor.status())
                || actor.securityTokenVersion() != principal.getUser().getSecurityTokenVersion()) {
            throw new AccessDeniedException("The authenticated staff account is no longer authorized");
        }

        return Set.copyOf(jdbc.queryForList("""
                select permission_key
                from (
                    select permission.permission_key
                    from user_staff_roles assignment
                    join staff_roles role on role.role_key = assignment.role_key
                    join staff_role_permissions permission on permission.role_key = role.role_key
                    where assignment.user_id = ? and role.active = true
                    union
                    select direct_grant.permission_key
                    from user_staff_permission_grants direct_grant
                    where direct_grant.user_id = ?
                ) effective_permissions
                """, String.class, userId, userId));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireCurrentPermission(BingoUserPrincipal principal, String permission) {
        if (!lockCurrentPermissions(principal).contains(permission)) {
            throw new AccessDeniedException("Current staff permission is required: " + permission);
        }
    }

    private static ActorState mapActorState(ResultSet resultSet) throws SQLException {
        return new ActorState(resultSet.getString("identity_type"), resultSet.getString("status"),
                resultSet.getLong("security_token_version"));
    }

    private record ActorState(String identityType, String status, long securityTokenVersion) { }
}
