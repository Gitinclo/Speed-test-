package com.example.data.network

import com.example.domain.math.SpeedMath
import com.example.domain.model.EdgeMetadata
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.UserSettings
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

@JsonClass(generateAdapter = true)
data class CloudflareMetaDto(
    val clientIp: String? = null,
    val httpProtocol: String? = null,
    val asn: Int? = null,
    val asOrganization: String? = null,
    val colo: String? = null,
    val country: String? = null,
    val city: String? = null
)

sealed interface CustomServerCheckResult {
    data class Reachable(val latencyMs: Double) : CustomServerCheckResult
    data class Unreachable(val reason: String) : CustomServerCheckResult
}

data class PingProgressUpdate(
    val completedProbes: Int,
    val totalProbes: Int,
    val currentPingMs: Double?,
    val currentJitterMs: Double?
)

data class TransferProgressUpdate(
    val progress: Float,
    val liveMbps: Double,
    val samples: List<SpeedSample>,
    val bytesTransferred: Long,
    val isWarmUp: Boolean,
    val protocol: String = Protocol.HTTP_2.toString()
)

data class TransferOutcome(
    val steadyStateMbps: Double,
    val totalBytes: Long,
    val samples: List<SpeedSample>,
    val negotiatedProtocol: String = Protocol.HTTP_2.toString()
)

/**
 * Multi-stream HTTP/2 bandwidth measurement engine powered by OkHttp.
 *
 * Opens 4-8 concurrent HTTP/2 streams for download and upload phases, trims the initial TCP
 * slow-start warm-up window, and emits real-time 10 Hz throughput updates.
 */
