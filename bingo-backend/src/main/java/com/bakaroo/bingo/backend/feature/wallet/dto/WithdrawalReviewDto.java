package com.bakaroo.bingo.backend.feature.wallet.dto;

import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRejectionReason;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason;
import jakarta.validation.constraints.Size;

public record WithdrawalReviewDto(
        @Size(max = 120) String transferReference,
        @Size(max = 500) String reviewNote,
        @Size(max = 1000) String paymentEvidence,
        WithdrawalRejectionReason rejectionReason,
        WithdrawalApprovalReason approvalReason) {
    public WithdrawalReviewDto(String transferReference, String reviewNote, String paymentEvidence) {
        this(transferReference, reviewNote, paymentEvidence, null, null);
    }

    public WithdrawalReviewDto(
            String transferReference,
            String reviewNote,
            String paymentEvidence,
            WithdrawalRejectionReason rejectionReason) {
        this(transferReference, reviewNote, paymentEvidence, rejectionReason, null);
    }
}
