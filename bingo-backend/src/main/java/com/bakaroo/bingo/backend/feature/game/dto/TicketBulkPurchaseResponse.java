package com.bakaroo.bingo.backend.feature.game.dto;

import java.util.List;

public record TicketBulkPurchaseResponse(List<TicketResponse> tickets) {}
