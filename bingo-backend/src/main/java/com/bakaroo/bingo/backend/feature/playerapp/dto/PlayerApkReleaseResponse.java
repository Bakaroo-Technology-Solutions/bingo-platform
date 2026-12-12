package com.bakaroo.bingo.backend.feature.playerapp.dto;

import java.time.Instant;

public record PlayerApkReleaseResponse(
        boolean enabled,
        boolean available,
        String downloadUrl,
        long sizeBytes,
        String sha256,
        Instant uploadedAt) {
}
