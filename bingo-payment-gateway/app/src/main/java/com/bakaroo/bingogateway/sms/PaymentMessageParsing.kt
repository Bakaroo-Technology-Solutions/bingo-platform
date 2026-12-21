package com.bakaroo.bingogateway.sms

import com.bakaroo.bingogateway.data.EventPayload
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

enum class PaymentMessageClassification {
    SUCCESSFUL_INCOMING_PAYMENT,
    OUTGOING_PAYMENT,
    FAILED_PAYMENT,
    PENDING_PAYMENT,
    REVERSAL_OR_REFUND,
    BALANCE_NOTIFICATION,
    AUTHENTICATION_MESSAGE,
    PROMOTIONAL_MESSAGE,
    UNRECOGNIZED,
}

enum class PaymentDirection { INCOMING, OUTGOING, UNKNOWN }

enum class PaymentTransactionResult { SUCCESS, FAILED, PENDING, REVERSED, UNKNOWN }

data class ParsedPaymentEvent(
    val provider: String,
    val transactionReference: String,
    val normalizedTransactionReference: String,
    val amount: BigDecimal,
    val currency: String,
    val payerPhoneNumber: String?,
    val recipientIdentifier: String?,
    val transactionTimestampUtc: Instant?,
    val originalTransactionTimestamp: String?,
    val direction: PaymentDirection,
    val result: PaymentTransactionResult,
    val isReversal: Boolean,
    val classification: PaymentMessageClassification,
    val parserVersion: String,
    val smsReceivedAtUtc: Long,
) {
    fun stableFingerprintMaterial(receivingAccountId: Long? = null): String =
        listOf(
            provider.trim().uppercase(Locale.ROOT),
            receivingAccountId?.toString().orEmpty(),
            normalizedTransactionReference,
            amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
            currency.uppercase(Locale.ROOT),
            classification.name,
        ).joinToString("|")

    fun toGatewayPayload(): EventPayload {
        val successfulPayment = classification == PaymentMessageClassification.SUCCESSFUL_INCOMING_PAYMENT
            && direction == PaymentDirection.INCOMING
            && result == PaymentTransactionResult.SUCCESS
            && !isReversal
        val reversal = classification == PaymentMessageClassification.REVERSAL_OR_REFUND
            && result == PaymentTransactionResult.REVERSED
            && isReversal
        require(successfulPayment || reversal)
        return EventPayload(
            providerReference = transactionReference,
            normalizedReference = normalizedTransactionReference,
            amount = amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
            currency = currency,
            providerTimestampUtc = transactionTimestampUtc?.toEpochMilli(),
            smsReceivedTimestampUtc = smsReceivedAtUtc,
            parserVersion = parserVersion,
            eventKind = if (reversal) "REVERSAL" else "PAYMENT",
            transactionDirection = direction.name,
            payerPhoneNumber = payerPhoneNumber,
        )
    }
}

sealed interface PaymentParserResult {
    data class Parsed(val event: ParsedPaymentEvent) : PaymentParserResult
    data class ReviewRequired(
        val classification: PaymentMessageClassification,
        val reasonCode: String,
    ) : PaymentParserResult
    data class Ignored(val classification: PaymentMessageClassification) : PaymentParserResult
    data object Unrecognized : PaymentParserResult
}

fun interface PaymentMessageClassifier {
    fun classify(sender: String?, message: String): PaymentMessageClassification
}

interface PaymentMessageParser {
    val provider: String
    val parserVersion: String

    fun parse(sender: String?, message: String, smsReceivedAtUtc: Long): PaymentParserResult
}

