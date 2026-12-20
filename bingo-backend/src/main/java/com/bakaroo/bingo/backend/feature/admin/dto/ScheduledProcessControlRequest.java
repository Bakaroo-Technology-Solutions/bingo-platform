package com.bakaroo.bingo.backend.feature.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ScheduledProcessControlRequest(boolean enabled, @NotBlank @Size(max = 500) String reason) { }
