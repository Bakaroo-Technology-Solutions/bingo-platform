package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.time.Instant;
import java.util.List;

public record FinancialLedgerBackfillPlanResponse(
        String planId,
        int planVersion,
        String selectedScope,
        Instant sourceCutoff,
        String status,
        List<String> candidateIdentities,
        FinancialLedgerBackfillReport validationResults,
        Long previewedByUserId,
        Long approverUserId,
        Instant approvedAt,
        String reconciliationEvidenceReference,
        Long executorUserId,
        Instant executedAt,
        String outcome,
        List<Long> resultingJournalIds) {
}
