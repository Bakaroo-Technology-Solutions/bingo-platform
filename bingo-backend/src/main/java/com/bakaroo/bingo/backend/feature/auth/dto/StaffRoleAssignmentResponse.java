package com.bakaroo.bingo.backend.feature.auth.dto;

import java.util.Set;

public record StaffRoleAssignmentResponse(
        Long userId,
        Set<String> staffRoles,
        Set<String> effectivePermissions,
        long securityTokenVersion,
        Long accessRequestId,
        String accessRequestStatus) {
}
