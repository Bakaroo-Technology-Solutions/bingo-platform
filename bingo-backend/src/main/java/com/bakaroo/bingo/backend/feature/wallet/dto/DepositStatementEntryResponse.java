package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record DepositStatementEntryResponse(Long id, Long receivingBankAccountId,
        String transactionReference, BigDecimal amount, String currency,
        LocalDate transactionDate, String settlementState, String source, Long recordedByUserId) {
}
