package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record WalletDepositPolicyRequest(
        @NotBlank @Pattern(regexp = "^(?:0|[1-9][0-9]{0,16})(?:\\.[0-9]{1,2})?$")
        String maximumAmount,
        @Size(max = 500) String reason) {
}