class PaymentMessageParserRegistry(
    private val parsers: List<PaymentMessageParser>,
    private val classifier: PaymentMessageClassifier,
) {
    val hasProviderParsers: Boolean
        get() = parsers.isNotEmpty()

    fun parse(sender: String?, message: String, smsReceivedAtUtc: Long): PaymentParserResult {
        if (message.length > MAX_MESSAGE_CHARACTERS) {
            return PaymentParserResult.ReviewRequired(
                PaymentMessageClassification.UNRECOGNIZED,
                "MESSAGE_TOO_LARGE",
            )
        }

        val classification = classifier.classify(sender, message)
        if (classification in IGNORED_CLASSIFICATIONS) {
            return PaymentParserResult.Ignored(classification)
        }

        parsers.forEach { parser ->
            when (val result = parser.parse(sender, message, smsReceivedAtUtc)) {
                is PaymentParserResult.Parsed -> return validate(result.event, parser)
                is PaymentParserResult.ReviewRequired -> return result
                is PaymentParserResult.Ignored -> return result
                PaymentParserResult.Unrecognized -> Unit
            }
        }

        return if (classification in PAYMENT_CANDIDATE_CLASSIFICATIONS) {
            PaymentParserResult.ReviewRequired(classification, "PROVIDER_PARSER_UNAVAILABLE")
        } else {
            PaymentParserResult.Unrecognized
        }
    }

    private fun validate(event: ParsedPaymentEvent, parser: PaymentMessageParser): PaymentParserResult {
        val classification = event.classification
        if (classification !in PAYMENT_CANDIDATE_CLASSIFICATIONS) {
            return PaymentParserResult.Ignored(classification)
        }
        if (event.provider.isBlank() || !event.provider.equals(parser.provider, ignoreCase = true)
            || event.parserVersion != parser.parserVersion || event.parserVersion.length > 64
            || !isSafeReference(event.transactionReference)
            || !isSafeReference(event.normalizedTransactionReference)
            || event.amount.signum() <= 0 || event.amount.precision() > MAX_AMOUNT_PRECISION
            || runCatching { event.amount.setScale(2, RoundingMode.UNNECESSARY) }.isFailure
            || !CURRENCY_CODE.matches(event.currency)
        ) {
            return PaymentParserResult.ReviewRequired(classification, "PAYMENT_FIELDS_INVALID")
        }

        val validLifecycle = when (classification) {
            PaymentMessageClassification.SUCCESSFUL_INCOMING_PAYMENT ->
                event.direction == PaymentDirection.INCOMING
                    && event.result == PaymentTransactionResult.SUCCESS
                    && !event.isReversal
            PaymentMessageClassification.REVERSAL_OR_REFUND ->
                event.result == PaymentTransactionResult.REVERSED && event.isReversal
            else -> false
        }
        return if (validLifecycle) PaymentParserResult.Parsed(event)
        else PaymentParserResult.ReviewRequired(classification, "PAYMENT_LIFECYCLE_INVALID")
    }

    private fun isSafeReference(value: String): Boolean =
        value.isNotBlank() && value.length <= MAX_REFERENCE_CHARACTERS
            && value.none(Char::isISOControl)

    companion object {
        const val MAX_MESSAGE_CHARACTERS = 4096
        private const val MAX_REFERENCE_CHARACTERS = 128
        private const val MAX_AMOUNT_PRECISION = 12
        private val CURRENCY_CODE = Regex("[A-Z]{3}")
        private val PAYMENT_CANDIDATE_CLASSIFICATIONS = setOf(
            PaymentMessageClassification.SUCCESSFUL_INCOMING_PAYMENT,
            PaymentMessageClassification.REVERSAL_OR_REFUND,
        )
        private val IGNORED_CLASSIFICATIONS = setOf(
            PaymentMessageClassification.OUTGOING_PAYMENT,
            PaymentMessageClassification.FAILED_PAYMENT,
            PaymentMessageClassification.PENDING_PAYMENT,
            PaymentMessageClassification.REVERSAL_OR_REFUND,
            PaymentMessageClassification.BALANCE_NOTIFICATION,
            PaymentMessageClassification.AUTHENTICATION_MESSAGE,
            PaymentMessageClassification.PROMOTIONAL_MESSAGE,
        )

        val production = PaymentMessageParserRegistry(
            parsers = listOf(TelebirrIncomingSmsParser()),
            classifier = TelebirrPaymentMessageClassifier(),
        )

        fun telebirr(currency: String, providerTimezone: String, parserVersion: String) =
            PaymentMessageParserRegistry(
                parsers = listOf(TelebirrIncomingSmsParser(currency, providerTimezone, parserVersion)),
                classifier = TelebirrPaymentMessageClassifier(),
            )
    }
}

