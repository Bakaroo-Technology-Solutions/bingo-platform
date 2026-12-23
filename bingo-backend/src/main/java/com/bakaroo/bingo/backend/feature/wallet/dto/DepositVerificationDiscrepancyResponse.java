package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;

public record DepositVerificationDiscrepancyResponse(
        Long depositClaimId,
        Long journalId,
        String transactionReferenceMasked,
        BigDecimal amount,
        String currency,
        String discrepancy) {
}
