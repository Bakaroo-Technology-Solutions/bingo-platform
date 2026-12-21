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
        val config = app.config()?.takeIf { it.configured } ?: return
        val parserRegistry = PaymentMessageParserRegistry.production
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
        if (senders.any { it != sender } || sender !in config.allowedSenderIds) return
        // Android supplies all segments of this multipart SMS in the same PDU group.
        val body = messages.joinToString("") { it.messageBody.orEmpty() }
        if (body.isBlank()) return
        val receivedAt = messages.maxOfOrNull { it.timestampMillis }?.takeIf { it > 0 }
            ?: System.currentTimeMillis()
        val parsed = parserRegistry.parse(sender, body, receivedAt)
        val payment = when (parsed) {
            is PaymentParserResult.Parsed -> parsed.event
            is PaymentParserResult.ReviewRequired -> {
                app.recordDiagnostic(parsed.reasonCode)
                return
            }
            is PaymentParserResult.Ignored, PaymentParserResult.Unrecognized -> return
        }
        if (payment.classification !in setOf(
                PaymentMessageClassification.SUCCESSFUL_INCOMING_PAYMENT,
                PaymentMessageClassification.REVERSAL_OR_REFUND,
            )) {
            app.recordDiagnostic("PAYMENT_CLASSIFICATION_NOT_INGESTIBLE")
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val fingerprint = app.crypto.fingerprint(payment.stableFingerprintMaterial())
                val record = PaymentEvent(UUID.randomUUID().toString(), fingerprint,
                    app.crypto.encrypt(payment.toGatewayPayload().encode()), receivedAtUtc = System.currentTimeMillis())
                if (app.database.events().insert(record) != -1L) {
                    val upload = OneTimeWorkRequestBuilder<GatewaySyncWorker>()
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                        .build()
                    WorkManager.getInstance(context).enqueueUniqueWork(
                        GatewaySyncWorker.UPLOAD_WORK,
                        ExistingWorkPolicy.APPEND_OR_REPLACE,
                        upload,
                    )
                }
            } catch (_: Exception) {
                app.recordDiagnostic("LOCAL_EVENT_STORE_FAILED")
                android.util.Log.w("PaymentSmsReceiver", "PAYMENT_EVENT_LOCAL_STORE_FAILED")
            } finally { pending.finish() }
        }
    }
}
