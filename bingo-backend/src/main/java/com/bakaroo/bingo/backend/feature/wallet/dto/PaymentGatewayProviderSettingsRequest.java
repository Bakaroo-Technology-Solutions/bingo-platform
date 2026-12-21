package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record PaymentGatewayProviderSettingsRequest(
        @NotNull Boolean enabled,
        @NotEmpty @Size(max = 20) List<@NotBlank @Pattern(regexp = "[A-Za-z0-9]{1,32}") String>
                authorizedSmsSenderIdentifiers,
        @NotBlank @Pattern(regexp = "ETB") String currency,
        @NotBlank @Size(max = 64) String providerTimezone,
        @NotBlank @Pattern(regexp = "telebirr-incoming-template-v2") String supportedParserVersion,
        @NotBlank @Size(max = 500) String reason) {
}
