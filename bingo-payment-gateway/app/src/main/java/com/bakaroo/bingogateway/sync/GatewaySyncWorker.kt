package com.bakaroo.bingogateway.sync

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.bakaroo.bingogateway.gateway
import com.bakaroo.bingogateway.data.EventPayload
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class GatewaySyncWorker(appContext: android.content.Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.gateway
        val dao = container.database.events()
        val config = container.config()?.takeIf { it.configured } ?: return Result.success()
        var currentBatch = emptyList<com.bakaroo.bingogateway.data.PaymentEvent>()
        return try {
            dao.pruneDeliveredBefore(
                System.currentTimeMillis() - TimeUnit.DAYS.toMillis(LOCAL_HISTORY_RETENTION_DAYS),
            )
            var processedBatches = 0
            while (processedBatches < MAX_BATCHES_PER_RUN) {
                currentBatch = dao.queued(BATCH_SIZE)
                if (currentBatch.isEmpty()) break
                val payloads = mutableListOf<Pair<com.bakaroo.bingogateway.data.PaymentEvent, EventPayload>>()
                for (event in currentBatch) {
                    val payload = try {
                        EventPayload.decode(container.crypto.decrypt(event.encryptedPayload))
                    } catch (_: Exception) {
                        dao.failedAttempt(event.eventId, "EVENT_DECRYPTION_FAILED")
                        container.recordDiagnostic("EVENT_DECRYPTION_FAILED")
                        return Result.failure()
                    }
                    if (payload.assignmentVersion < 1) {
                        dao.reviewRequired(event.eventId, "ASSIGNMENT_VERSION_MISSING")
                        container.recordDiagnostic("QUEUED_EVENT_ASSIGNMENT_UNBOUND")
                        continue
                    }
                    payloads += event to payload
                }
                if (payloads.isEmpty()) {
                    processedBatches++
                    continue
                }
                val upload = withContext(Dispatchers.IO) { GatewayApi(config).upload(payloads) }
                val now = System.currentTimeMillis()
                payloads.map { it.first }.filter { it.eventId in upload.durablyAcceptedEventIds }
                    .forEach { dao.delivered(it.eventId, now) }
                upload.permanentRejections.forEach { (eventId, code) ->
                    dao.reviewRequired(eventId, code)
                    container.recordDiagnostic("EVENT_REQUIRES_ADMIN_REVIEW")
                }
                if (upload.durablyAcceptedEventIds.isNotEmpty()
                    && payloads.all { it.first.eventId in upload.durablyAcceptedEventIds }) {
                    container.recordSuccessfulSync(now)
                }
                val unresolved = payloads.map { it.first }
                    .filter { it.eventId !in upload.durablyAcceptedEventIds
                        && it.eventId !in upload.permanentRejections }
                unresolved.forEach {
                    dao.failedAttempt(it.eventId, "GATEWAY_ACK_PENDING")
                }
                if (unresolved.isNotEmpty()) {
                    container.recordDiagnostic("GATEWAY_ACK_PENDING")
                    return Result.retry()
                }
                processedBatches++
            }
            if (dao.queuedCount() > 0) {
                container.recordDiagnostic("UPLOAD_BATCH_LIMIT_REACHED")
                return Result.retry()
            }
            if (inputData.getBoolean(KEY_HEARTBEAT, false)) {
                val body = heartbeat(container)
                val assignment = withContext(Dispatchers.IO) { GatewayApi(config).heartbeat(body) }
                container.applyServerAssignment(
                    assignment.assignmentVersion,
                    assignment.paymentProvider,
                    assignment.receivingBankAccountId,
                    assignment.receivingSubscriptionId,
                    assignment.singleSimAuthorized,
                )
                container.applyServerProviderConfiguration(
                    assignment.providerEnabled,
                    assignment.authorizedSmsSenderIdentifiers,
                    assignment.currency,
                    assignment.providerTimezone,
                    assignment.supportedParserVersion,
                    assignment.providerConfigurationVersion,
                )
                val heartbeatAt = System.currentTimeMillis()
                container.recordSuccessfulHeartbeat(heartbeatAt)
                container.recordSuccessfulSync(heartbeatAt)
            }
            Result.success()
        } catch (e: GatewayHttpException) {
            val credentialRejected = e.status == 401 || e.status == 403
            val code = if (credentialRejected) "CREDENTIAL_REJECTED" else e.safeCode
            currentBatch.forEach { dao.failedAttempt(it.eventId, code) }
            if (credentialRejected) container.markCredentialRevoked()
            container.recordDiagnostic(code)
            val retryableStatus = e.status == 408 || e.status == 429 || e.status in 500..599
            if (credentialRejected || !retryableStatus) {
                Result.success()
            } else {
                Result.retry()
            }
        } catch (_: Exception) {
            currentBatch.forEach { dao.failedAttempt(it.eventId, "NETWORK_OR_STORAGE_FAILURE") }
            container.recordDiagnostic("NETWORK_OR_STORAGE_FAILURE")
            return Result.retry()
        }
    }

    private suspend fun heartbeat(container: com.bakaroo.bingogateway.AppContainer): JSONObject {
        val connected = com.bakaroo.bingogateway.AppContainer.hasValidatedInternet(applicationContext)
        return JSONObject().put("applicationVersion", applicationContext.packageManager.getPackageInfo(applicationContext.packageName, 0).versionName)
            .put("queueSize", container.database.events().queuedCount()).put("connectivity", if (connected) "ONLINE" else "OFFLINE")
            .put("smsPermissionGranted", ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED)
            .put("lastSuccessfulSync", container.lastSuccessfulSync())
            .put("reportedAtUtc", System.currentTimeMillis())
    }

    companion object {
        const val HEARTBEAT_WORK = "gateway-heartbeat"
        const val KEY_HEARTBEAT = "heartbeat"
        const val UPLOAD_WORK = "gateway-upload"
        const val BATCH_SIZE = 50
        const val MAX_BATCHES_PER_RUN = 4
        const val LOCAL_HISTORY_RETENTION_DAYS = 30L
    }
}
