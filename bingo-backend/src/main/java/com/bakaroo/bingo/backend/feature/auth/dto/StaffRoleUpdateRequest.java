package com.bakaroo.bingo.backend.feature.auth.dto;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;

public record StaffRoleUpdateRequest(
        @NotBlank @Size(max = 100) String displayName,
        @NotBlank @Size(max = 500) String description,
        @NotEmpty Set<StaffPermission> permissions,
        @NotNull Long expectedVersion,
        @NotBlank @Size(max = 500) String reason) {
}
