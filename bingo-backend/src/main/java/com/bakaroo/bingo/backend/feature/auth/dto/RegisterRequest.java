package com.bakaroo.bingo.backend.feature.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
                @NotBlank @Size(max = 120) String displayName,
                @NotBlank @Size(max = 30) String phoneNumber,
                @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "PIN must contain exactly 6 digits") String password,
                @Pattern(regexp = "^$|^[A-Za-z0-9]{6}$", message = "Referral code must contain exactly 6 letters or digits")
                String referralCode,
                @Pattern(regexp = "^$|^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$",
                        message = "Installation ID must be a UUID")
                String installationId) {
    public RegisterRequest(String displayName, String phoneNumber, String password) {
        this(displayName, phoneNumber, password, null, null);
    }

    public RegisterRequest(String displayName, String phoneNumber, String password, String referralCode) {
        this(displayName, phoneNumber, password, referralCode, null);
    }
}
