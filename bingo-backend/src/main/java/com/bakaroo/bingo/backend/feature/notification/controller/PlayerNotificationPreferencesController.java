package com.bakaroo.bingo.backend.feature.notification.controller;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.notification.dto.PlayerNotificationPreferences;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationPreferenceService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/notification-preferences")
@PreAuthorize("hasRole('PLAYER')")
public class PlayerNotificationPreferencesController {
    private final NotificationPreferenceService service;
    public PlayerNotificationPreferencesController(NotificationPreferenceService service) { this.service = service; }
    @GetMapping
    public PlayerNotificationPreferences get(@AuthenticationPrincipal BingoUserPrincipal principal) {
        return service.get(principal.getUser().getId());
    }
    @PutMapping
    public PlayerNotificationPreferences update(@AuthenticationPrincipal BingoUserPrincipal principal,
            @Valid @RequestBody PlayerNotificationPreferences request) {
        return service.update(principal.getUser().getId(), request);
    }
}
