package com.bakaroo.bingo.backend.feature.admin.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.admin.dto.PlayerStatusUpdateRequest;
import com.bakaroo.bingo.backend.feature.notification.service.PlayerNotificationWriter;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationDeviceTokenService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AdminPlayerAccountNotificationTest {
    @Mock UserRepository users;
    @Mock PlayerNotificationWriter notifications;
    @Mock NotificationDeviceTokenService deviceTokens;

    private AdminPlayerAccountService service;
    private User player;

    @BeforeEach
    void setUp() {
        service = new AdminPlayerAccountService(users);
        ReflectionTestUtils.setField(service, "notifications", notifications);
        ReflectionTestUtils.setField(service, "deviceTokens", deviceTokens);
        player = User.create("251911000025", "Player", "hash", AccountStatus.SUSPENDED, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(player, "id", 25L);
        org.mockito.Mockito.lenient().when(users.findByIdForUpdate(25L)).thenReturn(Optional.of(player));
        org.mockito.Mockito.lenient().when(users.save(player)).thenReturn(player);
    }

    @Test
    void suspendingAnAccountDisassociatesTheActiveSessionDevice() {
        player.setStatus(AccountStatus.ACTIVE);
        player.startPlayerSession("player-session-25", Instant.parse("2026-01-01T01:00:00Z"));

        service.updatePlayerStatus(25L, new PlayerStatusUpdateRequest(AccountStatus.SUSPENDED, "review"));

        verify(deviceTokens).disassociateSession(25L, "player-session-25");
    }

    @Test
    void emitsOnlyForAnActualAccountStatusTransition() {
        service.updatePlayerStatus(25L, new PlayerStatusUpdateRequest(AccountStatus.ACTIVE, "review complete"));
        verify(notifications).send(any(), eq("ACCOUNT_REACTIVATED"), any(), eq(25L), eq("/profile"), any());

        service.updatePlayerStatus(25L, new PlayerStatusUpdateRequest(AccountStatus.ACTIVE, "retry"));
        verify(notifications, org.mockito.Mockito.times(1)).send(any(), eq("ACCOUNT_REACTIVATED"), any(),
                eq(25L), eq("/profile"), any());
        verify(notifications, never()).send(any(), eq("ACCOUNT_SUSPENDED"), any(), any(), any(), any());
    }

    @Test
    void statusManagementCannotTargetAStaffIdentityWithLegacyPlayerRole() {
        User staff = User.create("251911000026", "Staff", "hash", AccountStatus.ACTIVE,
                UserIdentityType.PLAYER, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(staff, "identityType", UserIdentityType.STAFF);
        ReflectionTestUtils.setField(staff, "id", 26L);
        when(users.findByIdForUpdate(26L)).thenReturn(Optional.of(staff));

        org.junit.jupiter.api.Assertions.assertThrows(NotFoundException.class, () -> service.updatePlayerStatus(
                26L, new PlayerStatusUpdateRequest(AccountStatus.SUSPENDED, "review")));

        org.assertj.core.api.Assertions.assertThat(staff.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        verify(users, never()).save(any(User.class));
        org.mockito.Mockito.verifyNoInteractions(deviceTokens, notifications);
    }
}
