package com.bakaroo.bingo.backend.feature.wallet.dto;

import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRequest;
import java.math.BigDecimal;
import java.time.Instant;

public record WithdrawalResponse(
        Long id,
        String operationId,
        Long playerId,
        String playerDisplayName,
        String playerPhoneNumber,
        BigDecimal amount,
        String currency,
        String destinationType,
        String accountName,
        String phoneNumber,
        String bankName,
        String accountNumber,
        String status,
        Instant createdAt,
        Long reviewedBy,
        Instant reviewedAt,
        String transferReference,
        String reviewNote,
        String paymentEvidence,
        String rejectionReason,
        String approvalReason,
        Long completionMakerUserId,
        Instant completionSubmittedAt,
        String completionDecision) {

    public static WithdrawalResponse from(WithdrawalRequest r) {
        return new WithdrawalResponse(
                r.getId(), r.getOperationId(), r.getPlayer().getId(), r.getPlayer().getDisplayName(),
                r.getPlayer().getNormalizedPhone(), r.getAmount(), r.getCurrency(), r.getDestinationType(),
                r.getAccountName(), r.getPhoneNumber(), r.getBankName(), r.getAccountNumber(), r.getStatus().name(),
                r.getCreatedAt(), r.getReviewedBy() == null ? null : r.getReviewedBy().getId(), r.getReviewedAt(),
                r.getTransferReference(), r.getReviewNote(), r.getPaymentEvidence(),
                r.getRejectionReason() == null ? null : r.getRejectionReason().name(),
                r.getApprovalReason() == null ? null : r.getApprovalReason().name(),
                r.getCompletionMaker() == null ? null : r.getCompletionMaker().getId(),
                r.getCompletionSubmittedAt(), r.getCompletionDecision());
    }

    public static WithdrawalResponse fromPlayer(WithdrawalRequest r) {
        return new WithdrawalResponse(
                r.getId(), r.getOperationId(), r.getPlayer().getId(), null, null, r.getAmount(), r.getCurrency(),
                r.getDestinationType(), null, null, null, null, r.getStatus().name(), r.getCreatedAt(), null,
                r.getStatus().equals(com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalStatus.COMPLETED)
                        ? r.getReviewedAt() : null,
                null, null, null, null, null, null, null,
                r.getStatus().equals(com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalStatus.COMPLETED)
                        ? "COMPLETED" : null);
    }
}
