package com.bakaroo.bingo.backend.feature.accounting.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.math.BigDecimal;
import java.time.Instant;

public record FinancialLedgerIntegrityItem(
        Long journalId,
        String sourceType,
        String sourceId,
        String eventType,
        String operationId,
        String currency,
        boolean synthetic,
        Instant postedAt,
        int lineCount,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalDebits,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalCredits,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal difference,
        String exceptionReason) {
}
