package com.bakaroo.bingo.backend.feature.auth.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.sql.ResultSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

class TransactionalStaffAuthorizationServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TransactionalStaffAuthorizationService service =
            new TransactionalStaffAuthorizationService(jdbc);

    @Test
    void returnsOnlyCurrentActiveStaffPermissionsAfterLockingActor() throws Exception {
        User user = mock(User.class);
        when(user.getId()).thenReturn(73L);
        when(user.getSecurityTokenVersion()).thenReturn(4L);
        stubActorRow("STAFF", "ACTIVE", 4L);
        when(jdbc.queryForList(anyString(), eq(String.class), eq(73L), eq(73L)))
                .thenReturn(List.of("NOTIFICATION_BROADCAST_MANAGE"));

        assertEquals(
                java.util.Set.of("NOTIFICATION_BROADCAST_MANAGE"),
                service.lockCurrentPermissions(new BingoUserPrincipal(user)));
    }

    @Test
    void rejectsPermissionsRevokedAfterAuthenticationBeforeLoadingRolePermissions() throws Exception {
        User user = mock(User.class);
        when(user.getId()).thenReturn(73L);
        when(user.getSecurityTokenVersion()).thenReturn(4L);
        stubActorRow("STAFF", "ACTIVE", 5L);

        assertThrows(AccessDeniedException.class,
                () -> service.requireCurrentPermission(new BingoUserPrincipal(user), "FINANCE_DEPOSIT_CONFIRM"));

        verify(jdbc, never()).queryForList(anyString(), eq(String.class), eq(73L), eq(73L));
    }

    private void stubActorRow(String identityType, String status, long tokenVersion) throws Exception {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Object>>any(), eq(73L)))
                .thenAnswer(invocation -> {
                    RowMapper<Object> mapper = invocation.getArgument(1);
                    ResultSet row = mock(ResultSet.class);
                    when(row.getString("identity_type")).thenReturn(identityType);
                    when(row.getString("status")).thenReturn(status);
                    when(row.getLong("security_token_version")).thenReturn(tokenVersion);
                    return List.of(mapper.mapRow(row, 0));
                });
    }
}
