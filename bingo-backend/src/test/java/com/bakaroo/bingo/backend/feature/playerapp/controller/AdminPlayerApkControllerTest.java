package com.bakaroo.bingo.backend.feature.playerapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerApkReleaseResponse;
import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerApkStorageService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;

class AdminPlayerApkControllerTest {
    private final PlayerApkStorageService service = mock(PlayerApkStorageService.class);
    private final AdminPlayerApkController controller = new AdminPlayerApkController(service);
    private final PlayerApkReleaseResponse release = new PlayerApkReleaseResponse(
            true,
            true,
            "https://bingo.bakaroo.com/download-apk",
            "bingo-player-android-v0.1.2+31.apk",
            123,
            "sha256",
            Instant.EPOCH);

    @Test
    void readsAndUploadsThroughTheApkService() throws Exception {
        var file = new MockMultipartFile("file", "release.apk", "application/octet-stream",
                new byte[] {1, 2, 3});
        when(service.currentRelease()).thenReturn(release);
        when(service.upload(file)).thenReturn(release);

        assertEquals(release, controller.currentRelease());
        assertEquals(release, controller.upload(file));

        verify(service).currentRelease();
        verify(service).upload(file);
    }

    @Test
    void restrictsApkManagementToItsExplicitPermission() throws NoSuchMethodException {
        assertEquals("denyAll()", AdminPlayerApkController.class.getAnnotation(PreAuthorize.class).value());
        assertEquals("hasAuthority('ADMIN_APK_MANAGE')",
                AdminPlayerApkController.class.getMethod("currentRelease")
                        .getAnnotation(PreAuthorize.class).value());
        assertEquals("hasAuthority('ADMIN_APK_MANAGE')",
                AdminPlayerApkController.class.getMethod("upload", org.springframework.web.multipart.MultipartFile.class)
                        .getAnnotation(PreAuthorize.class).value());
    }
}
