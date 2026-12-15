package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonFormat;

public record FinancialLedgerTrialBalanceResponse(
        String currency,
        boolean syntheticOnly,
        Instant asOf,
        String timezone,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalDebits,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalCredits,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal difference,
        List<FinancialLedgerTrialBalanceItem> accounts) {
}
