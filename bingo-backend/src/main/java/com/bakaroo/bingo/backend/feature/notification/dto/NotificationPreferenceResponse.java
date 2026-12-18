package com.bakaroo.bingo.backend.feature.notification.dto;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;

public record NotificationPreferenceResponse(
        NotificationCategory category,
        NotificationChannel channel,
        boolean enabled) {
}
