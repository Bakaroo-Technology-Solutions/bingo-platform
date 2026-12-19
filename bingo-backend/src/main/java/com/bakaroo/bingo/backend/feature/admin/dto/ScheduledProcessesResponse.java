package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;
import java.util.List;

public record ScheduledProcessesResponse(Instant generatedAt, List<ScheduledProcessItemResponse> processes) { }
