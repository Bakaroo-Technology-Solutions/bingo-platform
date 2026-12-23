package com.bakaroo.bingogateway

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import com.bakaroo.bingogateway.sync.GatewayHeartbeatWorker
import com.bakaroo.bingogateway.sync.GatewayRetentionWorker
import java.util.concurrent.TimeUnit

class GatewayApplication : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(android.util.Log.WARN).build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        val work = WorkManager.getInstance(this)
        val networkConstraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        work.enqueueUniquePeriodicWork(
            GatewayHeartbeatWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<GatewayHeartbeatWorker>(15, TimeUnit.MINUTES, 5, TimeUnit.MINUTES)
                .setConstraints(networkConstraints)
                .build(),
        )
        work.enqueueUniqueWork(GatewayHeartbeatWorker.WORK_NAME + "-launch",
            androidx.work.ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<GatewayHeartbeatWorker>().setConstraints(networkConstraints).build())
        // Best effort while the app process is alive; WorkManager remains the durable fallback.
        val connectivity = getSystemService(ConnectivityManager::class.java)
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: android.net.Network, capabilities: NetworkCapabilities) {
                if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return
                work.enqueueUniqueWork(GatewayHeartbeatWorker.WORK_NAME + "-reconnect",
                    androidx.work.ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<GatewayHeartbeatWorker>().setConstraints(networkConstraints).build())
            }
        })
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            GatewayRetentionWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<GatewayRetentionWorker>(1, TimeUnit.DAYS).build(),
        )
    }
}
