package com.bakaroo.bingo.backend.feature.notification.controller;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationDeviceRegistrationRequest;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationDeviceTokenService;
import jakarta.validation.Valid;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/me/notifications/devices")
@PreAuthorize("hasRole('PLAYER')")
public class PlayerNotificationDeviceController {
    private final NotificationDeviceTokenService tokens;

    public PlayerNotificationDeviceController(NotificationDeviceTokenService tokens) { this.tokens = tokens; }

    @PostMapping
    public void register(@AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody NotificationDeviceRegistrationRequest request) {
        var user = principal.getUser();
        String sessionId = user.getActivePlayerSessionId();
        if (sessionId == null || user.getActivePlayerSessionExpiresAt() == null
                || !user.getActivePlayerSessionExpiresAt().isAfter(Instant.now())) {
            throw new ConflictException("PLAYER_SESSION_REQUIRED", "An active player session is required");
        }
        if (!"ANDROID".equals(request.platform())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported device platform");
        }
        try { tokens.register(user.getId(), sessionId, request.platform(), request.token()); }
        catch (IllegalArgumentException failure) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid device token"); }
        catch (IllegalStateException failure) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Push registration is unavailable"); }
    }

    @DeleteMapping
    public void removeCurrentDevice(@AuthenticationPrincipal BingoUserPrincipal principal) {
        var user = principal.getUser();
        if (user.getActivePlayerSessionId() != null) tokens.disassociateSession(user.getId(), user.getActivePlayerSessionId());
    }
}
