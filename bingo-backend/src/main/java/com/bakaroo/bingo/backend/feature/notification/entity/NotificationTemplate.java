package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;
import java.util.Set;

public record NotificationTemplate(
        long id,
        String templateKey,
        String eventType,
        NotificationCategory category,
        String locale,
        String titleTemplate,
        String bodyTemplate,
        String actionLabelTemplate,
        String pushTitleTemplate,
        String pushBodyTemplate,
        Set<String> supportedVariables,
        int version,
        boolean active,
        Instant createdAt,
        Instant updatedAt,
        Long createdByAdministratorId,
        Long updatedByAdministratorId) {
}
