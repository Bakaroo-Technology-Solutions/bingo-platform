package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record FinancialLedgerJournalSummary(
        Long id,
        String sourceType,
        String sourceId,
        String eventType,
        String operationId,
        String postingReference,
        String currency,
        String description,
        boolean synthetic,
        Long actorUserId,
        Long reversalOfJournalId,
        Instant postedAt,
        BigDecimal totalDebits,
        BigDecimal totalCredits) {
}
