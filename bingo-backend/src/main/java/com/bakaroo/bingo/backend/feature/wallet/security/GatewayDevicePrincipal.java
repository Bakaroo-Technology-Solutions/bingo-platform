package com.bakaroo.bingo.backend.feature.wallet.security;

public record GatewayDevicePrincipal(
        Long id,
        String deviceIdentifier,
        Long receivingBankAccountId,
        String paymentProvider,
        String credentialKeyId,
        String authenticatedKeyId,
        int assignmentVersion,
        Long receivingSubscriptionId,
        boolean singleSimAuthorized) {
}
