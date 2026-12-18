package com.bakaroo.bingo.backend.feature.wallet.dto;

import com.bakaroo.bingo.backend.feature.wallet.entity.DepositApprovalReason;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record DepositApprovalRequest(
        @NotBlank @Size(max = 120) String paymentReference,
        @NotNull DepositApprovalReason approvalReason) {
}
