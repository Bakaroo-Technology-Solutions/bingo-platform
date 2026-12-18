package com.bakaroo.bingo.backend.feature.accounting.service;

import java.util.List;

public record JournalAssessment(Status status, Long existingJournalId, List<String> mismatchReasons) {
    public JournalAssessment {
        mismatchReasons = mismatchReasons == null ? List.of() : List.copyOf(mismatchReasons);
    }

    public enum Status {
        MISSING,
        MATCHED,
        CONFLICTING,
        INSUFFICIENT_EVIDENCE
    }
}