class SpeedTestEngine(
    val okHttpClient: OkHttpClient = defaultOkHttpClient()
) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val metaAdapter = moshi.adapter(CloudflareMetaDto::class.java)

    suspend fun fetchEdgeMetadata(settings: UserSettings): EdgeMetadata = withContext(Dispatchers.IO) {
        val endpoints = BackendEndpoints.resolve(settings)
        val metaUrl = endpoints.metaUrl
            ?: return@withContext EdgeMetadata(ispName = endpoints.hostLabel)

        val request = noStoreGet(metaUrl)

        runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use EdgeMetadata(
                        ispName = if (endpoints.isCustom) endpoints.hostLabel else "Public Network"
                    )
                }
                val body = response.body?.string().orEmpty()
                val dto = metaAdapter.fromJson(body)
                if (dto != null) {
                    EdgeMetadata(
                        clientIp = dto.clientIp.orEmpty(),
                        ispName = dto.asOrganization?.takeIf { it.isNotBlank() } ?: "Public Network",
                        asn = dto.asn,
                        edgeColo = dto.colo,
                        city = dto.city,
                        country = dto.country,
                        httpProtocol = dto.httpProtocol ?: response.protocol.toString()
                    )
                } else {
                    EdgeMetadata(ispName = "Public Network")
                }
            }
        }.getOrElse {
            EdgeMetadata(
                ispName = if (endpoints.isCustom) endpoints.hostLabel else "Public Network"
            )
        }
    }

    suspend fun verifyCustomServer(rawBaseUrl: String): CustomServerCheckResult =
        withContext(Dispatchers.IO) {
            val pingUrl = BackendEndpoints.customPingUrl(rawBaseUrl)
                ?: return@withContext CustomServerCheckResult.Unreachable("Invalid http/https URL")
            val startNs = System.nanoTime()
            val request = noStoreGet(pingUrl)
            try {
                okHttpClient.newCall(request).execute().use { response ->
                    response.body?.close()
                    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
                    if (response.isSuccessful) {
                        CustomServerCheckResult.Reachable(elapsedMs)
                    } else {
                        CustomServerCheckResult.Unreachable(
                            "HTTP ${response.code} on /ping"
                        )
                    }
                }
            } catch (e: Exception) {
                CustomServerCheckResult.Unreachable(
                    e.message ?: e::class.java.simpleName
                )
            }
        }

    /**
     * Lightweight single HTTP/2 zero-byte reachability probe used by background health checks.
     */
    suspend fun measureSinglePingMs(pingUrl: String): Double? = withContext(Dispatchers.IO) {
        val request = noStoreGet(pingUrl)
        val call = okHttpClient.newCall(request)
        val startNs = System.nanoTime()
        runCatching {
            executeCancellable(call) { response ->
                response.body?.close()
                if (!response.isSuccessful && response.code != 204) {
                    throw IOException("Ping failed with HTTP ${response.code}")
                }
                (System.nanoTime() - startNs) / 1_000_000.0
            }
        }.getOrNull()
    }

    suspend fun measurePingAndJitter(
        pingUrl: String,
        probeCount: Int = 8,
        onProgress: (PingProgressUpdate) -> Unit
    ): Pair<Double, Double> = withContext(Dispatchers.IO) {
        // One uncounted warm-up probe to prime DNS + TLS handshake
        runCatching {
            val warmRequest = noStoreGet(pingUrl)
            okHttpClient.newCall(warmRequest).execute().use { it.body?.close() }
        }

        val samples = mutableListOf<Double>()
        for (i in 1..probeCount) {
            if (!isActive) throw CancellationException("Ping cancelled")
            val request = noStoreGet(pingUrl)
            val call = okHttpClient.newCall(request)
            val startNs = System.nanoTime()
            executeCancellable(call) { response ->
                response.body?.close()
                if (!response.isSuccessful && response.code != 204) {
                    throw IOException("Ping failed with HTTP ${response.code}")
                }
            }
            val rttMs = (System.nanoTime() - startNs) / 1_000_000.0
            samples += rttMs
            val stats = SpeedMath.computePingAndJitter(samples)
            onProgress(
                PingProgressUpdate(
                    completedProbes = i,
                    totalProbes = probeCount,
                    currentPingMs = stats.pingMs,
                    currentJitterMs = if (samples.size >= 2) stats.jitterMs else 0.0
                )
            )
            delay(60L)
        }

        val finalStats = SpeedMath.computePingAndJitter(samples)
        finalStats.pingMs to finalStats.jitterMs
    }

    /**
     * Reactive real-time download stream emitting 10 Hz [TransferProgressUpdate] values.
     */
    fun streamDownload(
        downloadUrl: String,
        parallelStreams: Int = DEFAULT_PARALLEL_STREAMS,
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        warmUpMillis: Long = DEFAULT_WARMUP_MS
    ): Flow<TransferProgressUpdate> = channelFlow {
        measureDownload(
            downloadUrl = downloadUrl,
            parallelStreams = parallelStreams,
            durationSeconds = durationSeconds,
            warmUpMillis = warmUpMillis
        ) { update ->
            trySend(update)
        }
    }

    /**
     * Reactive real-time upload stream emitting 10 Hz [TransferProgressUpdate] values.
     */
    fun streamUpload(
        uploadUrl: String,
        parallelStreams: Int = DEFAULT_PARALLEL_STREAMS,
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        warmUpMillis: Long = DEFAULT_WARMUP_MS
    ): Flow<TransferProgressUpdate> = channelFlow {
        measureUpload(
            uploadUrl = uploadUrl,
            parallelStreams = parallelStreams,
            durationSeconds = durationSeconds,
            warmUpMillis = warmUpMillis
        ) { update ->
            trySend(update)
        }
    }

    suspend fun measureDownload(
        downloadUrl: String,
        parallelStreams: Int = DEFAULT_PARALLEL_STREAMS,
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        warmUpMillis: Long = DEFAULT_WARMUP_MS,
        onProgress: (TransferProgressUpdate) -> Unit = {}
    ): TransferOutcome = withContext(Dispatchers.IO) {
        val streamCount = parallelStreams.coerceIn(1, MAX_PARALLEL_STREAMS)
        val totalDurationMs = durationSeconds.coerceAtLeast(1) * 1_000L
        val totalBytes = AtomicLong(0L)
        val negotiatedProtocol = AtomicReference(Protocol.HTTP_2.toString())
        val snapshots = mutableListOf<Pair<Long, Long>>()
        val uiSamples = mutableListOf<SpeedSample>()
        val startMs = System.currentTimeMillis()
        val endMs = startMs + totalDurationMs

        coroutineScope {
            val tickerJob = launchSampler(
                startMs = startMs,
                totalDurationMs = totalDurationMs,
                warmUpMillis = warmUpMillis,
                totalBytes = totalBytes,
                negotiatedProtocol = negotiatedProtocol,
                snapshots = snapshots,
                uiSamples = uiSamples,
                onProgress = onProgress
            )

            val workerJobs = (1..streamCount).map {
                async {
                    val scratch = ByteArray(32 * 1024)
                    while (isActive && System.currentTimeMillis() < endMs) {
                        val call = okHttpClient.newCall(noStoreGet(downloadUrl))
                        try {
                            executeCancellable(call) { response ->
                                negotiatedProtocol.set(response.protocol.toString())
                                if (!response.isSuccessful) {
                                    throw IOException("Download HTTP ${response.code}")
                                }
                                val source = response.body?.source() ?: return@executeCancellable
                                while (isActive && System.currentTimeMillis() < endMs) {
                                    val read = source.read(scratch)
                                    if (read == -1) break
                                    totalBytes.addAndGet(read.toLong())
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (ioe: IOException) {
                            if (!isActive || System.currentTimeMillis() >= endMs) break
                            // Propagate only if zero bytes have been downloaded across all streams
                            if (totalBytes.get() == 0L) throw ioe
                        }
                    }
                }
            }

            workerJobs.awaitAll()
            tickerJob.cancelAndJoin()
        }

        val finalElapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val finalBytes = totalBytes.get()
        if (finalBytes == 0L) {
            throw IOException("Download server returned 0 bytes")
        }
        snapshots += (finalElapsed to finalBytes)
        val steadyMbps = SpeedMath.calculateSteadyStateMbps(snapshots, warmUpMillis)
        TransferOutcome(
            steadyStateMbps = steadyMbps,
            totalBytes = finalBytes,
            samples = uiSamples.toList(),
            negotiatedProtocol = negotiatedProtocol.get()
        )
    }

    suspend fun measureUpload(
        uploadUrl: String,
        parallelStreams: Int = DEFAULT_PARALLEL_STREAMS,
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        warmUpMillis: Long = DEFAULT_WARMUP_MS,
        onProgress: (TransferProgressUpdate) -> Unit = {}
    ): TransferOutcome = withContext(Dispatchers.IO) {
        val streamCount = parallelStreams.coerceIn(1, MAX_PARALLEL_STREAMS)
        val totalDurationMs = durationSeconds.coerceAtLeast(1) * 1_000L
        val totalBytes = AtomicLong(0L)
        val negotiatedProtocol = AtomicReference(Protocol.HTTP_2.toString())
        val snapshots = mutableListOf<Pair<Long, Long>>()
        val uiSamples = mutableListOf<SpeedSample>()
        val randomBuffer = ByteArray(256 * 1024).also { Random.nextBytes(it) }
        val startMs = System.currentTimeMillis()
        val endMs = startMs + totalDurationMs

        coroutineScope {
            val tickerJob = launchSampler(
                startMs = startMs,
                totalDurationMs = totalDurationMs,
                warmUpMillis = warmUpMillis,
                totalBytes = totalBytes,
                negotiatedProtocol = negotiatedProtocol,
                snapshots = snapshots,
                uiSamples = uiSamples,
                onProgress = onProgress
            )

            val workerJobs = (1..streamCount).map {
                async {
                    while (isActive && System.currentTimeMillis() < endMs) {
                        val body = UncompressibleUploadBody(
                            randomChunkBuffer = randomBuffer,
                            totalPayloadBytes = 8L * 1024L * 1024L,
                            bytesCounter = totalBytes,
                            isActive = { isActive && System.currentTimeMillis() < endMs }
                        )
                        val request = Request.Builder()
                            .url(uploadUrl)
                            .header("Cache-Control", "no-store")
                            .header("Pragma", "no-cache")
                            .post(body)
                            .build()
                        val call = okHttpClient.newCall(request)
                        try {
                            executeCancellable(call) { response ->
                                negotiatedProtocol.set(response.protocol.toString())
                                response.body?.close()
                                if (!response.isSuccessful) {
                                    throw IOException("Upload HTTP ${response.code}")
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (ioe: IOException) {
                            if (!isActive || System.currentTimeMillis() >= endMs) break
                            if (totalBytes.get() == 0L) throw ioe
                        }
                    }
                }
            }

            workerJobs.awaitAll()
            tickerJob.cancelAndJoin()
        }

        val finalElapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val finalBytes = totalBytes.get()
        if (finalBytes == 0L) {
            throw IOException("Upload endpoint accepted 0 bytes")
        }
        snapshots += (finalElapsed to finalBytes)
        val steadyMbps = SpeedMath.calculateSteadyStateMbps(snapshots, warmUpMillis)
        TransferOutcome(
            steadyStateMbps = steadyMbps,
            totalBytes = finalBytes,
            samples = uiSamples.toList(),
            negotiatedProtocol = negotiatedProtocol.get()
        )
    }

    /**
     * Compact probe used by 24/7 WorkManager background checks to limit battery and bandwidth.
     */
    suspend fun runCompactBackgroundCheck(
        settings: UserSettings,
        connectivityMonitor: ConnectivityMonitor
    ): SpeedTestRecord {
        val env = connectivityMonitor.snapshot()
        if (!env.isConnected) {
            throw IOException("No internet connection for scheduled check")
        }
        val endpoints = BackendEndpoints.resolve(settings)
        val meta = fetchEdgeMetadata(settings)
        val (pingMs, jitterMs) = measurePingAndJitter(endpoints.pingUrl, probeCount = 5) {}
        val download = measureDownload(
            downloadUrl = endpoints.downloadUrl,
            parallelStreams = 4,
            durationSeconds = 4,
            warmUpMillis = 1_000L
        ) {}
        val upload = measureUpload(
            uploadUrl = endpoints.uploadUrl,
            parallelStreams = 4,
            durationSeconds = 4,
            warmUpMillis = 1_000L
        ) {}

        return SpeedTestRecord(
            timestampMillis = System.currentTimeMillis(),
            networkType = env.transport.name,
            wifiSsid = env.wifiSsid,
            ispName = meta.ispName,
            serverHost = endpoints.hostLabel,
            edgeColo = meta.formattedEdge,
            pingMs = pingMs,
            jitterMs = jitterMs,
            downloadMbps = download.steadyStateMbps,
            uploadMbps = upload.steadyStateMbps,
            bytesTransferred = download.totalBytes + upload.totalBytes,
            parallelStreams = 4,
            durationSeconds = 4,
            isBackgroundCheck = true
        )
    }

    private fun CoroutineScope.launchSampler(
        startMs: Long,
        totalDurationMs: Long,
        warmUpMillis: Long,
        totalBytes: AtomicLong,
        negotiatedProtocol: AtomicReference<String>,
        snapshots: MutableList<Pair<Long, Long>>,
        uiSamples: MutableList<SpeedSample>,
        onProgress: (TransferProgressUpdate) -> Unit
    ): Job = launch(Dispatchers.Default) {
        snapshots += (0L to 0L)
        while (isActive) {
            delay(100L)
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val currentBytes = totalBytes.get()
            snapshots += (elapsed to currentBytes)
            val liveMbps = SpeedMath.calculateWindowMbps(snapshots, windowMillis = 600L)
            val isWarmUp = elapsed < warmUpMillis
            uiSamples += SpeedSample(elapsedMs = elapsed, mbps = liveMbps, isWarmUp = isWarmUp)
            if (uiSamples.size > 200) {
                uiSamples.removeAt(0)
            }
            val progress = (elapsed.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
            onProgress(
                TransferProgressUpdate(
                    progress = progress,
                    liveMbps = liveMbps,
                    samples = uiSamples.toList(),
                    bytesTransferred = currentBytes,
                    isWarmUp = isWarmUp,
                    protocol = negotiatedProtocol.get()
                )
            )
            if (elapsed >= totalDurationMs) break
        }
    }

    private fun noStoreGet(url: String): Request = Request.Builder()
        .url(url)
        .header("Cache-Control", "no-store")
        .header("Pragma", "no-cache")
        .get()
        .build()

    private suspend inline fun <T> executeCancellable(
        call: Call,
        crossinline block: (okhttp3.Response) -> T
    ): T = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        try {
            call.execute().use { response ->
                val result = block(response)
                if (cont.isActive) {
                    cont.resumeWith(Result.success(result))
                }
            }
        } catch (e: Throwable) {
            if (cont.isActive) {
                cont.resumeWith(Result.failure(e))
            }
        }
    }

    companion object {
        const val DEFAULT_PARALLEL_STREAMS = 6
        const val MAX_PARALLEL_STREAMS = 8
        const val DEFAULT_DURATION_SECONDS = 12
        const val DEFAULT_WARMUP_MS = 1_500L

        fun defaultOkHttpClient(): OkHttpClient {
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            }
            return OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .connectionPool(ConnectionPool(16, 2, TimeUnit.MINUTES))
                .pingInterval(15, TimeUnit.SECONDS)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build()
        }
    }
}
