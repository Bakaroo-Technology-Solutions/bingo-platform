package com.bakaroo.bingo.backend.feature.notification.dto;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Internal event envelope. Call from the business transaction that owns the change. */
public record NotificationEventRequest(
        @NotBlank @Size(max = 180) String eventKey,
        @NotBlank @Size(max = 80) String eventType,
        @NotNull NotificationCategory category,
        @NotNull NotificationPriority priority,
        @NotEmpty @Size(max = 500) List<Long> recipientUserIds,
        @NotBlank @Size(max = 160) String titleEn,
        @Size(max = 160) String titleAm,
        @Size(max = 160) String titleTi,
        @NotBlank @Size(max = 2000) String bodyEn,
        @Size(max = 2000) String bodyAm,
        @Size(max = 2000) String bodyTi,
        @Size(max = 500) String deepLink,
        Instant expiresAt,
        Map<String, Object> safePayload) {
}
