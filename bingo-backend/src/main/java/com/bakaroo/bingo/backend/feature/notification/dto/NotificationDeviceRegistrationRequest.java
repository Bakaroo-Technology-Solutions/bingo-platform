package com.bakaroo.bingo.backend.feature.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record NotificationDeviceRegistrationRequest(
        @NotBlank @Size(max = 4096) String token,
        @NotBlank @Size(max = 16) String platform) { }
