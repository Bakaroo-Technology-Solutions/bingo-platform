package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayProviderReportImportResponse(
        Long importId,
        Long receivingBankAccountId,
        String reportReference,
        String source,
        Instant coverageStart,
        Instant coverageEnd,
        int transactionCount,
        Instant importedAt) {
}
