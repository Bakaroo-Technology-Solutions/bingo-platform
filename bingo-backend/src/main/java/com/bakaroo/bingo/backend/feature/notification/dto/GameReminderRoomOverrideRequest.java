package com.bakaroo.bingo.backend.feature.notification.dto;

import jakarta.validation.constraints.NotNull;

public record GameReminderRoomOverrideRequest(@NotNull Boolean enabled,
        GameReminderSettingsRequest.RecipientMode recipientMode) {
    public record Response(boolean enabled,GameReminderSettingsRequest.RecipientMode recipientMode) { }
}
