package com.bakaroo.bingo.backend.feature.auth.dto;

public record StaffPermissionResponse(
        String key, String domain, String description, boolean sensitive, boolean delegable) {
}
