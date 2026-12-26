package com.bakaroo.bingo.backend.feature.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;

public record StaffLedgerPermissionRequest(
        @NotNull Set<@NotBlank @Size(max = 80) String> permissions,
        @NotNull Long expectedSecurityTokenVersion,
        @NotBlank @Size(max = 500) String reason) {
}
