package com.bakaroo.bingo.backend.feature.playerapp.controller;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAnnouncementRequest;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAnnouncementResponse;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerBannerImageResponse;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAppSettingsRequest;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAppSettingsResponse;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerSessionDurationRequest;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerSessionDurationResponse;
import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerAppContentService;
import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerSessionDurationService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin/player-app")
@PreAuthorize("denyAll()")
public class AdminPlayerAppController {
    private final PlayerAppContentService service;
    private final PlayerSessionDurationService sessionDurationService;

    public AdminPlayerAppController(
            PlayerAppContentService service, PlayerSessionDurationService sessionDurationService) {
        this.service = service;
        this.sessionDurationService = sessionDurationService;
    }

    @GetMapping("/content")
    @PreAuthorize("hasAuthority('ADMIN_PLAYER_APP_MANAGE')")
    public PlayerAppSettingsResponse content() {
        return service.getSettings();
    }

    @PutMapping("/content")
    @PreAuthorize("hasAuthority('ADMIN_PLAYER_APP_MANAGE')")
    public PlayerAppSettingsResponse updateContent(@Valid @RequestBody PlayerAppSettingsRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return service.updateSettings(request, principal);
    }

    @GetMapping("/session-duration")
    @PreAuthorize("hasAuthority('ADMIN_PLAYER_APP_MANAGE')")
    public PlayerSessionDurationResponse sessionDuration() {
        return sessionDurationService.get();
    }

    @PutMapping("/session-duration")
    @PreAuthorize("hasAuthority('ADMIN_PLAYER_APP_MANAGE')")
    public PlayerSessionDurationResponse updateSessionDuration(
            @Valid @RequestBody PlayerSessionDurationRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return sessionDurationService.update(request, principal);
    }

    @GetMapping("/messages")
    @PreAuthorize("hasAnyAuthority('ADMIN_PLAYER_APP_MANAGE', 'NOTIFICATION_BROADCAST_MANAGE')")
    public List<PlayerAnnouncementResponse> messages(@AuthenticationPrincipal BingoUserPrincipal principal) {
        List<PlayerAnnouncementResponse> announcements = service.listAnnouncements(true, null);
        if (principal.hasPermission("ADMIN_PLAYER_APP_MANAGE")) {
            return announcements;
        }
        return announcements.stream().filter(message -> !message.showInCarousel()).toList();
    }

    @GetMapping("/banners")
    @PreAuthorize("hasAuthority('ADMIN_PLAYER_APP_MANAGE')")
    public List<PlayerAnnouncementResponse> banners() {
        return service.listBannerSlides(true);
    }

    @PostMapping(value = "/messages/{id}/image", consumes = "multipart/form-data")
    @PreAuthorize("hasAuthority('ADMIN_PLAYER_APP_MANAGE')")
    public PlayerAnnouncementResponse uploadBannerImage(@PathVariable Long id,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal BingoUserPrincipal principal) throws java.io.IOException {
        return service.uploadBannerImage(id, file.getBytes(), file.getContentType(), principal);
    }

    @PostMapping("/messages")
    @PreAuthorize("hasAnyAuthority('ADMIN_PLAYER_APP_MANAGE', 'NOTIFICATION_BROADCAST_MANAGE')")
    public PlayerAnnouncementResponse createMessage(@Valid @RequestBody PlayerAnnouncementRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        requireBroadcastOnlyMessage(request, principal);
        return service.createAnnouncement(request, principal);
    }

    @PutMapping("/messages/{id}")
    @PreAuthorize("hasAnyAuthority('ADMIN_PLAYER_APP_MANAGE', 'NOTIFICATION_BROADCAST_MANAGE')")
    public PlayerAnnouncementResponse updateMessage(@PathVariable Long id,
            @Valid @RequestBody PlayerAnnouncementRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        requireBroadcastOnlyMessage(request, principal);
        requireBroadcastOnlyTarget(id, principal);
        return service.updateAnnouncement(id, request, principal);
    }

    @DeleteMapping("/messages/{id}")
    @PreAuthorize("hasAnyAuthority('ADMIN_PLAYER_APP_MANAGE', 'NOTIFICATION_BROADCAST_MANAGE')")
    public void deleteMessage(@PathVariable Long id, @AuthenticationPrincipal BingoUserPrincipal principal) {
        requireBroadcastOnlyTarget(id, principal);
        service.deleteAnnouncement(id);
    }

    private static void requireBroadcastOnlyMessage(PlayerAnnouncementRequest request, BingoUserPrincipal principal) {
        if (!principal.hasPermission("ADMIN_PLAYER_APP_MANAGE") && request.showInCarousel()) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Notification broadcast permission cannot manage carousel content");
        }
    }

    private void requireBroadcastOnlyTarget(Long id, BingoUserPrincipal principal) {
        if (!principal.hasPermission("ADMIN_PLAYER_APP_MANAGE")
                && service.listAnnouncements(true, null).stream()
                        .noneMatch(message -> message.id().equals(id) && !message.showInCarousel())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "Player message not found");
        }
    }
}
