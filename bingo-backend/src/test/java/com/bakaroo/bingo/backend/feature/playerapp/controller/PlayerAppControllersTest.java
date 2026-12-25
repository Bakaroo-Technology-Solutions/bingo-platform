package com.bakaroo.bingo.backend.feature.playerapp.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAnnouncementRequest;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAnnouncementResponse;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAppSettingsRequest;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAppSettingsResponse;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerBannerImageResponse;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerSessionDurationRequest;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerSessionDurationResponse;
import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerAppContentService;
import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerSessionDurationService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

class PlayerAppControllersTest {
    private final PlayerAppContentService service = mock(PlayerAppContentService.class);
    private final PlayerSessionDurationService sessionDurationService = mock(PlayerSessionDurationService.class);
    private final PlayerAppController playerController = new PlayerAppController(service);
    private final AdminPlayerAppController adminController = new AdminPlayerAppController(service, sessionDurationService);
    private final BingoUserPrincipal principal = mock(BingoUserPrincipal.class);
    private final User user = mock(User.class);

    @Test
    void playerEndpointsForwardReadsAndUseTheAuthenticatedUser() {
        var settings = settings();
        var announcement = announcement();
        when(principal.getUser()).thenReturn(user);
        when(user.getId()).thenReturn(17L);
        when(service.getSettings()).thenReturn(settings);
        when(service.listAnnouncements(false, 17L)).thenReturn(List.of(announcement));
        when(service.listBannerSlides(false)).thenReturn(List.of(announcement));
        when(service.getBannerImage(4L)).thenReturn(new PlayerBannerImageResponse(
                new byte[] {1, 2, 3}, "image/png"));

        assertEquals(settings, playerController.content());
        assertEquals(List.of(announcement), playerController.messages(principal));
        assertEquals(List.of(announcement), playerController.banners());
        var image = playerController.bannerImage(4L);
        assertEquals(MediaType.IMAGE_PNG, image.getHeaders().getContentType());
        assertEquals("no-cache", image.getHeaders().getCacheControl());
        assertArrayEquals(new byte[] {1, 2, 3}, image.getBody());
        playerController.markRead(4L, principal);

        verify(service).markAnnouncementRead(4L, 17L);
    }

    @Test
    void adminEndpointsForwardSettingsAndAnnouncementMutations() throws Exception {
        var settings = settings();
        var announcement = announcement();
        var settingsRequest = new PlayerAppSettingsRequest(
                "Title", null, "Body", null, null, null, null, null, null);
        var sessionDuration = new PlayerSessionDurationResponse(72, Instant.EPOCH);
        var sessionDurationRequest = new PlayerSessionDurationRequest(72);
        var announcementRequest = new PlayerAnnouncementRequest(
                "Title", null, "Body", null, null, true, true, 3);
        when(principal.hasPermission("ADMIN_PLAYER_APP_MANAGE")).thenReturn(true);
        when(service.getSettings()).thenReturn(settings);
        when(sessionDurationService.get()).thenReturn(sessionDuration);
        when(sessionDurationService.update(sessionDurationRequest, principal)).thenReturn(sessionDuration);
        when(service.updateSettings(settingsRequest, principal)).thenReturn(settings);
        when(service.listAnnouncements(true, null)).thenReturn(List.of(announcement));
        when(service.listBannerSlides(true)).thenReturn(List.of(announcement));
        when(service.uploadBannerImage(eq(4L), any(byte[].class), eq("image/png"), eq(principal)))
                .thenReturn(announcement);
        when(service.createAnnouncement(announcementRequest, principal)).thenReturn(announcement);
        when(service.updateAnnouncement(4L, announcementRequest, principal)).thenReturn(announcement);

        assertEquals(settings, adminController.content());
        assertEquals(settings, adminController.updateContent(settingsRequest, principal));
        assertEquals(sessionDuration, adminController.sessionDuration());
        assertEquals(sessionDuration, adminController.updateSessionDuration(sessionDurationRequest, principal));
        assertEquals(List.of(announcement), adminController.messages(principal));
        assertEquals(List.of(announcement), adminController.banners());
        var file = new MockMultipartFile("file", "banner.png", "image/png", new byte[] {1, 2, 3});
        assertEquals(announcement, adminController.uploadBannerImage(4L, file, principal));
        assertEquals(announcement, adminController.createMessage(announcementRequest, principal));
        assertEquals(announcement, adminController.updateMessage(4L, announcementRequest, principal));
        adminController.deleteMessage(4L, principal);

        verify(service).deleteAnnouncement(4L, principal);
    }

    private static PlayerAppSettingsResponse settings() {
        return new PlayerAppSettingsResponse(
                "Title", null, "Body", null, null, null, null, null, null, Instant.EPOCH);
    }

    private static PlayerAnnouncementResponse announcement() {
        return new PlayerAnnouncementResponse(
                4L, "Title", null, "Body", null, null, true, true, 3, false,
                Instant.EPOCH, Instant.EPOCH);
    }
}
