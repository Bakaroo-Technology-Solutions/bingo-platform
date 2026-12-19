package com.bakaroo.bingo.backend.feature.notification.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.util.List;

public record PlayerNotificationPreferences(
        boolean pushEnabled,
        @NotBlank @Size(max = 64) String timezone,
        boolean quietHoursEnabled,
        LocalTime quietStart,
        LocalTime quietEnd,
        @Min(0) @Max(24) int frequencyLimitHours,
        boolean publicGamePushEnabled,
        boolean emailSupported,
        @NotEmpty @Size(max = 9) List<@Valid CategoryPreference> categories) {
    public record CategoryPreference(@NotNull Category key, boolean pushEnabled, boolean emailEnabled) { }
    public enum Category { FINANCIAL, CLAIMS_PRIZES, ACCOUNT_SECURITY, GAME_REMINDERS,
        PUBLIC_GAME_ANNOUNCEMENTS, PRIVATE_GAME_INVITATIONS, REWARDS, SUPPORT, GENERAL_ANNOUNCEMENTS }
}
