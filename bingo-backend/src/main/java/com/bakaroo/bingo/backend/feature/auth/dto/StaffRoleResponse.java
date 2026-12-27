package com.bakaroo.bingo.backend.feature.auth.dto;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import java.time.Instant;
import java.util.Set;

public record StaffRoleResponse(
        String roleKey,
        String displayName,
        String description,
        boolean systemProtected,
        boolean active,
        long version,
        Instant createdAt,
        Instant updatedAt,
        Set<StaffPermission> permissions) {
}
