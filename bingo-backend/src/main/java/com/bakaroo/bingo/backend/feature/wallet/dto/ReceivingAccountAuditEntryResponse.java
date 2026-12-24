package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record ReceivingAccountAuditEntryResponse(
        Long id,
        String action,
        String actorDisplayName,
        String reason,
        Instant createdAt) {
}
