package com.bakaroo.bingo.backend.feature.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

class StaffAccountOnboardingServiceTest {
    private UserRepository users;
    private JdbcTemplate jdbc;
    private AdminAccountActivationTokenGenerator tokenGenerator;
    private AdminAccountNotificationService notifications;
    private StaffAccountOnboardingService service;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        jdbc = mock(JdbcTemplate.class);
        tokenGenerator = new AdminAccountActivationTokenGenerator();
        notifications = mock(AdminAccountNotificationService.class);
        service = new StaffAccountOnboardingService(
                users, jdbc, tokenGenerator, notifications, "https://admin.example.com/activate-account");
    }

    @Test
    void activationIsIssuedOnlyAfterInitialRoleApprovalCompletes() {
        User target = pendingUser();
        target.replaceStaffRoles(Set.of(role("CUSTOMER_SUPPORT", StaffPermission.SUPPORT_TICKET_VIEW)));
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(41L))).thenReturn(1L, 1L, 0L);
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.state(target)).isEqualTo(StaffOnboardingState.AWAITING_INDEPENDENT_APPROVAL);
        service.issueActivationIfReady(target);
        assertThat(target.getAccountActivationTokenHash()).isNull();
        verify(notifications, never()).sendActivationLink(any(), anyString(), anyString());

        service.issueActivationIfReady(target);

        assertThat(target.getAccountActivationTokenHash()).matches("[a-f0-9]{64}");
        assertThat(target.getAccountActivationExpiresAt()).isAfter(Instant.now());
        verify(users).save(target);
        verify(notifications).sendActivationLink(eq(target), anyString(), eq(target.getAccountActivationTokenHash()));
    }

    @Test
    void rolelessPendingStaffCannotActivate() {
        User target = pendingUser();
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(41L))).thenReturn(0L);

        assertThat(service.state(target)).isEqualTo(StaffOnboardingState.PENDING_ROLE_ASSIGNMENT);
        assertThatThrownBy(() -> service.requireReadyForActivation(target))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("active staff role");
    }

    @Test
    void activationQueueFailureMarksOnlyTheCurrentInvitationAsFailed() {
        User target = pendingUser();
        target.replaceStaffRoles(Set.of(role("CUSTOMER_SUPPORT", StaffPermission.SUPPORT_TICKET_VIEW)));
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(41L))).thenReturn(0L);
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new TaskRejectedException("Activation mail queue is full"))
                .when(notifications).sendActivationLink(any(), anyString(), anyString());

        service.issueActivationIfReady(target);

        verify(users).updateActivationEmailStatus(
                eq(41L),
                eq(target.getAccountActivationTokenHash()),
                eq(ActivationEmailStatus.FAILED),
                any(Instant.class));
    }

    private static User pendingUser() {
        User user = User.create(null, "New staff", "hash", AccountStatus.PENDING,
                UserIdentityType.STAFF, Set.of(), Instant.now());
        ReflectionTestUtils.setField(user, "id", 41L);
        user.setEmail("new-staff@example.com");
        return user;
    }

    private static StaffRole role(String key, StaffPermission permission) {
        return new StaffRole(key, key, "Test staff role", false, Set.of(permission), Instant.now());
    }
}
