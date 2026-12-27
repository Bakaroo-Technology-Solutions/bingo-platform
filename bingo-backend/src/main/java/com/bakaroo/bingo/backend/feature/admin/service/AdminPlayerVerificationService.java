package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.reporting.StableReportPageable;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.admin.dto.PlayerVerificationQueueItemResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.PlayerVerificationReviewResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.PlayerVerificationUpdateRequest;
import com.bakaroo.bingo.backend.feature.admin.entity.PlayerVerificationReview;
import com.bakaroo.bingo.backend.feature.admin.repository.PlayerVerificationReviewRepository;
import com.bakaroo.bingo.backend.feature.user.entity.PlayerVerificationReason;
import com.bakaroo.bingo.backend.feature.user.entity.PlayerVerificationStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.service.PlayerNotificationWriter;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class AdminPlayerVerificationService {

    private final UserRepository userRepository;
    private final PlayerVerificationReviewRepository reviewRepository;
    private final TransactionalStaffAuthorizationService staffAuthorization;
    private PlayerNotificationWriter notifications;

    @Autowired
    void setNotifications(PlayerNotificationWriter notifications) { this.notifications = notifications; }

    public AdminPlayerVerificationService(
            UserRepository userRepository,
            PlayerVerificationReviewRepository reviewRepository,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.userRepository = userRepository;
        this.reviewRepository = reviewRepository;
        this.staffAuthorization = staffAuthorization;
    }

    @Transactional(readOnly = true)
    public Page<PlayerVerificationQueueItemResponse> queue(
            PlayerVerificationStatus status,
            String search,
            Pageable pageable) {
        String normalizedSearch = search == null || search.isBlank()
                ? null
                : search.trim().toLowerCase(Locale.ROOT);
        return userRepository.findPlayerVerificationQueue(
                        UserIdentityType.PLAYER,
                        status,
                        normalizedSearch,
                        pageable)
                .map(this::queueItem);
    }

    @Transactional(readOnly = true)
    public List<PlayerVerificationReviewResponse> history(Long playerId) {
        requirePlayer(playerId);
        return reviewRepository.findByPlayer_IdOrderByReviewedAtDescIdDesc(playerId)
                .stream()
                .map(PlayerVerificationReviewResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<PlayerVerificationReviewResponse> report(
            Instant from, Instant to, String query, PlayerVerificationStatus status, Pageable pageable) {
        String normalizedQuery = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
        Long numericQuery = null;
        if (normalizedQuery != null) {
            try {
                numericQuery = Long.valueOf(normalizedQuery);
            } catch (NumberFormatException ignored) {
                numericQuery = null;
            }
        }
        return reviewRepository
                .searchReport(from, to, normalizedQuery, numericQuery, UserIdentityType.PLAYER, status,
                        StableReportPageable.withDefault(pageable, "reviewedAt"))
                .map(PlayerVerificationReviewResponse::from);
    }

    @Transactional
    public PlayerVerificationReviewResponse recordPlayerVerification(
            Long playerId,
            BingoUserPrincipal principal,
            PlayerVerificationUpdateRequest request) {
        staffAuthorization.requireCurrentPermission(principal, StaffPermission.PLAYER_VERIFY.name());
        validateReason(request.status(), request.reason());
        User player = userRepository.findByIdForUpdate(playerId)
                .filter(User::isPlayerIdentity)
                .orElseThrow(() -> new NotFoundException("PLAYER_NOT_FOUND", "Player account not found"));
        User reviewer = userRepository.findById(principal.getUser().getId())
                .filter(user -> user.isActive() && user.hasStaffPermission(StaffPermission.PLAYER_VERIFY))
                .orElseThrow(() -> new NotFoundException("ADMIN_REVIEWER_NOT_FOUND",
                        "An active admin or support reviewer is required"));

        PlayerVerificationStatus currentStatus = player.getPlayerVerificationStatus();
        if (!allowedNextStatuses(currentStatus).contains(request.status())) {
            throw new ConflictException(
                    "INVALID_VERIFICATION_TRANSITION",
                    "This verification review step is no longer available. Refresh the queue and try again.");
        }

        Instant reviewedAt = Instant.now();
        player.setPlayerVerificationStatus(request.status());
        player.setPlayerVerificationReason(request.reason());
        player.setPlayerVerificationReviewedBy(reviewer);
        player.setPlayerVerificationReviewedAt(reviewedAt);
        userRepository.save(player);

        PlayerVerificationReview review = reviewRepository.save(PlayerVerificationReview.create(
                player,
                reviewer,
                request.status(),
                request.reason(),
                reviewedAt));
        String eventType = switch (request.status()) {
            case IN_REVIEW -> "ACCOUNT_VERIFICATION_IN_PROGRESS";
            case VERIFIED -> "ACCOUNT_VERIFIED";
            case NEEDS_INFORMATION -> "ACCOUNT_VERIFICATION_NEEDS_INFORMATION";
            case REJECTED -> "ACCOUNT_VERIFICATION_REJECTED";
            case NOT_REVIEWED -> null;
        };
        if (notifications != null && eventType != null) {
            var variables = request.status() == PlayerVerificationStatus.NEEDS_INFORMATION
                    || request.status() == PlayerVerificationStatus.REJECTED
                    ? java.util.Map.<String, Object>of("rejectionReason", publicReason(request.reason()))
                    : java.util.Map.<String, Object>of();
            notifications.send("player:" + playerId + ":verification:" + currentStatus + ":" + request.status()
                    + ":" + reviewedAt.toEpochMilli(), eventType, NotificationCategory.ACCOUNT, playerId,
                    "/profile/verification", variables);
        }
        return PlayerVerificationReviewResponse.from(review);
    }

    private String publicReason(PlayerVerificationReason reason) {
        return switch (reason) {
            case INFORMATION_REQUIRED -> "INFORMATION_REQUIRED";
            case IDENTITY_MISMATCH -> "IDENTITY_MISMATCH";
            case AGE_NOT_VERIFIED -> "AGE_NOT_VERIFIED";
            default -> "INVALID_DETAILS";
        };
    }

    private User requirePlayer(Long playerId) {
        return userRepository.findById(playerId)
                .filter(User::isPlayerIdentity)
                .orElseThrow(() -> new NotFoundException("PLAYER_NOT_FOUND", "Player account not found"));
    }

    private PlayerVerificationQueueItemResponse queueItem(User player) {
        return new PlayerVerificationQueueItemResponse(
                player.getId(),
                player.getDisplayName(),
                player.getNormalizedPhone(),
                player.getStatus(),
                player.getPlayerVerificationStatus(),
                player.getPlayerVerificationReason(),
                player.getPlayerVerificationReviewedBy() == null
                        ? null
                        : player.getPlayerVerificationReviewedBy().getId(),
                player.getPlayerVerificationReviewedAt(),
                player.getCreatedAt());
    }

    private void validateReason(PlayerVerificationStatus status, PlayerVerificationReason reason) {
        boolean valid = switch (status) {
            case NOT_REVIEWED -> false;
            case IN_REVIEW -> reason == PlayerVerificationReason.REVIEW_STARTED;
            case VERIFIED -> reason == PlayerVerificationReason.IDENTITY_AND_AGE_CONFIRMED;
            case NEEDS_INFORMATION -> reason == PlayerVerificationReason.INFORMATION_REQUIRED;
            case REJECTED -> reason == PlayerVerificationReason.IDENTITY_MISMATCH
                    || reason == PlayerVerificationReason.AGE_NOT_VERIFIED
                    || reason == PlayerVerificationReason.OTHER;
        };
        if (!valid) {
            throw new BadRequestException(
                    "INVALID_VERIFICATION_REASON",
                    "The selected reason does not match the verification status");
        }
    }

    private Set<PlayerVerificationStatus> allowedNextStatuses(PlayerVerificationStatus currentStatus) {
        return switch (currentStatus) {
            case NOT_REVIEWED -> Set.of(PlayerVerificationStatus.IN_REVIEW);
            case IN_REVIEW -> Set.of(
                    PlayerVerificationStatus.VERIFIED,
                    PlayerVerificationStatus.NEEDS_INFORMATION,
                    PlayerVerificationStatus.REJECTED);
            case NEEDS_INFORMATION -> Set.of(PlayerVerificationStatus.IN_REVIEW);
            case VERIFIED, REJECTED -> Set.of();
        };
    }
}
