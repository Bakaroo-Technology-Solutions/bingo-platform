package com.bakaroo.bingo.backend.feature.notification.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.util.List;

public record GameReminderSettingsRequest(boolean enabled,
        @NotNull RecipientMode recipientMode, boolean inAppEnabled, boolean pushEnabled,
        boolean quietHoursEnabled, LocalTime quietStart, LocalTime quietEnd,
        @Size(max = 80) String quietTimezone, @Min(0) @Max(168) int frequencyLimitHours,
        @Min(1) @Max(1440) int expirationMinutes, @Min(1) @Max(365) int schedulingRangeDays,
        @NotEmpty @Size(max = 20) List<@Min(1) @Max(1440) Integer> intervals) {
    public enum RecipientMode { REGISTERED_PARTICIPANTS, REGISTERED_AND_OPTED_IN_PUBLIC }
}
