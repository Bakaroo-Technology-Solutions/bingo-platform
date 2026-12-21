package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PaymentGatewayEnrollmentRequest(
        @NotBlank @Size(min = 40, max = 80) String enrollmentToken,
        @NotBlank @Size(max = 120) String displayName,
        @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9._+-]+") String applicationVersion,
        @NotBlank @Size(max = 700) String publicKeyBase64) {

    @Override
    public String toString() {
        return "PaymentGatewayEnrollmentRequest[enrollmentToken=[REDACTED], displayName=" + displayName
                + ", applicationVersion=" + applicationVersion + ", publicKeyBase64=[REDACTED]]";
    }
}
