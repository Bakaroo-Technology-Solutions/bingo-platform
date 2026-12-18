package com.bakaroo.bingo.backend.feature.game.dto;

import java.util.List;
import java.math.BigDecimal;

public record TicketBulkPurchaseResponse(List<TicketResponse> tickets, BigDecimal chargedAmount, String currency) {
    public TicketBulkPurchaseResponse(List<TicketResponse> tickets) {
        this(tickets, null, null);
    }
}
