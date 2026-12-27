package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayInvitationRecoveryResponse(
        String status,
        String invitationIdentifier,
        String displayName,
        Long receivingBankAccountId,
        Instant expiresAt,
        Instant usedAt,
        String deviceIdentifier) {

    public static PaymentGatewayInvitationRecoveryResponse notFound() {
        return new PaymentGatewayInvitationRecoveryResponse(
                "NOT_FOUND", null, null, null, null, null, null);
    }
}
