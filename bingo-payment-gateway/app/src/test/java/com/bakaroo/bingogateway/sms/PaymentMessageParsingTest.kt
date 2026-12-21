package com.bakaroo.bingogateway.sms

import com.bakaroo.bingogateway.AppContainer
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
    fun ignoresReversalMessagesInsteadOfTreatingThemAsIncomingPayments() {
        val reversal = successfulFixture()
            .replace("SUCCESSFUL_INCOMING_PAYMENT", "REVERSAL_OR_REFUND")
            .replace("result=SUCCESS", "result=REVERSED")
            .replace("reversal=false", "reversal=true")
        assertEquals(
            PaymentParserResult.Ignored(PaymentMessageClassification.REVERSAL_OR_REFUND),
            registry.parse("synthetic-sender", reversal, 5L),
        )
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
        val result = PaymentMessageParserRegistry.production.parse("127", telebirrFixture(), 8L)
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
    fun parsesActualMaskedIncomingTransferWithoutRequiringBalanceOrReceiptLink() {
        val message = """
            Dear TEST RECIPIENT
            You have received ETB 10,000.00 from test sender
            (2519****2426)  on 20/12/2026 18:10:49.
            Your transaction number is TEST000002.
            Thank you for using telebirr
            Ethio telecom
        """.trimIndent()
        val result = PaymentMessageParserRegistry.production.parse("127", message, 13L)
        assertTrue(result.toString(), result is PaymentParserResult.Parsed)
        val parsed = result as PaymentParserResult.Parsed

        assertEquals("TEST000002", parsed.event.transactionReference)
        assertEquals("TEST000002", parsed.event.normalizedTransactionReference)
        assertEquals("10000.00", parsed.event.amount.toPlainString())
        assertEquals("2519****2426", parsed.event.payerPhoneNumber)
        assertEquals(Instant.parse("2026-12-20T15:10:49Z"), parsed.event.transactionTimestampUtc)
        assertFalse(parsed.event.stableFingerprintMaterial().contains("TEST RECIPIENT"))
    }

    @Test
    fun parsesDescriptionAmountOnlyAndValidatesThousandsSeparators() {
        val amounts = listOf(
            "150.00" to "150.00",
            "1,000.00" to "1000.00",
            "10,000.00" to "10000.00",
            "100,000.50" to "100000.50",
            "1,000,000.00" to "1000000.00",
        )
        amounts.forEach { (raw, expected) ->
            val message = telebirrFixture()
                .replace("1,250.00", raw)
                .replace("5,000.00", "999,999.99")
                .replace("https://receipt.invalid/test", "")
            val parsed = PaymentMessageParserRegistry.production.parse("127", message, 14L)
                as PaymentParserResult.Parsed
            assertEquals(expected, parsed.event.amount.toPlainString())
        }

        val malformed = PaymentMessageParserRegistry.production.parse(
            "127",
            telebirrFixture().replace("1,250.00", "12,34.00"),
            15L,
        )
        assertEquals("INVALID_AMOUNT", (malformed as PaymentParserResult.ReviewRequired).reasonCode)
    }

    @Test
    fun parsesMaskedPhoneComponentsAndRejectsAnInconsistentMask() {
        val masked = MaskedPhoneNumber.parse("2519 **** 2426")!!
        assertEquals("2519", masked.visiblePrefix)
        assertEquals("****", masked.maskedPortion)
        assertEquals("2426", masked.visibleSuffix)
        assertTrue(masked.isConsistentWith("251912342426"))
        assertFalse(masked.isConsistentWith("251912342427"))
        assertNull(MaskedPhoneNumber.parse("2519****"))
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
    fun pairedSyntheticOutgoingAndIncomingMessagesKeepDirectionAndTimestampDistinct() {
        val incoming = """
            Dear TEST RECIPIENT
            You have received ETB 150.00 from TEST SENDER
            (251911111111) on 20/12/2026 18:58:54.
            Your transaction number is TEST000001.
            Your current E-Money Account balance is ETB 5000.00.
            Thank you for using telebirr
            Ethio telecom
        """.trimIndent()
        val outgoing = """
            Dear TEST SENDER
            You have transferred ETB 150.00 to TEST RECIPIENT
            (2519****8787) on 20/12/2026 18:58:54.
            Your transaction number is TEST000001.
            The service fee is ETB 1.74 and 15% VAT on the service fee is ETB 0.26.
            Your current E-Money Account balance is ETB 212.83.
            Thank you for using telebirr
            Ethio telecom
        """.trimIndent()

        val parsedIncoming = PaymentMessageParserRegistry.production.parse("127", incoming, 16L)
            as PaymentParserResult.Parsed
        assertEquals("150.00", parsedIncoming.event.amount.toPlainString())
        assertEquals("ETB", parsedIncoming.event.currency)
        assertEquals("TEST000001", parsedIncoming.event.transactionReference)
        assertEquals("+251911111111", parsedIncoming.event.payerPhoneNumber)
        assertEquals(Instant.parse("2026-12-20T15:58:54Z"), parsedIncoming.event.transactionTimestampUtc)

        assertEquals(
            PaymentParserResult.Ignored(PaymentMessageClassification.OUTGOING_PAYMENT),
            PaymentMessageParserRegistry.production.parse("127", outgoing, 17L),
        )
    }

    @Test
    fun productionRegistryClassifiesOutgoingFailureReversalOtpAndPromotionalMessagesAsIgnored() {
        val cases = listOf(
            "Dear Test Sender\nYou have transferred ETB 50.00 to Test Receiver" to
                PaymentMessageClassification.OUTGOING_PAYMENT,
            "Your transaction failed. Reference TEST-FAIL-1" to
                PaymentMessageClassification.FAILED_PAYMENT,
            "Transaction reversed for TEST-REV-1" to
                PaymentMessageClassification.REVERSAL_OR_REFUND,
            "Your verification code is 123456" to
                PaymentMessageClassification.AUTHENTICATION_MESSAGE,
            "Promotional offer: bonus ETB 50" to
                PaymentMessageClassification.PROMOTIONAL_MESSAGE,
        )

        cases.forEach { (message, classification) ->
            assertEquals(
                PaymentParserResult.Ignored(classification),
                PaymentMessageParserRegistry.production.parse("127", message, 10L),
            )
        }
    }

    @Test
    fun malformedIncomingPaymentIsNeverAcceptedAndUsesConfiguredProviderTimezone() {
        val malformed = PaymentMessageParserRegistry.production.parse(
            "127",
            telebirrFixture().replace("15/04/2026 12:30:00", "31/02/2026 12:30:00"),
            11L,
        )
        assertEquals(
            "INVALID_TRANSACTION_TIMESTAMP",
            (malformed as PaymentParserResult.ReviewRequired).reasonCode,
        )

        val utc = PaymentMessageParserRegistry.telebirr(
            "ETB",
            "UTC",
            AppContainer.TELEBIRR_PARSER_VERSION,
        ).parse("127", telebirrFixture(), 11L) as PaymentParserResult.Parsed
        assertEquals(Instant.parse("2026-04-15T12:30:00Z"), utc.event.transactionTimestampUtc)
        assertEquals(AppContainer.TELEBIRR_PARSER_VERSION, utc.event.parserVersion)
    }

    @Test
    fun concatenatedProviderSmsPartsParseWhenRequiredFieldsAreAssembled() {
        val fixture = telebirrFixture()
        val split = fixture.length / 2
        val parts = listOf(fixture.substring(0, split), fixture.substring(split))
        val complete = PaymentMessageParserRegistry.production.parse("127", parts.joinToString(""), 12L)
        assertTrue(complete.toString(), complete is PaymentParserResult.Parsed)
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
