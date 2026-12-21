package com.bakaroo.bingogateway.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.bakaroo.bingogateway.gateway
import java.util.concurrent.TimeUnit

class GatewayRetentionWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(
            GatewaySyncWorker.LOCAL_HISTORY_RETENTION_DAYS,
        )
        applicationContext.gateway.database.events().pruneDeliveredBefore(cutoff)
        Result.success()
    } catch (_: Exception) {
        applicationContext.gateway.recordDiagnostic("LOCAL_RETENTION_CLEANUP_FAILED")
        Result.retry()
    }

    companion object {
        const val WORK_NAME = "gateway-local-retention"
    }
}
