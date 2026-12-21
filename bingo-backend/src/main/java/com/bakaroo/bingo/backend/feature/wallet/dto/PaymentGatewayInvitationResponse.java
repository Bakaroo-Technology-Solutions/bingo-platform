package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayInvitationResponse(
        String invitationIdentifier,
        String enrollmentToken,
        String paymentProvider,
        Long receivingBankAccountId,
        Instant expiresAt,
        String displayName) {
}
