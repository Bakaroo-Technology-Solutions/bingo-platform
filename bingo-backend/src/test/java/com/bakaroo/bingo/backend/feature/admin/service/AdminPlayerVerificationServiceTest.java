package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.admin.dto.PlayerVerificationUpdateRequest;
import com.bakaroo.bingo.backend.feature.admin.entity.PlayerVerificationReview;
import com.bakaroo.bingo.backend.feature.admin.repository.PlayerVerificationReviewRepository;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.PlayerVerificationReason;
import com.bakaroo.bingo.backend.feature.user.entity.PlayerVerificationStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.notification.service.PlayerNotificationWriter;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AdminPlayerVerificationServiceTest {

    @Mock
    UserRepository userRepository;

    @Mock
    PlayerVerificationReviewRepository reviewRepository;

    @Mock
    PlayerNotificationWriter notificationWriter;

    @Mock
    TransactionalStaffAuthorizationService staffAuthorization;

    private AdminPlayerVerificationService service;
    private User player;
    private User admin;

    @BeforeEach
    void setUp() {
        service = new AdminPlayerVerificationService(userRepository, reviewRepository, staffAuthorization);
        ReflectionTestUtils.setField(service, "notifications", notificationWriter);
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        player = User.create("251911000025", "Test Player", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), now);
        admin = User.create("251911000001", "Admin User", "hash", AccountStatus.ACTIVE,        UserIdentityType.STAFF,
        Set.of(), now);
        admin.replaceStaffRoles(Set.of(new StaffRole("SYSTEM_ADMIN", "System administrator", "Verification review",
                true, Set.of(StaffPermission.PLAYER_VERIFY), now)));
        ReflectionTestUtils.setField(player, "id", 25L);
        ReflectionTestUtils.setField(admin, "id", 1L);
    }

    @Test
    void recordsReviewAndUpdatesCurrentPlayerStatus() {
        player.setPlayerVerificationStatus(PlayerVerificationStatus.IN_REVIEW);
        player.setPlayerVerificationReason(PlayerVerificationReason.REVIEW_STARTED);
        when(userRepository.findByIdForUpdate(25L)).thenReturn(Optional.of(player));
        when(userRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(userRepository.save(player)).thenReturn(player);
        when(reviewRepository.save(any(PlayerVerificationReview.class))).thenAnswer(invocation -> {
            PlayerVerificationReview review = invocation.getArgument(0);
            ReflectionTestUtils.setField(review, "id", 7L);
            return review;
        });

        var response = service.recordPlayerVerification(
                25L,
                new BingoUserPrincipal(admin),
                new PlayerVerificationUpdateRequest(
                        PlayerVerificationStatus.VERIFIED,
                        PlayerVerificationReason.IDENTITY_AND_AGE_CONFIRMED));

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.playerId()).isEqualTo(25L);
        assertThat(response.reviewerUserId()).isEqualTo(1L);
        assertThat(player.getPlayerVerificationStatus()).isEqualTo(PlayerVerificationStatus.VERIFIED);
        assertThat(player.getPlayerVerificationReason())
                .isEqualTo(PlayerVerificationReason.IDENTITY_AND_AGE_CONFIRMED);
        assertThat(player.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(player.getPlayerVerificationReviewedBy()).isSameAs(admin);
        assertThat(player.getPlayerVerificationReviewedAt()).isNotNull();
        verify(userRepository).save(player);
        verify(reviewRepository).save(any(PlayerVerificationReview.class));
        verify(notificationWriter).send(any(), org.mockito.ArgumentMatchers.eq("ACCOUNT_VERIFIED"), any(),
                org.mockito.ArgumentMatchers.eq(25L), any(), any());
    }

    @Test
    void rejectsReasonThatDoesNotMatchTheStatus() {
        assertThatThrownBy(() -> service.recordPlayerVerification(
                25L,
                new BingoUserPrincipal(admin),
                new PlayerVerificationUpdateRequest(
                        PlayerVerificationStatus.VERIFIED,
                        PlayerVerificationReason.AGE_NOT_VERIFIED)))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("does not match");
    }

    @Test
    void reportUsesTheRequestedReviewTimeRangeAndPage() {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-08T00:00:00Z");
        var pageable = PageRequest.of(
                1, 25, Sort.by(Sort.Order.desc("reviewedAt"), Sort.Order.desc("id")));
        when(reviewRepository.searchReport(from, to, null, null, UserIdentityType.PLAYER, null, pageable))
                .thenReturn(Page.empty(pageable));

        assertThat(service.report(from, to, null, null, pageable)).isEmpty();

        verify(reviewRepository).searchReport(from, to, null, null, UserIdentityType.PLAYER, null, pageable);
    }

    @Test
    void rejectsNonPlayerAccounts() {
        when(userRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> service.recordPlayerVerification(
                1L,
                new BingoUserPrincipal(admin),
                new PlayerVerificationUpdateRequest(
                        PlayerVerificationStatus.IN_REVIEW,
                        PlayerVerificationReason.REVIEW_STARTED)))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Player account not found");
    }

    @Test
    void rejectsMigrationHoldEvenWhenLegacyPlayerRoleRemains() {
        User held = User.create("251911000027", "Held Account", "hash", AccountStatus.ACTIVE,
                UserIdentityType.MIGRATION_HOLD, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(held, "id", 27L);
        when(userRepository.findByIdForUpdate(27L)).thenReturn(Optional.of(held));

        assertThatThrownBy(() -> service.recordPlayerVerification(
                27L,
                new BingoUserPrincipal(admin),
                new PlayerVerificationUpdateRequest(
                        PlayerVerificationStatus.IN_REVIEW,
                        PlayerVerificationReason.REVIEW_STARTED)))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("Player account not found");
    }

    @Test
    void allowsActiveSupportReviewers() {
        User support = User.create("251911000002", "Support User", "hash", AccountStatus.ACTIVE,        UserIdentityType.STAFF,
        Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
        support.replaceStaffRoles(Set.of(new StaffRole("CUSTOMER_SUPPORT", "Customer support", "Verification review",
                true, Set.of(StaffPermission.PLAYER_VERIFY), Instant.parse("2026-01-01T00:00:00Z"))));
        ReflectionTestUtils.setField(support, "id", 2L);
        when(userRepository.findByIdForUpdate(25L)).thenReturn(Optional.of(player));
        when(userRepository.findById(2L)).thenReturn(Optional.of(support));
        when(userRepository.save(player)).thenReturn(player);
        when(reviewRepository.save(any(PlayerVerificationReview.class))).thenAnswer(invocation -> {
            PlayerVerificationReview review = invocation.getArgument(0);
            ReflectionTestUtils.setField(review, "id", 8L);
            return review;
        });

        var response = service.recordPlayerVerification(
                25L,
                new BingoUserPrincipal(support),
                new PlayerVerificationUpdateRequest(
                        PlayerVerificationStatus.IN_REVIEW,
                        PlayerVerificationReason.REVIEW_STARTED));

        assertThat(response.reviewerUserId()).isEqualTo(2L);
        assertThat(player.getPlayerVerificationReviewedBy()).isSameAs(support);
    }
}
