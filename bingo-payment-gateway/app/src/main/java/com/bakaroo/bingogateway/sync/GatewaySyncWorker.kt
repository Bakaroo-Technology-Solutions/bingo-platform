package com.bakaroo.bingogateway.sync

import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.bakaroo.bingogateway.gateway
import com.bakaroo.bingogateway.data.EventPayload
import com.bakaroo.bingogateway.data.PaymentEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class GatewaySyncWorker(appContext: android.content.Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.gateway
        val persistedConfig = container.config()
        if (persistedConfig?.environmentConflict == true
            || (persistedConfig == null && container.hasStoredConfig())) {
            container.recordDiagnostic(
                if (persistedConfig?.environmentConflict == true) {
                    "BACKEND_ENVIRONMENT_MISMATCH"
                } else {
                    "GATEWAY_CONFIGURATION_UNVERIFIED"
                },
            )
            return Result.success()
        }
        val dao = container.database.events()
        val config = persistedConfig?.takeIf { it.configured }
        if (config == null) {
            dao.blockAllEligible("GATEWAY_CONFIGURATION_UNAVAILABLE")
            container.recordDiagnostic("GATEWAY_CONFIGURATION_UNAVAILABLE")
            return Result.success()
        }

        dao.unblockAfterConfigurationRecovery()
        var processedBatches = 0
        var backendResponded = false
        while (processedBatches < MAX_BATCHES_PER_RUN) {
            val currentBatch = dao.queued(BATCH_SIZE)
            if (currentBatch.isEmpty()) break
            val payloads = mutableListOf<Pair<PaymentEvent, EventPayload>>()
            for (event in currentBatch) {
                val payload = try {
                    EventPayload.decode(container.crypto.decrypt(event.encryptedPayload))
                } catch (_: Exception) {
                    dao.reviewRequired(event.eventId, "LOCAL_EVENT_UNREADABLE")
                    container.recordDiagnostic("LOCAL_EVENT_UNREADABLE")
                    continue
                }
                if (!payload.isStructurallyValid()) {
                    dao.permanentlyInvalid(event.eventId, "LOCAL_EVENT_INVALID")
                    container.recordDiagnostic("LOCAL_EVENT_INVALID")
                    continue
                }
                if (payload.assignmentVersion < 1) {
                    dao.reviewRequired(event.eventId, "ASSIGNMENT_VERSION_MISSING")
                    container.recordDiagnostic("QUEUED_EVENT_ASSIGNMENT_UNBOUND")
                    continue
                }
                dao.retrying(event.eventId, "UPLOAD_IN_PROGRESS")
                payloads += event to payload
            }
            if (payloads.isEmpty()) {
                processedBatches++
                continue
            }

            val upload = try {
                withContext(Dispatchers.IO) { GatewayApi(config).upload(payloads) }
            } catch (failure: GatewayHttpException) {
                val code = failure.safeCode
                if (failure.safeCode == "GATEWAY_DEVICE_REVOKED") {
                    payloads.forEach { (event, _) -> dao.temporarilyBlocked(event.eventId, "CREDENTIAL_REJECTED") }
                    container.markCredentialRevoked()
                    container.recordDiagnostic("CREDENTIAL_REJECTED")
                    return Result.success()
                }
                if (failure.safeCode == "GATEWAY_DEVICE_SUSPENDED") {
                    payloads.forEach { (event, _) -> dao.temporarilyBlocked(event.eventId, "GATEWAY_DEVICE_SUSPENDED") }
                    container.recordDiagnostic("GATEWAY_DEVICE_SUSPENDED")
                    return Result.success()
                }
                if (failure.status == 408 || failure.status == 429 || failure.status in 500..599) {
                    payloads.forEach { (event, _) -> dao.retrying(event.eventId, code) }
                    container.recordDiagnostic(code)
                    return Result.retry()
                }
                payloads.forEach { (event, _) -> dao.temporarilyBlocked(event.eventId, code) }
                container.recordDiagnostic(code)
                return Result.success()
            } catch (_: Exception) {
                payloads.forEach { (event, _) -> dao.retrying(event.eventId, "NETWORK_OR_ACK_FAILURE") }
                container.recordDiagnostic("NETWORK_OR_ACK_FAILURE")
                return Result.retry()
            }

            backendResponded = true
            val now = System.currentTimeMillis()
            upload.durablyAcceptedEventIds.forEach { dao.delivered(it, now) }
            upload.permanentRejections.forEach { (eventId, code) ->
                if (isPermanentlyInvalid(code)) dao.permanentlyInvalid(eventId, code)
                else dao.reviewRequired(eventId, code)
                container.recordDiagnostic(if (isPermanentlyInvalid(code)) "EVENT_PERMANENTLY_INVALID" else "EVENT_REQUIRES_ADMIN_REVIEW")
            }
            upload.suspendedEvents.forEach { (eventId, code) ->
                dao.temporarilyBlocked(eventId, code)
                container.recordDiagnostic(code)
            }
            upload.retryableEvents.forEach { (eventId, code) -> dao.retrying(eventId, code) }
            if (upload.retryableEvents.isNotEmpty()) return Result.retry()
            processedBatches++
        }

        if (dao.queuedCount() + dao.failedCount() > 0) {
            container.recordDiagnostic("UPLOAD_BATCH_LIMIT_REACHED")
            return Result.retry()
        }
        if (backendResponded) container.recordSuccessfulSync()
        return Result.success()
    }

    private fun EventPayload.isStructurallyValid(): Boolean =
        providerReference.isNotBlank()
            && normalizedReference.isNotBlank()
            && amount.toBigDecimalOrNull()?.signum() == 1
            && currency == "ETB"
            && eventKind in setOf("PAYMENT", "REVERSAL")
            && transactionDirection in setOf("INCOMING", "OUTGOING", "UNKNOWN")
            && parserVersion.isNotBlank()
            && smsReceivedTimestampUtc > 0L

    private fun isPermanentlyInvalid(code: String): Boolean = code in setOf(
        "INVALID_EVENT", "REFERENCE_NORMALIZATION_MISMATCH", "PAYMENT_NOT_INCOMING",
        "INVALID_PAYER_PHONE", "LOCAL_EVENT_INVALID",
    )

    companion object {
        const val UPLOAD_WORK = "gateway-upload"
        const val BATCH_SIZE = 50
        const val MAX_BATCHES_PER_RUN = 4
        const val LOCAL_HISTORY_RETENTION_DAYS = 30L
    }
}
