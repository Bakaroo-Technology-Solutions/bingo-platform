package com.bakaroo.bingo.backend.feature.playerapp.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerApkStorageService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PlayerApkDownloadControllerTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void streamsCurrentReleaseWithItsVersionedFilename() throws Exception {
        String fileName = "bingo-player-android-v0.1.2+32.apk";
        Path apk = temporaryDirectory.resolve(fileName);
        Files.writeString(apk, "apk-bytes");

        PlayerApkStorageService service = mock(PlayerApkStorageService.class);
        when(service.currentApkForDownload()).thenReturn(Optional.of(apk));
        PlayerApkDownloadController controller = new PlayerApkDownloadController(service);

        var response = controller.download();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(MediaType.APPLICATION_OCTET_STREAM, response.getHeaders().getContentType());
        assertEquals(Files.size(apk), response.getHeaders().getContentLength());
        assertEquals(
                "attachment; filename=\"" + fileName + "\"",
                response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
        assertTrue(response.getBody().exists());
        verify(service).currentApkForDownload();
    }

    @Test
    void returnsNotFoundWhenNoReleaseIsPublished() throws Exception {
        PlayerApkStorageService service = mock(PlayerApkStorageService.class);
        when(service.currentApkForDownload()).thenReturn(Optional.empty());

        var response = new PlayerApkDownloadController(service).download();

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    void supportsHeadRequestsWithTheVersionedFilename() throws Exception {
        String fileName = "bingo-player-android-v0.1.2+32.apk";
        Path apk = temporaryDirectory.resolve(fileName);
        Files.writeString(apk, "apk-bytes");

        PlayerApkStorageService service = mock(PlayerApkStorageService.class);
        when(service.currentApkForDownload()).thenReturn(Optional.of(apk));
        MockMvc mockMvc = MockMvcBuilders
                .standaloneSetup(new PlayerApkDownloadController(service))
                .build();

        mockMvc.perform(head("/download-apk"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fileName + "\""));
    }
}
