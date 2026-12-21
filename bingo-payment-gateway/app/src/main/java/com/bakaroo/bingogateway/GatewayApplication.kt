package com.bakaroo.bingogateway

import android.app.Application
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.bakaroo.bingogateway.sync.GatewayRetentionWorker
import com.bakaroo.bingogateway.sync.GatewaySyncWorker
import java.util.concurrent.TimeUnit

class GatewayApplication : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(android.util.Log.WARN).build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            GatewaySyncWorker.HEARTBEAT_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<GatewaySyncWorker>(6, TimeUnit.HOURS)
                .setInputData(workDataOf(GatewaySyncWorker.KEY_HEARTBEAT to true))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            GatewayRetentionWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<GatewayRetentionWorker>(1, TimeUnit.DAYS).build(),
        )
    }
}