class TelebirrPaymentMessageClassifier : PaymentMessageClassifier {
    override fun classify(sender: String?, message: String): PaymentMessageClassification {
        val normalized = message.lowercase(Locale.ROOT)
        return when {
            OTP_MARKERS.any(normalized::contains) -> PaymentMessageClassification.AUTHENTICATION_MESSAGE
            FAILURE_MARKERS.any(normalized::contains) -> PaymentMessageClassification.FAILED_PAYMENT
            REVERSAL_MARKERS.any(normalized::contains) -> PaymentMessageClassification.REVERSAL_OR_REFUND
            OUTGOING_MARKERS.any(normalized::contains) -> PaymentMessageClassification.OUTGOING_PAYMENT
            PROMOTIONAL_MARKERS.any(normalized::contains) -> PaymentMessageClassification.PROMOTIONAL_MESSAGE
            "you have received etb" in normalized ->
                PaymentMessageClassification.SUCCESSFUL_INCOMING_PAYMENT
            "e-money account balance" in normalized || "available balance" in normalized ->
                PaymentMessageClassification.BALANCE_NOTIFICATION
            else -> PaymentMessageClassification.UNRECOGNIZED
        }
    }

    private companion object {
        val OTP_MARKERS = listOf("otp", "one-time password", "verification code")
        val OUTGOING_MARKERS = listOf(
            "you have transferred etb", "you have sent etb", "you sent etb", "payment sent",
        )
        val FAILURE_MARKERS = listOf("transaction failed", "payment failed", "transaction declined")
        val REVERSAL_MARKERS = listOf("transaction reversed", "payment reversed", "reversal", "refund")
        val PROMOTIONAL_MARKERS = listOf("promotional", "promotion", "special offer", "bonus offer")
    }
}

class TelebirrIncomingSmsParser(
    private val currency: String = "ETB",
    private val providerTimezone: String = "Africa/Addis_Ababa",
    override val parserVersion: String = "telebirr-incoming-template-v2",
) : PaymentMessageParser {
    override val provider = "TELEBIRR"

    override fun parse(sender: String?, message: String, smsReceivedAtUtc: Long): PaymentParserResult {
        if (!message.trimStart().startsWith("Dear", ignoreCase = true)) {
            return PaymentParserResult.Unrecognized
        }
        val classification = PaymentMessageClassification.SUCCESSFUL_INCOMING_PAYMENT
        val description = PAYMENT_DESCRIPTION.find(message) ?: return PaymentParserResult.Unrecognized
        val referenceMatch = TRANSACTION_REFERENCE.find(message)
            ?: return PaymentParserResult.ReviewRequired(classification, "REQUIRED_FIELD_MISSING")
        val amount = PaymentAmountParser.parse(description.groups["amount"]!!.value)
            ?: return PaymentParserResult.ReviewRequired(classification, "INVALID_AMOUNT")
        val rawPhone = description.groups["phone"]!!.value.trim()
        val payerPhone = if (rawPhone.any { it in MASK_CHARACTERS }) {
            MaskedPhoneNumber.parse(rawPhone)?.canonical
        } else {
            EthiopianPhoneNumberNormalizer.normalize(rawPhone)
        }
            ?: return PaymentParserResult.ReviewRequired(classification, "INVALID_PAYER_PHONE")
        val originalTimestamp = description.groups["timestamp"]!!.value
        val timezone = runCatching { ZoneId.of(providerTimezone) }.getOrNull()
            ?: return PaymentParserResult.ReviewRequired(classification, "PROVIDER_CONFIGURATION_INVALID")
        val timestamp = runCatching {
            LocalDateTime.parse(originalTimestamp, TRANSACTION_TIME_FORMATTER)
                .atZone(timezone)
                .toInstant()
        }.getOrNull() ?: return PaymentParserResult.ReviewRequired(
            classification,
            "INVALID_TRANSACTION_TIMESTAMP",
        )
        val reference = referenceMatch.groups["reference"]!!.value
            .trim()
            .trimEnd('.', ',', ';', ':')
        val normalizedReference = reference.uppercase(Locale.ROOT).filter(Char::isLetterOrDigit)
        if (reference.isBlank() || reference.length > MAX_REFERENCE_LENGTH || normalizedReference.isBlank()) {
            return PaymentParserResult.ReviewRequired(classification, "INVALID_TRANSACTION_REFERENCE")
        }

        return PaymentParserResult.Parsed(
            ParsedPaymentEvent(
                provider = provider,
                transactionReference = reference,
                normalizedTransactionReference = normalizedReference,
                amount = amount,
                currency = currency,
                payerPhoneNumber = payerPhone,
                recipientIdentifier = null,
                transactionTimestampUtc = timestamp,
                originalTransactionTimestamp = originalTimestamp,
                direction = PaymentDirection.INCOMING,
                result = PaymentTransactionResult.SUCCESS,
                isReversal = false,
                classification = classification,
                parserVersion = parserVersion,
                smsReceivedAtUtc = smsReceivedAtUtc,
            ),
        )
    }

    private companion object {
        const val MAX_REFERENCE_LENGTH = 128
        val MASK_CHARACTERS = setOf('*', 'x', 'X', '•')
        val TRANSACTION_TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm:ss", Locale.ROOT)
                .withResolverStyle(ResolverStyle.STRICT)
        val PAYMENT_DESCRIPTION = Regex(
            """(?is)\bYou\s+have\s+received\s+ETB\s+(?<amount>[\p{Nd},]+(?:\.[\p{Nd}]{1,2})?)\s+from\s+.+?\s*\(\s*(?<phone>[^()\r\n]+?)\s*\)\s*on\s+(?<timestamp>\d{2}/\d{2}/\d{4}\s+\d{2}:\d{2}:\d{2})\s*[.!]?""",
        )
        val TRANSACTION_REFERENCE = Regex(
            """(?im)^\s*Your\s+transaction\s+number\s+is\s*[:=]?\s*(?<reference>[^\r\n]+?)\s*$""",
        )
    }
}

