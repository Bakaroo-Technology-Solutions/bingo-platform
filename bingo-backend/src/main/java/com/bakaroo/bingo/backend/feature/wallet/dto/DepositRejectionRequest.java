package com.bakaroo.bingo.backend.feature.wallet.dto;

import com.bakaroo.bingo.backend.feature.wallet.entity.DepositRejectionReason;
import jakarta.validation.constraints.NotNull;

public record DepositRejectionRequest(@NotNull DepositRejectionReason rejectionReason) {
}
