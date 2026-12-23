package com.bakaroo.bingogateway.sync

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.bakaroo.bingogateway.AppContainer
import com.bakaroo.bingogateway.gateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Heartbeat and assignment/configuration sync have an independent retry lane from payment uploads. */
class GatewayHeartbeatWorker(appContext: android.content.Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.gateway
        val config = container.config()?.takeIf { it.configured } ?: return Result.success()
        return try {
            val reversalCount = container.pendingUnsupportedReversalCount()
            val body = JSONObject()
                .put("applicationVersion", applicationContext.packageManager
                    .getPackageInfo(applicationContext.packageName, 0).versionName)
                .put("parserVersion", AppContainer.TELEBIRR_PARSER_VERSION)
                .put("pendingEventCount", container.database.events().activeUploadCount())
                .put("connectivity", if (AppContainer.hasValidatedInternet(applicationContext)) "ONLINE" else "UNKNOWN")
                .put("smsPermissionGranted", ContextCompat.checkSelfPermission(applicationContext,
                    Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED)
                .put("lastSuccessfulSync", container.lastSuccessfulSync())
                .put("unsupportedReversalCount", reversalCount)
                .put("reportedAtUtc", System.currentTimeMillis())
            val assignment = withContext(Dispatchers.IO) { GatewayApi(config).heartbeat(body) }
            container.applyServerSnapshot(assignment.assignmentVersion, assignment.paymentProvider,
                assignment.receivingBankAccountId, assignment.receivingSubscriptionId, assignment.singleSimAuthorized,
                assignment.providerEnabled, assignment.authorizedSmsSenderIdentifiers, assignment.currency,
                assignment.providerTimezone, assignment.supportedParserVersion, assignment.supportedParserVersions,
                assignment.providerConfigurationVersion)
            container.recordSuccessfulHeartbeat(System.currentTimeMillis())
            container.acknowledgeUnsupportedReversalCount(reversalCount)
            Result.success()
        } catch (error: GatewayHttpException) {
            if (error.safeCode == "GATEWAY_DEVICE_REVOKED") {
                container.markCredentialRevoked()
                container.recordDiagnostic("CREDENTIAL_REJECTED")
                Result.failure()
            } else if (error.safeCode == "GATEWAY_DEVICE_SUSPENDED") {
                container.recordDiagnostic("GATEWAY_DEVICE_SUSPENDED")
                Result.success()
            } else {
                container.recordDiagnostic(error.safeCode)
                if (error.status == 408 || error.status == 429 || error.status in 500..599) Result.retry()
                else Result.failure()
            }
        } catch (_: Exception) {
            container.recordDiagnostic("HEARTBEAT_OR_CONFIGURATION_SYNC_FAILED")
            Result.retry()
        }
    }

    companion object { const val WORK_NAME = "gateway-heartbeat" }
}
