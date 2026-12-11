package com.bakaroo.bingo.backend.feature.game.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record TicketBulkPurchaseRequest(@Min(1) @Max(10) int count) {}
