package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.util.List;

public record FinancialLedgerBackfillReport(
        boolean dryRun,
        int walletTransactionsScanned,
        int journalsPlanned,
        int journalsPosted,
        int journalsAlreadyPosted,
        long walletsOutOfBalance,
        List<String> exceptions,
        boolean exceptionsTruncated,
        int journalCandidatesAssessed,
        int journalsMatched,
        int journalConflicts,
        int candidatesWithInsufficientEvidence,
        List<FinancialLedgerBackfillAssessment> journalAssessments,
        boolean assessmentsTruncated) {
}
