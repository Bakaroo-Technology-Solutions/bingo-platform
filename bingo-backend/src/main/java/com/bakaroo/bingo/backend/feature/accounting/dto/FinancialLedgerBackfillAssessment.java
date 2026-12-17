package com.bakaroo.bingo.backend.feature.accounting.dto;

public record FinancialLedgerBackfillAssessment(
        String sourceType,
        String sourceId,
        String eventType,
        String status,
        String reason) {
}
