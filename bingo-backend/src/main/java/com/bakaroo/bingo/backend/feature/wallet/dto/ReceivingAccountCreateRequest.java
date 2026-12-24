package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ReceivingAccountCreateRequest(
        @NotBlank @Pattern(regexp = "[A-Z0-9_]{2,32}") String paymentProviderCode,
        @Size(max = 32) @Pattern(regexp = "[A-Za-z0-9_-]*") String accountType,
        @NotBlank @Size(max = 120) String accountHolderName,
        @NotBlank @Size(min = 4, max = 120) @Pattern(regexp = "[A-Za-z0-9+(). /-]+") String accountIdentifier,
        @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
        @Size(max = 500) String internalDescription,
        boolean active,
        boolean playerDepositsEnabled,
        boolean gatewayAssignmentEnabled,
        @NotBlank @Size(min = 3, max = 500) String reason) {
}
