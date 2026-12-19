package com.bakaroo.bingo.backend.feature.notification.controller;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationReadAllResponse;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationResponse;
import com.bakaroo.bingo.backend.feature.notification.dto.NotificationUnreadCountResponse;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationInboxService;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationPreferenceService;
import jakarta.validation.Valid;
import java.time.Instant;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/notifications")
@PreAuthorize("hasRole('PLAYER')")
public class PlayerNotificationController {
    private final NotificationInboxService service;
    private final NotificationPreferenceService preferences;

    public PlayerNotificationController(NotificationInboxService service, NotificationPreferenceService preferences) {
        this.service = service;
        this.preferences = preferences;
    }

    @GetMapping
    public PageResponse<NotificationResponse> list(
            @AuthenticationPrincipal BingoUserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) NotificationCategory category,
            @RequestParam(required = false) Boolean read,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        return service.list(principal.getUser().getId(), page, size, category, read, from, to,
                principal.getUser().getPreferredLanguage());
    }

    @GetMapping("/unread-count")
    public NotificationUnreadCountResponse unreadCount(@AuthenticationPrincipal BingoUserPrincipal principal) {
        return service.unreadCount(principal.getUser().getId());
    }

    @GetMapping("/{id}")
    public NotificationResponse get(@AuthenticationPrincipal BingoUserPrincipal principal, @PathVariable long id) {
        return service.get(principal.getUser().getId(), id, principal.getUser().getPreferredLanguage());
    }

    @PatchMapping("/{id}/read")
    public NotificationResponse markRead(@AuthenticationPrincipal BingoUserPrincipal principal, @PathVariable long id) {
        return service.markRead(principal.getUser().getId(), id, principal.getUser().getPreferredLanguage());
    }

    @PostMapping("/read-all")
    public NotificationReadAllResponse markAllRead(@AuthenticationPrincipal BingoUserPrincipal principal) {
        return service.markAllRead(principal.getUser().getId());
    }

}
