package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;

public record ScheduledProcessItemResponse(String id, String name, boolean enabled, boolean adminControllable,
        String status, long intervalMillis, Instant nextExpectedAt, Instant startedAt, Instant completedAt,
        Instant lastSucceededAt, Instant lastFailedAt, String lastFailure, Long durationMillis,
        Long recordsProcessed, Long backlog, int consecutiveFailures, Long updatedByUserId,
        Instant configurationUpdatedAt, String configurationReason,
        AutomaticClaimSweepMetricsResponse automaticClaimSweep) { }
