package com.bakaroo.bingo.backend.feature.playerapp.controller;

import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerApkReleaseResponse;
import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerApkStorageService;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin/player-app/apk")
@PreAuthorize("denyAll()")
public class AdminPlayerApkController {
    private final PlayerApkStorageService service;

    public AdminPlayerApkController(PlayerApkStorageService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ADMIN_APK_MANAGE')")
    public PlayerApkReleaseResponse currentRelease() throws IOException {
        return service.currentRelease();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ADMIN_APK_MANAGE')")
    public PlayerApkReleaseResponse upload(@RequestPart("file") MultipartFile file) throws IOException {
        return service.upload(file);
    }
}
