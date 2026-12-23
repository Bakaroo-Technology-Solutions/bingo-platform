package com.bakaroo.bingogateway.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.bakaroo.bingogateway.gateway
import com.bakaroo.bingogateway.AppContainer
import com.bakaroo.bingogateway.data.PaymentEvent
import com.bakaroo.bingogateway.sync.GatewaySyncWorker
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class PaymentSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = context.gateway
        val config = app.config()?.takeIf { it.configured && it.providerConfigurationValid } ?: return
        val parserRegistry = PaymentMessageParserRegistry.telebirr(
            currency = requireNotNull(config.providerCurrency),
            providerTimezone = requireNotNull(config.providerTimezone),
            parserVersion = requireNotNull(config.supportedParserVersion),
        )
        if (!parserRegistry.hasProviderParsers) {
            app.recordDiagnostic("PROVIDER_PARSER_NOT_CONFIGURED")
            return
        }
        val messages = runCatching {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)?.toList().orEmpty()
        }.getOrNull().orEmpty()
        if (messages.isEmpty()) return
        val senders = messages.map { AppContainer.normalizeSender(it.originatingAddress) }
        val sender = senders.firstOrNull() ?: return
        if (senders.any { it != sender } || !config.acceptsSmsOriginatingAddress(sender)) return
        // Android supplies all segments of this multipart SMS in the same PDU group.
        val body = messages.joinToString("") { it.messageBody.orEmpty() }
        if (body.isBlank()) return
        val subscriptionId = intent.extras?.get(EXTRA_SUBSCRIPTION)?.let { value ->
            when (value) {
                is Long -> value
                is Int -> value.toLong()
                else -> null
            }
        }?.takeIf { it >= 0L }
        val receivedAt = messages.maxOfOrNull { it.timestampMillis }?.takeIf { it > 0 }
            ?: System.currentTimeMillis()
        val parsed = parserRegistry.parse(sender, body, receivedAt)
        val payment = when (parsed) {
            is PaymentParserResult.Parsed -> parsed.event
            is PaymentParserResult.ReviewRequired -> {
                app.recordDiagnostic(parsed.reasonCode)
                if (parsed.classification == PaymentMessageClassification.REVERSAL_OR_REFUND
                    && parsed.reasonCode == "UNSUPPORTED_REVERSAL_FORMAT") {
                    app.recordUnsupportedReversalMessage()
                }
                return
            }
            is PaymentParserResult.Ignored, PaymentParserResult.Unrecognized -> return
        }
        if (payment.classification != PaymentMessageClassification.SUCCESSFUL_INCOMING_PAYMENT) {
            app.recordDiagnostic("PAYMENT_CLASSIFICATION_NOT_INGESTIBLE")
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val fingerprint = app.crypto.fingerprint(
                    payment.stableFingerprintMaterial(
                        config.receivingBankAccountId,
                        payment.payerPhoneNumber?.let { app.crypto.fingerprint(it) },
                    ),
                )
                val subscriptionAuthorized = config.receivingAssignmentConfigured
                    && config.acceptsReceivingSubscription(subscriptionId)
                val deviceCapturedAt = System.currentTimeMillis()
                val exceptionCode = when {
                    subscriptionAuthorized -> null
                    !config.receivingAssignmentConfigured -> "RECEIVING_ASSIGNMENT_UNAVAILABLE"
                    else -> "AMBIGUOUS_RECEIVING_SIM"
                }
                val record = PaymentEvent(UUID.randomUUID().toString(), fingerprint,
                    app.crypto.encrypt(payment.toGatewayPayload().copy(
                        assignmentVersion = config.assignmentVersion,
                        deviceSubscriptionId = subscriptionId,
                        providerConfigurationVersion = config.providerConfigurationVersion,
                        deviceCapturedAtUtc = deviceCapturedAt,
                    ).encode()),
                    status = if (subscriptionAuthorized) "QUEUED" else "REVIEW_REQUIRED",
                    receivedAtUtc = deviceCapturedAt,
                    lastErrorCode = exceptionCode,
                )
                if (app.database.events().insert(record) != -1L) {
                    if (subscriptionAuthorized) {
                        val upload = OneTimeWorkRequestBuilder<GatewaySyncWorker>()
                            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                            .build()
                        WorkManager.getInstance(context).enqueueUniqueWork(
                            GatewaySyncWorker.UPLOAD_WORK,
                            ExistingWorkPolicy.APPEND_OR_REPLACE,
                            upload,
                        )
                    } else {
                        app.recordDiagnostic(exceptionCode ?: "RECEIVING_ASSIGNMENT_UNAVAILABLE")
                    }
                }
            } catch (_: Exception) {
                app.recordDiagnostic("LOCAL_EVENT_STORE_FAILED")
                android.util.Log.w("PaymentSmsReceiver", "PAYMENT_EVENT_LOCAL_STORE_FAILED")
            } finally { pending.finish() }
        }
    }

    private companion object {
        const val EXTRA_SUBSCRIPTION = "subscription"
    }
}
