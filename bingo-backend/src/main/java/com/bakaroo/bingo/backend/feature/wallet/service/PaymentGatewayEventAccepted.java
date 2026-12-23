package com.bakaroo.bingo.backend.feature.wallet.service;

public record PaymentGatewayEventAccepted(long eventId, long outboxId) {
}