object PaymentAmountParser {
    private val syntax = Regex("(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\\.[0-9]{1,2})?")

    fun parse(raw: String): BigDecimal? {
        if (raw.length > 32) return null
        val trimmed = raw.trim { Character.isWhitespace(it) || Character.isSpaceChar(it) }
        val asciiDigits = buildString(trimmed.length) {
            trimmed.forEach { char ->
                val digit = Character.digit(char, 10)
                append(if (digit >= 0) ('0'.code + digit).toChar() else char)
            }
        }
        if (!syntax.matches(asciiDigits)) return null

        val amount = asciiDigits.replace(",", "").toBigDecimalOrNull() ?: return null
        val scaled = runCatching { amount.setScale(2, RoundingMode.UNNECESSARY) }.getOrNull() ?: return null
        return scaled.takeIf { it.signum() > 0 && it.precision() <= 12 }
    }
}

object EthiopianPhoneNumberNormalizer {
    fun normalize(raw: String): String? {
        if (raw.length > 40) return null
        val firstNonSeparator = raw.indexOfFirst {
            !Character.isWhitespace(it) && !Character.isSpaceChar(it)
        }
        val digits = buildString {
            raw.forEachIndexed { index, char ->
                val digit = Character.digit(char, 10)
                when {
                    digit >= 0 -> append(('0'.code + digit).toChar())
                    char == '+' && index == firstNonSeparator -> Unit
                    char.isWhitespace() || Character.isSpaceChar(char)
                        || char in setOf('-', '(', ')', '.') -> Unit
                    else -> return null
                }
            }
        }
        val national = when {
            digits.length == 10 && digits.startsWith('0') -> digits.drop(1)
            digits.length == 12 && digits.startsWith("251") -> digits.drop(3)
            digits.length == 14 && digits.startsWith("00251") -> digits.drop(5)
            else -> return null
        }
        if (national.length != 9 || national.first() !in setOf('7', '9')) return null
        return "+251$national"
    }
}

data class MaskedPhoneNumber(
    val visiblePrefix: String,
    val maskedPortion: String,
    val visibleSuffix: String,
) {
    val canonical: String
        get() = "$visiblePrefix$maskedPortion$visibleSuffix"

    fun isConsistentWith(normalizedPhoneNumber: String): Boolean =
        normalizedPhoneNumber.startsWith(visiblePrefix)
            && normalizedPhoneNumber.endsWith(visibleSuffix)
            && normalizedPhoneNumber.length >= visiblePrefix.length + visibleSuffix.length + maskedPortion.length

    companion object {
        private val structure = Regex("""^([0-9]{2,6})([*xX•]{1,12})([0-9]{2,6})$""")

        fun parse(raw: String): MaskedPhoneNumber? {
            if (raw.length > 40) return null
            val compact = buildString {
                raw.forEach { char ->
                    val digit = Character.digit(char, 10)
                    when {
                        digit >= 0 -> append(('0'.code + digit).toChar())
                        char in setOf('*', 'x', 'X', '•') -> append(char)
                        char == '+' || char.isWhitespace() || Character.isSpaceChar(char)
                            || char in setOf('-', '(', ')', '.') -> Unit
                        else -> return null
                    }
                }
            }
            val match = structure.matchEntire(compact) ?: return null
            return MaskedPhoneNumber(match.groupValues[1], match.groupValues[2], match.groupValues[3])
        }
    }
}
