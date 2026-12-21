package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayInvitationResponse(
        String invitationIdentifier,
        String enrollmentToken,
        String paymentProvider,
        Long receivingBankAccountId,
        Instant expiresAt,
        String displayName,
        Long receivingSubscriptionId,
        boolean singleSimAuthorized) {

    @Override
    public String toString() {
        return "PaymentGatewayInvitationResponse[invitationIdentifier=" + invitationIdentifier
                + ", enrollmentToken=[REDACTED], paymentProvider=" + paymentProvider
                + ", receivingBankAccountId=" + receivingBankAccountId + ", expiresAt=" + expiresAt
                + ", displayName=" + displayName + ", receivingSubscriptionId="
                + receivingSubscriptionId + ", singleSimAuthorized=" + singleSimAuthorized + "]";
    }
}
