package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;

public record ScheduledProcessControlResponse(String processId, boolean enabled, long version,
        Long updatedByUserId, Instant updatedAt, String reason) { }
