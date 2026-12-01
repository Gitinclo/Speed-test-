package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.example.data.local.NetworkHealthRepository
import com.example.data.local.PulseNetDatabase
import com.example.data.network.SpeedTestEngine
import com.example.domain.model.HealthStatus
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkHealthLog
import com.example.domain.model.NetworkTransport
import com.example.domain.model.WifiLinkMetrics
import com.example.worker.NetworkMonitorWorker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpeedTestEngineAndWorkerTest {

    private lateinit var context: Context
    private lateinit var database: PulseNetDatabase
    private lateinit var healthRepository: NetworkHealthRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, PulseNetDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        healthRepository = NetworkHealthRepository(database.networkHealthDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `speed test engine executes multi-stream HTTP2 downloads and emits real-time updates`() = runBlocking {
        val payload = ByteArray(256 * 1024) { 0x5A }
        val requestCount = AtomicInteger(0)

        val mockClient = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .addInterceptor { chain ->
                requestCount.incrementAndGet()
                Thread.sleep(25L)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        val engine = SpeedTestEngine(okHttpClient = mockClient)
        val updates = engine.streamDownload(
            downloadUrl = "https://speed.example.test/download",
            parallelStreams = 4,
            durationSeconds = 1,
            warmUpMillis = 200L
        ).toList()

        assertTrue("Expected at least 4 parallel requests", requestCount.get() >= 4)
        assertTrue("Expected real-time progress emissions", updates.isNotEmpty())
        assertTrue("Expected positive bytes transferred", updates.last().bytesTransferred > 0L)
        assertEquals(Protocol.HTTP_2.toString(), updates.last().protocol)
    }

    @Test
    fun `speed test engine executes multi-stream HTTP2 uploads and counts accepted bytes`() = runBlocking {
        val uploadRequests = AtomicInteger(0)

        val mockClient = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .addInterceptor { chain ->
                uploadRequests.incrementAndGet()
                val sink = Buffer()
                chain.request().body?.writeTo(sink)
                sink.clear()
                Thread.sleep(25L)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_2)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody("text/plain".toMediaType()))
                    .build()
            }
            .build()

        val engine = SpeedTestEngine(okHttpClient = mockClient)
        val outcome = engine.measureUpload(
            uploadUrl = "https://speed.example.test/upload",
            parallelStreams = 4,
            durationSeconds = 1,
            warmUpMillis = 200L
        )

        assertTrue("Expected at least 4 parallel upload requests", uploadRequests.get() >= 4)
        assertTrue("Expected positive upload bytes", outcome.totalBytes > 0L)
        assertTrue("Expected positive steady-state Mbps", outcome.steadyStateMbps > 0.0)
        assertEquals(Protocol.HTTP_2.toString(), outcome.negotiatedProtocol)
    }

    @Test
    fun `network health repository persists observes and prunes Room health logs`() = runBlocking {
        val oldEntry = NetworkHealthLog(
            timestampMillis = 1_000L,
            isWifiConnected = true,
            transportType = "WIFI",
            wifiSsid = "OfficeWiFi",
            rssiDbm = -55,
            linkSpeedMbps = 866,
            frequencyMhz = 5180,
            downstreamBandwidthKbps = 450_000,
            upstreamBandwidthKbps = 200_000,
            isMetered = false,
            isValidated = true,
            pingMs = 14.5,
            healthStatus = HealthStatus.HEALTHY,
            notes = "Wi-Fi healthy (-55 dBm • 866 Mbps PHY • 5 GHz • 15 ms ping)"
        )
        val recentEntry = oldEntry.copy(
            timestampMillis = 5_000L,
            rssiDbm = -82,
            healthStatus = HealthStatus.DEGRADED,
            notes = "Weak Wi-Fi signal (-82 dBm)"
        )

        healthRepository.logHealth(oldEntry)
        healthRepository.logHealth(recentEntry)

        val latest = healthRepository.observeLatestLog().first()
        assertNotNull(latest)
        assertEquals(HealthStatus.DEGRADED, latest?.healthStatus)
        assertEquals(-82, latest?.rssiDbm)

        healthRepository.pruneOlderThan(cutoffMillis = 2_000L)
        val remaining = healthRepository.observeRecentLogs().first()
        assertEquals(1, remaining.size)
        assertEquals(5_000L, remaining.first().timestampMillis)
    }

    @Test
    fun `network monitor worker evaluates Wi-Fi health states accurately`() {
        val healthyEnv = NetworkEnvironment(
            transport = NetworkTransport.WIFI,
            isConnected = true,
            isMetered = false,
            isValidated = true,
            wifiSsid = "Fiber5G"
        )
        val strongMetrics = WifiLinkMetrics(
            rssiDbm = -52,
            linkSpeedMbps = 1200,
            frequencyMhz = 5200,
            downstreamBandwidthKbps = 500_000,
            upstreamBandwidthKbps = 500_000
        )
        val (healthyStatus, _) = NetworkMonitorWorker.evaluateHealth(healthyEnv, strongMetrics, 16.0)
        assertEquals(HealthStatus.HEALTHY, healthyStatus)

        val weakMetrics = strongMetrics.copy(rssiDbm = -84)
        val (degradedStatus, _) = NetworkMonitorWorker.evaluateHealth(healthyEnv, weakMetrics, 18.0)
        assertEquals(HealthStatus.DEGRADED, degradedStatus)

        val meteredCellular = NetworkEnvironment(
            transport = NetworkTransport.CELLULAR,
            isConnected = true,
            isMetered = true,
            isValidated = true
        )
        val (meteredStatus, _) = NetworkMonitorWorker.evaluateHealth(meteredCellular, WifiLinkMetrics(), 34.0)
        assertEquals(HealthStatus.METERED_FALLBACK, meteredStatus)

        val offline = NetworkEnvironment(transport = NetworkTransport.OFFLINE, isConnected = false)
        val (offlineStatus, _) = NetworkMonitorWorker.evaluateHealth(offline, WifiLinkMetrics(), null)
        assertEquals(HealthStatus.OFFLINE, offlineStatus)
    }

    @Test
    fun `network monitor worker runs in Robolectric and logs health record to Room`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<PulseNetApplication>()
        val worker = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters
            ): ListenableWorker = NetworkMonitorWorker(appContext, workerParameters)
        }
        assertNotNull(worker)

        // Instantiate and execute doWork() directly via androidx.work.testing-free reflection or WorkManager params
        val params = createTestWorkerParameters()
        val monitorWorker = NetworkMonitorWorker(app, params)
        val result = monitorWorker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        val savedLogs = app.container.networkHealthRepository.observeRecentLogs().first()
        assertTrue("Expected NetworkMonitorWorker to write a health log to Room", savedLogs.isNotEmpty())
    }

    private fun createTestWorkerParameters(): WorkerParameters {
        val constructor = WorkerParameters::class.java.declaredConstructors.first()
        constructor.isAccessible = true
        val paramTypes = constructor.parameterTypes
        val args = arrayOfNulls<Any>(paramTypes.size)
        for (i in paramTypes.indices) {
            args[i] = when (paramTypes[i]) {
                java.util.UUID::class.java -> java.util.UUID.randomUUID()
                androidx.work.Data::class.java -> androidx.work.Data.EMPTY
                java.util.Collection::class.java -> emptyList<String>()
                WorkerParameters.RuntimeExtras::class.java -> WorkerParameters.RuntimeExtras()
                Int::class.javaPrimitiveType, Int::class.java -> 0
                java.util.concurrent.Executor::class.java -> java.util.concurrent.Executor { it.run() }
                kotlin.coroutines.CoroutineContext::class.java -> kotlinx.coroutines.Dispatchers.IO
                androidx.work.impl.utils.taskexecutor.TaskExecutor::class.java -> null
                WorkerFactory::class.java -> androidx.work.DefaultWorkerFactory
                androidx.work.ProgressUpdater::class.java -> androidx.work.ProgressUpdater { _, _, _ ->
                    androidx.concurrent.futures.CallbackToFutureAdapter.getFuture { c -> c.set(null); "noop" }
                }
                androidx.work.ForegroundUpdater::class.java -> androidx.work.ForegroundUpdater { _, _, _ ->
                    androidx.concurrent.futures.CallbackToFutureAdapter.getFuture { c -> c.set(null); "noop" }
                }
                else -> null
            }
        }
        return constructor.newInstance(*args) as WorkerParameters
    }
}
