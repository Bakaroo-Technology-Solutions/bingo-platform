package com.bakaroo.bingo.backend.feature.accounting.service;

import java.time.Instant;
import java.util.List;

public record FinancialLedgerPosting(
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
        List<FinancialLedgerLine> lines) {

    public FinancialLedgerPosting {
        lines = lines == null ? null : List.copyOf(lines);
    }
}
