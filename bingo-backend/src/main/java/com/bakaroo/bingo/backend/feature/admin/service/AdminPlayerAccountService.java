package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.admin.dto.PlayerStatusResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.PlayerStatusUpdateRequest;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.service.PlayerNotificationWriter;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationDeviceTokenService;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class AdminPlayerAccountService {

    private final UserRepository userRepository;
    private PlayerNotificationWriter notifications;
    private NotificationDeviceTokenService deviceTokens;

    @Autowired
    void setNotifications(PlayerNotificationWriter notifications) { this.notifications = notifications; }

    @Autowired
    void setDeviceTokens(NotificationDeviceTokenService deviceTokens) { this.deviceTokens = deviceTokens; }

    public AdminPlayerAccountService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional
    public PlayerStatusResponse updatePlayerStatus(Long playerId, PlayerStatusUpdateRequest request) {
        User player = userRepository.findById(playerId)
                .filter(user -> user.getRoles().equals(Set.of(UserRole.PLAYER)))
                .orElseThrow(() -> new NotFoundException("PLAYER_NOT_FOUND", "Player account not found"));
        var previous = player.getStatus();
        if (previous == request.status()) return new PlayerStatusResponse(player.getId(), previous, player.getUpdatedAt());
        player.setStatus(request.status());
        if (request.status() != com.bakaroo.bingo.backend.feature.user.entity.AccountStatus.ACTIVE
                && deviceTokens != null) {
            deviceTokens.disassociateSession(player.getId(), player.getActivePlayerSessionId());
        }
        User saved = userRepository.save(player);
        String type = switch (request.status()) {
            case ACTIVE -> previous == com.bakaroo.bingo.backend.feature.user.entity.AccountStatus.PENDING
                    ? "ACCOUNT_ACTIVATED" : "ACCOUNT_REACTIVATED";
            case SUSPENDED -> "ACCOUNT_SUSPENDED";
            case DISABLED -> "ACCOUNT_DISABLED";
            case PENDING -> null;
        };
        if (notifications != null && type != null) notifications.send("player:" + playerId + ":account-status:" + previous + ":" + request.status() + ":" + saved.getUpdatedAt(),
                type, NotificationCategory.ACCOUNT, playerId, "/profile", java.util.Map.of());
        return new PlayerStatusResponse(saved.getId(), saved.getStatus(), saved.getUpdatedAt());
    }
}
