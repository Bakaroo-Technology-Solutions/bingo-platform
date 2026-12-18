package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record TelebirrDepositAccountRequest(
        @NotBlank @Size(max = 120) String fullName,
        @NotBlank @Size(max = 20) @Pattern(regexp = "\\+?[0-9][0-9 -]*") String phoneNumber) {
}
