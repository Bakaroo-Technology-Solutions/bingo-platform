package com.bakaroo.bingo.backend.feature.playerapp.controller;

import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerApkStorageService;
import java.io.IOException;
import java.nio.file.Files;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/player-app/apk")
public class PlayerApkDownloadController {
    private final PlayerApkStorageService service;

    public PlayerApkDownloadController(PlayerApkStorageService service) {
        this.service = service;
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> download() throws IOException {
        var currentApk = service.currentApkForDownload();
        if (currentApk.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        var apk = currentApk.get();
        var resource = new FileSystemResource(apk);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(Files.size(apk))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(apk.getFileName().toString()).build().toString())
                .cacheControl(CacheControl.noCache())
                .body(resource);
    }
}
