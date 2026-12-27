package com.bakaroo.bingogateway.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EventPayloadTest {
    @Test
    fun encodeAndDecodePreserveLargeExactDecimalAmounts() {
        val original = EventPayload(
            providerReference = "TX-LARGE",
            normalizedReference = "TXLARGE",
            amount = "99999999999999999.99",
            currency = "ETB",
            providerTimestampUtc = null,
            smsReceivedTimestampUtc = 1_700_000_001_000L,
        )

        assertEquals(original, EventPayload.decode(original.encode()))
    }

    @Test
    fun encodeAndDecodePreserveOptionalAndAssignmentFields() {
        val original = EventPayload(
            providerReference = "TX-123456",
            normalizedReference = "TX123456",
            amount = "20.50",
            currency = "ETB",
            providerTimestampUtc = 1_700_000_000_000L,
            smsReceivedTimestampUtc = 1_700_000_001_000L,
            parserVersion = "parser-v3",
            eventKind = "REVERSAL",
            transactionDirection = "OUTGOING",
            payerPhoneNumber = "+251911223344",
            assignmentVersion = 4,
            deviceSubscriptionId = 7L,
            providerConfigurationVersion = 2,
            deviceCapturedAtUtc = 1_700_000_002_000L,
        )

        assertEquals(original, EventPayload.decode(original.encode()))
    }

    @Test
    fun decodeSuppliesSafeDefaultsForLegacyOptionalFields() {
        val payload = """{"providerReference":"TX-123","normalizedReference":"TX123","amount":"5","currency":"ETB","providerTimestampUtc":null,"smsReceivedTimestampUtc":1700000000000,"parserVersion":"","eventKind":"","transactionDirection":"","payerPhoneNumber":null,"deviceSubscriptionId":null,"deviceCapturedAtUtc":null}""".toByteArray()

        val decoded = EventPayload.decode(payload)

        assertEquals("legacy-unknown", decoded.parserVersion)
        assertEquals("PAYMENT", decoded.eventKind)
        assertEquals("INCOMING", decoded.transactionDirection)
        assertEquals(0, decoded.assignmentVersion)
        assertEquals(0, decoded.providerConfigurationVersion)
        assertEquals(null, decoded.providerTimestampUtc)
        assertEquals(null, decoded.deviceSubscriptionId)
    }
}
