package com.example

import android.app.Application
import android.content.Context
import com.example.data.local.HistoryRepository
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.PulseNetDatabase
import com.example.data.local.SettingsRepository
import com.example.data.local.pulseNetDataStore
import com.example.data.network.ConnectivityMonitor
import com.example.data.network.SpeedTestEngine
import com.example.worker.BackgroundMonitorScheduler
import java.util.concurrent.atomic.AtomicBoolean

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val database: PulseNetDatabase by lazy { PulseNetDatabase.getInstance(appContext) }
    val historyRepository: HistoryRepository by lazy { HistoryRepository(database.speedTestDao()) }
    val networkHealthRepository: NetworkHealthRepository by lazy {
        NetworkHealthRepository(database.networkHealthDao())
    }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext.pulseNetDataStore) }
    val connectivityMonitor: ConnectivityMonitor by lazy { ConnectivityMonitor(appContext) }
    val speedTestEngine: SpeedTestEngine by lazy { SpeedTestEngine() }
    val backgroundMonitorScheduler: BackgroundMonitorScheduler by lazy {
        BackgroundMonitorScheduler(appContext)
    }
    val isForegroundTestRunning = AtomicBoolean(false)
}

class PulseNetApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Ensure periodic background Wi-Fi connectivity & health monitoring is registered
        runCatching {
            container.backgroundMonitorScheduler.ensureWifiHealthMonitorScheduled()
        }
    }
}
