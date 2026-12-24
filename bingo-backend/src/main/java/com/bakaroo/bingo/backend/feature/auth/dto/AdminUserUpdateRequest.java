package com.bakaroo.bingo.backend.feature.auth.dto;

import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminUserUpdateRequest(
                @NotBlank @Size(max = 120) String displayName,
                @NotBlank @Email @Size(max = 255) String email,
                @Pattern(regexp = "^$|^\\d{10}$", message = "Phone number must be 10 digits") String phoneNumber,
                @NotNull AccountStatus status) {
}
