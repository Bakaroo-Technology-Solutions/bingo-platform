package com.bakaroo.bingo.backend.feature.wallet.dto;

public record PaymentGatewayEventResult(String eventId, String status, String errorCode) {
    public static PaymentGatewayEventResult accepted(String eventId) {
        return new PaymentGatewayEventResult(eventId, "ACCEPTED", null);
    }

    public static PaymentGatewayEventResult duplicate(String eventId) {
        return new PaymentGatewayEventResult(eventId, "DUPLICATE", null);
    }

    public static PaymentGatewayEventResult rejected(String eventId, String code) {
        return new PaymentGatewayEventResult(eventId, "REJECTED", code);
    }

    public static PaymentGatewayEventResult conflict(String eventId, String code) {
        return new PaymentGatewayEventResult(eventId, "CONFLICT", code);
    }

    public static PaymentGatewayEventResult retry(String eventId) {
        return new PaymentGatewayEventResult(eventId, "RETRY", "INGESTION_TEMPORARY_FAILURE");
    }

    public static PaymentGatewayEventResult suspended(String eventId, String code) {
        return new PaymentGatewayEventResult(eventId, "SUSPENDED", code);
    }

    public boolean durablyAccepted() {
        return "ACCEPTED".equals(status) || "DUPLICATE".equals(status);
    }
}
