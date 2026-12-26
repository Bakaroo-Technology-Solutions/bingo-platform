package com.bakaroo.bingo.backend.feature.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record StaffLedgerPermissionRevokeRequest(
        @NotNull Long expectedSecurityTokenVersion,
        @NotBlank @Size(max = 500) String reason) {
}
