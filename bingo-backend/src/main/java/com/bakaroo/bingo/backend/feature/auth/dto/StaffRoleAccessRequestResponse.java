package com.bakaroo.bingo.backend.feature.auth.dto;

import java.time.Instant;
import java.util.List;

public record StaffRoleAccessRequestResponse(
        Long id,
        long requestVersion,
        Long targetUserId,
        String targetDisplayName,
        String targetEmail,
        List<String> previousRoleKeys,
        List<String> expectedRoleKeys,
        List<String> proposedRoleKeys,
        String requestType,
        List<String> requestedDirectPermissions,
        List<String> previousPermissions,
        List<String> proposedPermissions,
        Long requesterUserId,
        String requesterDisplayName,
        Long approverUserId,
        String approverDisplayName,
        String reason,
        String status,
        Instant submittedAt,
        Instant decidedAt,
        String decisionReason,
        List<String> finalRoleKeys,
        List<String> finalPermissions,
        String outcome) {
}
