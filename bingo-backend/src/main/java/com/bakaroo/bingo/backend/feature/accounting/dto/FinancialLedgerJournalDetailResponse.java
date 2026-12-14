package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.util.List;

public record FinancialLedgerJournalDetailResponse(
        FinancialLedgerJournalSummary journal,
        List<FinancialLedgerJournalLineResponse> lines) {
}
