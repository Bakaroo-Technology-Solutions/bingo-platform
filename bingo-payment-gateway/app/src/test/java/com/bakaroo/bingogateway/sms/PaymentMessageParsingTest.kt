package com.bakaroo.bingogateway.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PaymentMessageParsingTest {
    private val registry = PaymentMessageParserRegistry(
        parsers = listOf(SyntheticPaymentParser()),
        classifier = SyntheticClassifier(),
    )

    @Test
    fun parsesSyntheticIncomingPaymentAndKeepsOnlyStructuredFingerprintMaterial() {
        val result = registry.parse("synthetic-sender", successfulFixture(), 1_700_000_000_000L)
        assertTrue(result is PaymentParserResult.Parsed)
        val event = (result as PaymentParserResult.Parsed).event
        assertEquals(PaymentMessageClassification.SUCCESSFUL_INCOMING_PAYMENT, event.classification)
        assertEquals("TEST-REF-123456", event.transactionReference)
        assertEquals("TESTREF123456", event.normalizedTransactionReference)
        assertEquals("1250.00", event.amount.toPlainString())
        assertEquals("ETB", event.currency)
        assertEquals(Instant.parse("2026-04-15T09:30:00Z"), event.transactionTimestampUtc)
        assertEquals("2026-04-15 12:30", event.originalTransactionTimestamp)
        assertEquals("+251911223344", event.payerPhoneNumber)
        assertFalse(event.stableFingerprintMaterial().contains("payment received"))
        assertFalse(event.stableFingerprintMaterial().contains(event.payerPhoneNumber!!))
        assertEquals("1250.00", event.toGatewayPayload().amount)
        assertEquals("synthetic-fixture-v1", event.toGatewayPayload().parserVersion)
        assertEquals("+251911223344", event.toGatewayPayload().payerPhoneNumber)
        assertEquals("INCOMING", event.toGatewayPayload().transactionDirection)
    }

    @Test
    fun supportsSyntheticLineBreakAndWhitespaceVariationWithoutDefiningProviderTemplates() {
        val fixture = """
            SYNTHETIC PAYMENT
            class=SUCCESSFUL_INCOMING_PAYMENT
            provider=TELEBIRR
            ref=ALT-998877
            normalized=ALT998877
            amount=42.00
            currency=ETB
            direction=INCOMING
            result=SUCCESS
            reversal=false
        """.trimIndent()

        val parsed = registry.parse("synthetic-sender", fixture, 2L) as PaymentParserResult.Parsed
        assertEquals("ALT998877", parsed.event.normalizedTransactionReference)
        assertEquals("42.00", parsed.event.amount.toPlainString())
    }

    @Test
    fun parsesConcatenatedMultipartSegmentsWithoutInventingSeparators() {
        val segments = listOf(
            "SYNTHETIC PAYMENT; class=SUCCESSFUL_INCOMING_PAYMENT; provider=TELEBIRR; ref=TEST-REF-",
            "123456; normalized=TESTREF123456; amount=25.00; currency=ETB; direction=INCOMING; " +
                "result=SUCCESS; reversal=false",
        )
        val combined = segments.joinToString("")
        val result = registry.parse("synthetic-sender", combined, 10L) as PaymentParserResult.Parsed
        assertEquals("TEST-REF-123456", result.event.transactionReference)
    }

    @Test
    fun routesMissingOrMalformedPaymentFieldsToReviewWithoutKeepingSmsBody() {
        val missing = registry.parse(
            "synthetic-sender",
            "SYNTHETIC PAYMENT; class=SUCCESSFUL_INCOMING_PAYMENT; ref=TEST-123456",
            3L,
        )
        assertEquals("REQUIRED_FIELD_MISSING", (missing as PaymentParserResult.ReviewRequired).reasonCode)

        val malformedReference = registry.parse(
            "synthetic-sender",
            successfulFixture().replace("TEST-REF-123456", "bad\u0000reference"),
            3L,
        )
        assertEquals("PAYMENT_FIELDS_INVALID", (malformedReference as PaymentParserResult.ReviewRequired).reasonCode)

        val malformed = registry.parse("synthetic-sender", "SYNTHETIC PAYMENT; class=UNKNOWN", 3L)
        assertTrue(malformed is PaymentParserResult.ReviewRequired)
    }

    @Test
    fun rejectsInvalidMoneyAndAcceptsStrictThousandsGrouping() {
        assertEquals("1250.00", PaymentAmountParser.parse("1,250.00")?.toPlainString())
        assertEquals("1250.00", PaymentAmountParser.parse("\u00a0١,٢٥٠.٠٠\u00a0")?.toPlainString())
        listOf("1,23.00", "12,34", "-10.00", "0.00", "1.001", "99999999999.00")
            .forEach { assertNull(PaymentAmountParser.parse(it)) }

        val invalid = registry.parse(
            "synthetic-sender",
            successfulFixture().replace("amount=1,250.00", "amount=12,34.00"),
            4L,
        )
        assertEquals("INVALID_AMOUNT", (invalid as PaymentParserResult.ReviewRequired).reasonCode)
    }

    @Test
    fun normalizesEthiopianPhonesAndRejectsUnrecognizedValues() {
        assertEquals("+251911223344", EthiopianPhoneNumberNormalizer.normalize("0911 223 344"))
        assertEquals("+251911223344", EthiopianPhoneNumberNormalizer.normalize("+251 (911) 223-344"))
        assertEquals("+251911223344", EthiopianPhoneNumberNormalizer.normalize("\u00a0+251 911 223-344"))
        assertEquals("+251911223344", EthiopianPhoneNumberNormalizer.normalize("٠٩١١ ٢٢٣٣٤٤"))
        assertNull(EthiopianPhoneNumberNormalizer.normalize("0911-ABC-344"))
        assertNull(EthiopianPhoneNumberNormalizer.normalize("09112233"))
    }

    @Test
    fun recognizesReversalAsSeparateEvidenceAndDoesNotTreatItAsAnIncomingPayment() {
        val reversal = successfulFixture()
            .replace("SUCCESSFUL_INCOMING_PAYMENT", "REVERSAL_OR_REFUND")
            .replace("result=SUCCESS", "result=REVERSED")
            .replace("reversal=false", "reversal=true")
        val result = registry.parse("synthetic-sender", reversal, 5L) as PaymentParserResult.Parsed
        assertEquals(PaymentMessageClassification.REVERSAL_OR_REFUND, result.event.classification)
        assertTrue(result.event.isReversal)
        assertEquals("REVERSAL", result.event.toGatewayPayload().eventKind)
        assertEquals("INCOMING", result.event.toGatewayPayload().transactionDirection)

        val invalidLifecycle = registry.parse(
            "synthetic-sender",
            reversal.replace("reversal=true", "reversal=false"),
            5L,
        )
        assertEquals("PAYMENT_LIFECYCLE_INVALID", (invalidLifecycle as PaymentParserResult.ReviewRequired).reasonCode)
    }

    @Test
    fun ignoresOutgoingFailedPendingBalanceAndAuthenticationMessages() {
        val ignoredClasses = listOf(
            PaymentMessageClassification.OUTGOING_PAYMENT,
            PaymentMessageClassification.FAILED_PAYMENT,
            PaymentMessageClassification.PENDING_PAYMENT,
            PaymentMessageClassification.BALANCE_NOTIFICATION,
            PaymentMessageClassification.AUTHENTICATION_MESSAGE,
        )
        ignoredClasses.forEach { classification ->
            val result = registry.parse(
                "synthetic-sender",
                "SYNTHETIC PAYMENT; class=${classification.name}; amount=999.00; fee=3.00; balance=1200.00",
                6L,
            )
            assertEquals(PaymentParserResult.Ignored(classification), result)
        }
    }

    @Test
    fun duplicateMessagesHaveStableFingerprintIndependentOfSmsArrivalTime() {
        val first = registry.parse("synthetic-sender", successfulFixture(), 1L) as PaymentParserResult.Parsed
        val duplicate = registry.parse("synthetic-sender", successfulFixture(), 2L) as PaymentParserResult.Parsed
        assertEquals(first.event.stableFingerprintMaterial(), duplicate.event.stableFingerprintMaterial())
    }

    @Test
    fun malformedAndOversizedMessagesAreNotParsedOrRetained() {
        assertEquals(
            PaymentParserResult.Unrecognized,
            registry.parse("synthetic-sender", "not a payment format", 7L),
        )
        val oversized = registry.parse("synthetic-sender", "x".repeat(4097), 7L)
        assertEquals("MESSAGE_TOO_LARGE", (oversized as PaymentParserResult.ReviewRequired).reasonCode)
    }

    @Test
    fun productionRegistryParsesTheConfiguredIncomingTelebirrTemplateWithoutRetainingOtherFields() {
        val result = PaymentMessageParserRegistry.production.parse("TEST-SENDER", telebirrFixture(), 8L)
        assertTrue(result is PaymentParserResult.Parsed)
        val event = (result as PaymentParserResult.Parsed).event

        assertEquals("TEST-REF-123456", event.transactionReference)
        assertEquals("TESTREF123456", event.normalizedTransactionReference)
        assertEquals("1250.00", event.amount.toPlainString())
        assertEquals("ETB", event.currency)
        assertEquals("+251911223344", event.payerPhoneNumber)
        assertEquals(Instant.parse("2026-04-15T09:30:00Z"), event.transactionTimestampUtc)
        assertEquals(8L, event.smsReceivedAtUtc)
        assertEquals("TELEBIRR", event.provider)
        assertEquals("INCOMING", event.toGatewayPayload().transactionDirection)
        assertNull(event.recipientIdentifier)
    }

    @Test
    fun productionRegistryIgnoresOutgoingOtpBalanceAndPersonalMessages() {
        val ignoredMessages = listOf(
            "You have sent ETB 50.00 to Test Receiver. Transaction number is TEST-OUT-9." to
                PaymentParserResult.Ignored(PaymentMessageClassification.OUTGOING_PAYMENT),
            "Your current E-Money Account balance is ETB 500.00." to
                PaymentParserResult.Ignored(PaymentMessageClassification.BALANCE_NOTIFICATION),
            "Your OTP code is 123456." to
                PaymentParserResult.Ignored(PaymentMessageClassification.AUTHENTICATION_MESSAGE),
            "Hello, are we meeting today?" to PaymentParserResult.Unrecognized,
        )
        ignoredMessages.forEach { (message, expected) ->
            assertEquals(
                expected,
                PaymentMessageParserRegistry.production.parse("TEST-SENDER", message, 9L),
            )
        }
    }

    @Test
    fun queuesOnlyFullyValidatedSuccessfulIncomingEvents() {
        val wrongProvider = registry.parse(
            "synthetic-sender",
            successfulFixture().replace("provider=TELEBIRR", "provider=OTHER"),
            9L,
        )
        assertEquals("PAYMENT_FIELDS_INVALID", (wrongProvider as PaymentParserResult.ReviewRequired).reasonCode)

        val wrongDirection = registry.parse(
            "synthetic-sender",
            successfulFixture().replace("direction=INCOMING", "direction=OUTGOING"),
            9L,
        )
        assertEquals("PAYMENT_LIFECYCLE_INVALID", (wrongDirection as PaymentParserResult.ReviewRequired).reasonCode)
    }

    private fun successfulFixture(): String =
        "SYNTHETIC PAYMENT; class=SUCCESSFUL_INCOMING_PAYMENT; provider=TELEBIRR; " +
            "ref=TEST-REF-123456; normalized=TESTREF123456; amount=1,250.00; currency=ETB; " +
            "direction=INCOMING; result=SUCCESS; reversal=false; payer=٠٩١١٢٢٣٣٤٤; " +
            "recipient=TEST-ACCOUNT; time=2026-04-15 12:30"

    private fun telebirrFixture(): String = """
        Dear Test Recipient
        You have received ETB 1,250.00 from Test Sender
        (0911 223 344) on 15/04/2026 12:30:00.
        Your transaction number is TEST-REF-123456.
        Your current E-Money Account balance is ETB 5,000.00.
        To download your payment information please click this link : https://receipt.invalid/test
        Thank you for using telebirr
        Ethio telecom
    """.trimIndent()

    private class SyntheticClassifier : PaymentMessageClassifier {
        override fun classify(sender: String?, message: String): PaymentMessageClassification =
            syntheticFields(message)["class"]?.let {
                runCatching { PaymentMessageClassification.valueOf(it.uppercase()) }.getOrNull()
            } ?: PaymentMessageClassification.UNRECOGNIZED
    }

    private class SyntheticPaymentParser : PaymentMessageParser {
        override val provider = "TELEBIRR"
        override val parserVersion = "synthetic-fixture-v1"

        override fun parse(sender: String?, message: String, smsReceivedAtUtc: Long): PaymentParserResult {
            if (!message.startsWith("SYNTHETIC PAYMENT")) return PaymentParserResult.Unrecognized
            val fields = syntheticFields(message)
            val classification = fields["class"]?.let {
                runCatching { PaymentMessageClassification.valueOf(it.uppercase()) }.getOrNull()
            } ?: PaymentMessageClassification.UNRECOGNIZED

            fun required(name: String): String? = fields[name]?.takeIf(String::isNotBlank)
            val provider = required("provider") ?: return missing(classification)
            val reference = required("ref") ?: return missing(classification)
            val normalized = required("normalized") ?: return missing(classification)
            val amount = required("amount")?.let(PaymentAmountParser::parse)
                ?: return PaymentParserResult.ReviewRequired(classification, "INVALID_AMOUNT")
            val currency = required("currency") ?: return missing(classification)
            val direction = required("direction")?.let {
                runCatching { PaymentDirection.valueOf(it.uppercase()) }.getOrNull()
            } ?: return missing(classification)
            val result = required("result")?.let {
                runCatching { PaymentTransactionResult.valueOf(it.uppercase()) }.getOrNull()
            } ?: return missing(classification)
            val reversal = required("reversal")?.toBooleanStrictOrNull() ?: return missing(classification)
            val originalTimestamp = fields["time"]
            val transactionTimestamp = originalTimestamp?.let { parseSyntheticTimestamp(it) }
            if (originalTimestamp != null && transactionTimestamp == null) {
                return PaymentParserResult.ReviewRequired(classification, "INVALID_TRANSACTION_TIMESTAMP")
            }
            val payerPhone = fields["payer"]?.let(EthiopianPhoneNumberNormalizer::normalize)
            if (fields["payer"] != null && payerPhone == null) {
                return PaymentParserResult.ReviewRequired(classification, "INVALID_PAYER_PHONE")
            }

            return PaymentParserResult.Parsed(
                ParsedPaymentEvent(
                    provider = provider,
                    transactionReference = reference,
                    normalizedTransactionReference = normalized,
                    amount = amount,
                    currency = currency,
                    payerPhoneNumber = payerPhone,
                    recipientIdentifier = fields["recipient"],
                    transactionTimestampUtc = transactionTimestamp,
                    originalTransactionTimestamp = originalTimestamp,
                    direction = direction,
                    result = result,
                    isReversal = reversal,
                    classification = classification,
                    parserVersion = parserVersion,
                    smsReceivedAtUtc = smsReceivedAtUtc,
                ),
            )
        }

        private fun missing(classification: PaymentMessageClassification) =
            PaymentParserResult.ReviewRequired(classification, "REQUIRED_FIELD_MISSING")

        private fun parseSyntheticTimestamp(value: String): Instant? = runCatching {
            Instant.parse(value)
        }.getOrNull() ?: runCatching {
            java.time.LocalDateTime.parse(value, java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm"))
                .atZone(java.time.ZoneId.of("Africa/Addis_Ababa"))
                .toInstant()
        }.getOrNull()
    }

    private companion object {
        val fieldPattern = Regex("(?:^|[;|\\n])\\s*([A-Za-z]+)\\s*=\\s*([^;|\\n]*)")

        fun syntheticFields(message: String): Map<String, String> =
            fieldPattern.findAll(message).associate {
                it.groupValues[1].lowercase() to it.groupValues[2].trim()
            }
    }
}
