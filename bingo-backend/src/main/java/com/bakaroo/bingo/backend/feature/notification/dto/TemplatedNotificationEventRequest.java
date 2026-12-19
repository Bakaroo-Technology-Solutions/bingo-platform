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

/** Internal event envelope whose localized text is resolved from immutable template versions. */
public record TemplatedNotificationEventRequest(
        @NotBlank @Size(max = 180) String eventKey,
        @NotBlank @Size(max = 80) String eventType,
        @NotNull NotificationCategory category,
        @NotNull NotificationPriority priority,
        @NotEmpty @Size(max = 500) List<Long> recipientUserIds,
        @Size(max = 500) String deepLink,
        Instant expiresAt,
        Map<String, Object> variables) { }
