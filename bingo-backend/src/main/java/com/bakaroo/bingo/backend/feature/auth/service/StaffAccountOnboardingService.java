package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class StaffAccountOnboardingService {
    private static final Logger log = LoggerFactory.getLogger(StaffAccountOnboardingService.class);
    private static final Duration ACTIVATION_TOKEN_LIFETIME = Duration.ofHours(24);

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final AdminAccountActivationTokenGenerator tokenGenerator;
    private final AdminAccountNotificationService notifications;
    private final String activationUrl;

    public StaffAccountOnboardingService(
            UserRepository users,
            JdbcTemplate jdbc,
            AdminAccountActivationTokenGenerator tokenGenerator,
            AdminAccountNotificationService notifications,
            @Value("${app.admin-account-email.activation-url:http://localhost:5173/activate-account}")
                    String activationUrl) {
        this.users = users;
        this.jdbc = jdbc;
        this.tokenGenerator = tokenGenerator;
        this.notifications = notifications;
        this.activationUrl = activationUrl;
    }

    public StaffOnboardingState state(User user) {
        return state(user, hasPendingApproval(user.getId()));
    }

    public StaffOnboardingState state(User user, boolean hasPendingApproval) {
        return switch (user.getStatus()) {
            case ACTIVE -> StaffOnboardingState.ACTIVE;
            case SUSPENDED -> StaffOnboardingState.SUSPENDED;
            case DISABLED -> StaffOnboardingState.DISABLED;
            case PENDING -> hasPendingApproval
                    ? StaffOnboardingState.AWAITING_INDEPENDENT_APPROVAL
                    : hasUsableRole(user)
                            ? StaffOnboardingState.READY_FOR_ACTIVATION
                            : StaffOnboardingState.PENDING_ROLE_ASSIGNMENT;
        };
    }

    public Set<Long> pendingApprovalTargets(Collection<Long> userIds) {
        if (userIds.isEmpty()) {
            return Set.of();
        }
        String placeholders = String.join(",", Collections.nCopies(userIds.size(), "?"));
        return Set.copyOf(jdbc.queryForList("""
                select distinct target_user_id
                from staff_role_access_requests
                where status = 'PENDING' and target_user_id in (%s)
                """.formatted(placeholders), Long.class, userIds.toArray()));
    }

    public void requireReadyForActivation(User user) {
        if (user.getStatus() != AccountStatus.PENDING || !user.isStaffIdentity()) {
            throw new ConflictException("ACCOUNT_NOT_PENDING_ACTIVATION",
                    "Only a pending staff account can be activated");
        }
        if (hasPendingApproval(user.getId())) {
            throw new ConflictException("STAFF_ROLE_APPROVAL_PENDING",
                    "An independent reviewer must finish the pending staff role approval before activation");
        }
        if (!hasUsableRole(user)) {
            throw new ConflictException("STAFF_INITIAL_ROLE_ASSIGNMENT_REQUIRED",
                    "An active staff role must be assigned before account activation");
        }
    }

    @Transactional
    public void issueActivationIfReady(User user) {
        if (user.getStatus() != AccountStatus.PENDING || !user.isStaffIdentity()
                || hasPendingApproval(user.getId()) || !hasUsableRole(user)) {
            return;
        }
        Instant now = Instant.now();
        if (user.getAccountActivationTokenHash() != null
                && !user.isAccountActivationExpired(now)
                && user.getActivationEmailStatus() != ActivationEmailStatus.NOT_SENT
                && user.getActivationEmailStatus() != ActivationEmailStatus.FAILED) {
            return;
        }
        issueActivation(user, now);
    }

    @Transactional
    public void resendActivation(User user) {
        requireReadyForActivation(user);
        issueActivation(user, Instant.now());
    }

    private void issueActivation(User user, Instant now) {
        String rawToken = tokenGenerator.generateToken();
        user.requireAccountActivation(tokenGenerator.hashToken(rawToken), now.plus(ACTIVATION_TOKEN_LIFETIME));
        user.setActivationEmailStatus(ActivationEmailStatus.SENDING);
        User saved = users.save(user);
        String activationLink = UriComponentsBuilder.fromUriString(activationUrl)
                .fragment("token=" + rawToken)
                .build()
                .toUriString();
        String activationTokenHash = saved.getAccountActivationTokenHash();
        afterCommit(() -> {
            try {
                notifications.sendActivationLink(saved, activationLink, activationTokenHash);
            } catch (RuntimeException exception) {
                log.atError()
                        .addKeyValue("operation", "admin_activation_email_enqueue")
                        .addKeyValue("outcome", "failed")
                        .addKeyValue("userId", saved.getId())
                        .addKeyValue("failureType", exception.getClass().getSimpleName())
                        .setCause(exception)
                        .log("Admin activation email could not be queued");
                users.updateActivationEmailStatus(saved.getId(), activationTokenHash,
                        ActivationEmailStatus.FAILED, Instant.now());
            }
        });
    }

    private boolean hasPendingApproval(Long userId) {
        return jdbc.queryForObject("""
                select count(*) from staff_role_access_requests
                where target_user_id = ? and status = 'PENDING'
                """, Long.class, userId) > 0;
    }

    private static boolean hasUsableRole(User user) {
        return !user.getEffectiveStaffPermissions().isEmpty();
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
