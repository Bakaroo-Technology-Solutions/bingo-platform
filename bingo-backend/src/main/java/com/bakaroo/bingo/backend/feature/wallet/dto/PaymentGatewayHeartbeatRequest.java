package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record PaymentGatewayHeartbeatRequest(
        @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9._+-]+") String applicationVersion,
        @Min(0) int pendingEventCount,
        @NotBlank @Pattern(regexp = "ONLINE|OFFLINE|UNKNOWN") String connectivity,
        boolean smsPermissionGranted,
        Instant lastSuccessfulSync,
        @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9._+-]+") String parserVersion,
        @Min(0) @Max(100_000) Integer unsupportedReversalCount) {

    public PaymentGatewayHeartbeatRequest {
        if (unsupportedReversalCount == null) {
            unsupportedReversalCount = 0;
        }
    }
}
