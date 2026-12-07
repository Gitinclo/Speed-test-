package com.example

import android.app.Application
import android.content.Context
import com.example.data.ai.AiCopilotRepository
import com.example.data.ai.FirebaseAiCopilotRepository
import com.example.data.cloud.CloudControlPlaneClient
import com.example.data.cloud.CloudSyncPreferencesRepository
import com.example.data.cloud.pulseNetCloudSyncDataStore
import com.example.data.integrations.IntegrationsRepository
import com.example.data.integrations.pulseNetIntegrationsDataStore
import com.example.data.local.DecisionEvaluationRepository
import com.example.data.local.HistoryRepository
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.PulseNetDatabase
import com.example.data.local.SettingsRepository
import com.example.data.local.pulseNetDataStore
import com.example.data.network.ConnectivityMonitor
import com.example.data.network.LatencyTracker
import com.example.data.network.NetworkDiagnosticsEngine
import com.example.data.network.SpeedTestEngine
import com.example.data.subscription.GuardrailQuotaRepository
import com.example.data.subscription.PlayBillingClientManager
import com.example.data.subscription.SubscriptionRepository
import com.example.data.subscription.pulseNetGuardrailQuotaDataStore
import com.example.data.subscription.pulseNetSubscriptionDataStore
import com.example.data.system.MemoryAndStorageOptimizer
import com.example.domain.security.TelemetryIntegritySigner
import com.example.worker.BackgroundMonitorScheduler
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val database: PulseNetDatabase by lazy { PulseNetDatabase.getInstance(appContext) }
    val historyRepository: HistoryRepository by lazy { HistoryRepository(database.speedTestDao()) }
    val networkHealthRepository: NetworkHealthRepository by lazy {
        NetworkHealthRepository(database.networkHealthDao())
    }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext.pulseNetDataStore) }
    val backgroundMonitorScheduler: BackgroundMonitorScheduler by lazy {
        BackgroundMonitorScheduler(appContext)
    }
    val guardrailQuotaRepository: GuardrailQuotaRepository by lazy {
        GuardrailQuotaRepository(appContext.pulseNetGuardrailQuotaDataStore)
    }
    val telemetryIntegritySigner: TelemetryIntegritySigner by lazy {
        TelemetryIntegritySigner.forContext(appContext)
    }
    val subscriptionRepository: SubscriptionRepository by lazy {
        SubscriptionRepository(
            dataStore = appContext.pulseNetSubscriptionDataStore,
            billingAuditDao = database.billingAuditLedgerDao(),
            onProAccessLost = { backgroundMonitorScheduler.cancelScheduledSpeedMonitor() }
        )
    }
    val playBillingClientManager: PlayBillingClientManager by lazy {
        PlayBillingClientManager(appContext, subscriptionRepository)
    }
    val connectivityMonitor: ConnectivityMonitor by lazy { ConnectivityMonitor(appContext) }
    val devicePowerRuntimeInspector: com.example.data.network.DevicePowerRuntimeInspector by lazy {
        com.example.data.network.DevicePowerRuntimeInspector(appContext)
    }
    val okHttpClient: OkHttpClient by lazy { SpeedTestEngine.defaultOkHttpClient() }
    val cloudSyncPreferencesRepository: CloudSyncPreferencesRepository by lazy {
        CloudSyncPreferencesRepository(appContext.pulseNetCloudSyncDataStore)
    }
    val cloudControlPlaneClient: CloudControlPlaneClient by lazy {
        CloudControlPlaneClient(
            okHttpClient = okHttpClient,
            signer = telemetryIntegritySigner
        )
    }
    val integrationsRepository: IntegrationsRepository by lazy {
        IntegrationsRepository(
            dataStore = appContext.pulseNetIntegrationsDataStore,
            auditLedgerDao = database.integrationAuditLedgerDao(),
            subscriptionRepository = subscriptionRepository,
            integritySigner = telemetryIntegritySigner,
            okHttpClient = okHttpClient
        )
    }
    val latencyTracker: LatencyTracker by lazy { LatencyTracker(okHttpClient = okHttpClient) }
    private val speedTestEngineLazy = lazy {
        SpeedTestEngine(okHttpClient = okHttpClient, latencyTracker = latencyTracker)
    }
    val speedTestEngine: SpeedTestEngine by speedTestEngineLazy
    val memoryAndStorageOptimizer: MemoryAndStorageOptimizer by lazy {
        MemoryAndStorageOptimizer(
            context = appContext,
            databaseProvider = { database },
            speedTestEngineProvider = { speedTestEngine },
            isSpeedTestEngineInitialized = { speedTestEngineLazy.isInitialized() }
        )
    }
    val networkDiagnosticsEngine: NetworkDiagnosticsEngine by lazy {
        NetworkDiagnosticsEngine(
            connectivityMonitor = connectivityMonitor,
            latencyTracker = latencyTracker,
            speedTestEngine = speedTestEngine,
            powerRuntimeInspector = devicePowerRuntimeInspector
        )
    }
    val aiCopilotRepository: AiCopilotRepository by lazy {
        FirebaseAiCopilotRepository()
    }
    val decisionEvaluationRepository: DecisionEvaluationRepository by lazy {
        DecisionEvaluationRepository(
            decisionDao = database.testDecisionDao(),
            aiCopilotRepository = aiCopilotRepository
        )
    }
    val googleAuthManager: com.example.data.firebase.GoogleAuthProviderContract by lazy {
        com.example.data.firebase.GoogleAuthManager()
    }
    val pdfVaultRepository: com.example.data.firebase.PdfVaultRepository by lazy {
        com.example.data.firebase.FirestorePdfVaultRepository(appContext)
    }
    val isForegroundTestRunning = AtomicBoolean(false)
}

class PulseNetApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        runCatching {
            container.playBillingClientManager.connectAndRefresh()
        }
        // Ensure periodic background Wi-Fi connectivity & health monitoring is registered
        runCatching {
            container.backgroundMonitorScheduler.ensureWifiHealthMonitorScheduled()
        }
        // Ensure periodic Subscription Expiration Sweeper is registered
        runCatching {
            container.backgroundMonitorScheduler.ensureExpirationSweeperScheduled()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::container.isInitialized) {
            runCatching { container.memoryAndStorageOptimizer.onTrimMemory(level) }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (::container.isInitialized) {
            runCatching { container.memoryAndStorageOptimizer.onLowMemory() }
        }
    }
}
