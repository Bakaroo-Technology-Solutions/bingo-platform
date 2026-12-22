package com.bakaroo.bingo.backend.feature.wallet;

import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHeartbeatRequest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PaymentGatewayEventRequestTest {
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void missingProviderConfigurationVersionDefaultsToZero() throws Exception {
        String json = """
                {
                  "eventId": "d0e8001b-084c-490d-a252-d26152a86071",
                  "messageFingerprint": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                  "source": "TELEBIRR_SMS_UNTRUSTED",
                  "verificationStatus": "UNVERIFIED",
                  "eventKind": "PAYMENT",
                  "transactionDirection": "INCOMING",
                  "providerTransactionReference": "TEST-REFERENCE",
                  "normalizedTransactionReference": "TESTREFERENCE",
                  "amount": 26.00,
                  "currency": "ETB",
                  "parserVersion": "telebirr-incoming-template-v3",
                  "assignmentVersion": 1,
                  "smsReceivedTimestamp": "2026-12-22T03:01:36.334682244Z"
                }
                """;

        PaymentGatewayEventRequest request = jsonMapper.readValue(json, PaymentGatewayEventRequest.class);

        assertEquals(0, request.providerConfigurationVersion());
    }

    @Test
    void missingUnsupportedReversalCountDefaultsToZero() throws Exception {
        String json = """
                {
                  "applicationVersion": "0.1.0",
                  "pendingEventCount": 0,
                  "connectivity": "ONLINE",
                  "smsPermissionGranted": true
                }
                """;

        PaymentGatewayHeartbeatRequest request = jsonMapper.readValue(json, PaymentGatewayHeartbeatRequest.class);

        assertEquals(0, request.unsupportedReversalCount());
    }
}
