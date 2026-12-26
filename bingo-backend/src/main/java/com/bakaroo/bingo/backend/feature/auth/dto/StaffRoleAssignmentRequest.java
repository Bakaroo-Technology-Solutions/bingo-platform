package com.bakaroo.bingo.backend.feature.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;

public record StaffRoleAssignmentRequest(
        @NotNull Set<@NotBlank @Size(max = 64) String> roleKeys,
        @NotNull Long expectedSecurityTokenVersion,
        @NotBlank String reasonCode,
        @Size(max = 500) String reasonDetails) {
}
