package com.example.data.network

import com.example.domain.math.SpeedMath
import com.example.domain.model.EdgeMetadata
import com.example.domain.model.HardwareTuningProfile
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.LatencySample
import com.example.domain.model.LatencySamplePhase
import com.example.domain.model.MeasurementConfig
import com.example.domain.model.SpeedSample
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.ThroughputStability
import com.example.domain.model.UserSettings
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
import com.example.domain.security.SafePublicEndpointDns
import com.example.domain.security.SafePublicEndpointInterceptor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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
import java.util.Collections
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference

@Serializable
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
    val currentJitterMs: Double?,
    val minPingMs: Double? = null,
    val maxPingMs: Double? = null,
    val packetLossPercent: Double = 0.0,
    val latestRttMs: Double? = null,
    val probeSamples: List<LatencySample> = emptyList()
)

data class TransferProgressUpdate(
    val progress: Float,
    val liveMbps: Double,
    val samples: List<SpeedSample>,
    val bytesTransferred: Long,
    val isWarmUp: Boolean,
    val protocol: String = Protocol.HTTP_2.toString(),
    val loadedLatencyMs: Double? = null,
    val streamThroughputMbps: List<Double> = emptyList(),
    val loadedLatencySamples: List<LatencySample> = emptyList(),
    val stability: ThroughputStability = ThroughputStability(),
    val remainingMillis: Long = 0L
)

data class TransferOutcome(
    val steadyStateMbps: Double,
    val totalBytes: Long,
    val samples: List<SpeedSample>,
    val negotiatedProtocol: String = Protocol.HTTP_2.toString(),
    val loadedLatencyMs: Double? = null,
    val cappedByDataLimit: Boolean = false,
    val loadedLatencySamples: List<LatencySample> = emptyList(),
    val stability: ThroughputStability = ThroughputStability()
)

/**
 * Multi-stream HTTP/2 bandwidth measurement engine powered by OkHttp.
 *
 * Defeats proxy/CDN caching and compression with unique cache-busters, strict `no-store` headers,
 * `Accept-Encoding: identity`, and non-compressible random binary upload streams; trims initial
 * TCP slow-start warm-up windows; probes concurrent loaded latency (Bufferbloat) during active
 * transfers; and enforces optional per-test byte data caps.
 */
class SpeedTestEngine(
    val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    val latencyTracker: LatencyTracker = LatencyTracker(okHttpClient = okHttpClient)
) {

    private val metaJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val http11ClientLazy = lazy {
        okHttpClient.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }
    private val http11Client: OkHttpClient by http11ClientLazy

    /**
     * Dedicated isolated OkHttp client pool for 1-Stream Truth Checks so single-flow measurements
     * never reuse warm multi-stream HTTP/2 sockets or connection pool capacity.
     */
    private val singleStreamHttp2ClientLazy = lazy {
        val isolatedDispatcher = Dispatcher().apply {
            maxRequests = 2
            maxRequestsPerHost = 1
        }
        okHttpClient.newBuilder()
            .dispatcher(isolatedDispatcher)
            .connectionPool(ConnectionPool(1, 30, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .build()
    }
    private val singleStreamHttp2Client: OkHttpClient by singleStreamHttp2ClientLazy

    private val singleStreamHttp11ClientLazy = lazy {
        val isolatedDispatcher = Dispatcher().apply {
            maxRequests = 2
            maxRequestsPerHost = 1
        }
        okHttpClient.newBuilder()
            .dispatcher(isolatedDispatcher)
            .connectionPool(ConnectionPool(1, 30, TimeUnit.SECONDS))
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }
    private val singleStreamHttp11Client: OkHttpClient by singleStreamHttp11ClientLazy

    /**
     * Evicts idle TCP/TLS sockets across all initialized OkHttp connection pools without allocating
     * unused pools. Called on background memory trims (ComponentCallbacks2) to reclaim native & JVM RAM.
     */
    fun trimIdleConnections(): Int {
        var evictedPools = 0
        runCatching {
            okHttpClient.connectionPool.evictAll()
            evictedPools++
        }
        if (http11ClientLazy.isInitialized()) {
            runCatching {
                http11Client.connectionPool.evictAll()
                evictedPools++
            }
        }
        if (singleStreamHttp2ClientLazy.isInitialized()) {
            runCatching {
                singleStreamHttp2Client.connectionPool.evictAll()
                evictedPools++
            }
        }
        if (singleStreamHttp11ClientLazy.isInitialized()) {
            runCatching {
                singleStreamHttp11Client.connectionPool.evictAll()
                evictedPools++
            }
        }
        return evictedPools
    }

    internal fun clientForProtocol(
        preference: HttpProtocolPreference,
        isolatedSingleStream: Boolean = false
    ): OkHttpClient = when (preference) {
        HttpProtocolPreference.AUTO_HTTP2 -> if (isolatedSingleStream) singleStreamHttp2Client else okHttpClient
        HttpProtocolPreference.FORCE_HTTP1_1 -> if (isolatedSingleStream) singleStreamHttp11Client else http11Client
    }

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
                val dto = if (body.isNotBlank()) {
                    runCatching { metaJson.decodeFromString<CloudflareMetaDto>(body) }.getOrNull()
                } else {
                    null
                }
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
            val validation = CustomEndpointValidator.validateUrl(rawBaseUrl)
            if (validation is EndpointValidationResult.Rejected) {
                return@withContext CustomServerCheckResult.Unreachable(validation.reason)
            }
            val pingUrl = BackendEndpoints.customPingUrl(rawBaseUrl)
                ?: return@withContext CustomServerCheckResult.Unreachable("Invalid public http/https URL")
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
     * Lightweight single HTTP/2 zero-byte reachability probe delegated to [LatencyTracker].
     */
    suspend fun measureSinglePingMs(pingUrl: String): Double? {
        return when (val result = latencyTracker.probeOnce(pingUrl)) {
            is PingProbeResult.Success -> result.rttMs
            is PingProbeResult.Failed -> null
        }
    }

    suspend fun measureLatencyReport(
        pingUrl: String,
        probeCount: Int = 10,
        onProgress: (PingProgressUpdate) -> Unit = {}
    ): LatencyReport {
        val safeTarget = probeCount.coerceIn(
            LatencyTrackerConfig.MIN_SAMPLE_SIZE,
            LatencyTrackerConfig.MAX_SAMPLE_SIZE
        )
        val config = LatencyTrackerConfig(
            targetSamples = safeTarget,
            maxSamples = (safeTarget + 6).coerceAtMost(LatencyTrackerConfig.MAX_SAMPLE_SIZE),
            warmUpProbes = 1,
            intervalMillis = 50L,
            adaptiveSampling = true
        )
        val startNs = System.nanoTime()
        val liveProbeSamples = mutableListOf<LatencySample>()
        return latencyTracker.measureLatency(
            endpoint = pingUrl,
            config = config
        ) { snapshot ->
            val stats = snapshot.stats
            val latestRtt = (snapshot.latestProbe as? PingProbeResult.Success)?.rttMs
            if (latestRtt != null && latestRtt.isFinite() && latestRtt >= 0.0) {
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                liveProbeSamples += LatencySample(
                    elapsedMs = elapsedMs,
                    rttMs = latestRtt,
                    phase = LatencySamplePhase.IDLE_PING
                )
                if (liveProbeSamples.size > MAX_LATENCY_TIMELINE_SAMPLES) {
                    liveProbeSamples.removeAt(0)
                }
            }
            onProgress(
                PingProgressUpdate(
                    completedProbes = snapshot.completedProbes,
                    totalProbes = snapshot.plannedProbes,
                    currentPingMs = stats.pingMs.takeIf { stats.receivedCount > 0 },
                    currentJitterMs = if (stats.receivedCount >= 2) stats.jitterMs else 0.0,
                    minPingMs = stats.minMs.takeIf { stats.receivedCount > 0 },
                    maxPingMs = stats.maxMs.takeIf { stats.receivedCount > 0 },
                    packetLossPercent = stats.packetLossPercent,
                    latestRttMs = latestRtt,
                    probeSamples = liveProbeSamples.toList()
                )
            )
        }
    }

    suspend fun measurePingAndJitter(
        pingUrl: String,
        probeCount: Int = 10,
        onProgress: (PingProgressUpdate) -> Unit
    ): Pair<Double, Double> {
        val report = measureLatencyReport(
            pingUrl = pingUrl,
            probeCount = probeCount,
            onProgress = onProgress
        )
        return report.stats.pingMs to report.stats.jitterMs
    }

    /**
     * Reactive real-time download stream emitting 10 Hz [TransferProgressUpdate] values.
     */
    fun streamDownload(
        downloadUrl: String,
        parallelStreams: Int = DEFAULT_PARALLEL_STREAMS,
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        warmUpMillis: Long = DEFAULT_WARMUP_MS,
        loadedPingUrl: String? = null,
        maxBytes: Long? = null,
        protocolPreference: HttpProtocolPreference = HttpProtocolPreference.AUTO_HTTP2
    ): Flow<TransferProgressUpdate> = channelFlow {
        measureDownload(
            downloadUrl = downloadUrl,
            parallelStreams = parallelStreams,
            durationSeconds = durationSeconds,
            warmUpMillis = warmUpMillis,
            loadedPingUrl = loadedPingUrl,
            maxBytes = maxBytes,
            protocolPreference = protocolPreference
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
        warmUpMillis: Long = DEFAULT_WARMUP_MS,
        loadedPingUrl: String? = null,
        maxBytes: Long? = null,
        protocolPreference: HttpProtocolPreference = HttpProtocolPreference.AUTO_HTTP2
    ): Flow<TransferProgressUpdate> = channelFlow {
        measureUpload(
            uploadUrl = uploadUrl,
            parallelStreams = parallelStreams,
            durationSeconds = durationSeconds,
            warmUpMillis = warmUpMillis,
            loadedPingUrl = loadedPingUrl,
            maxBytes = maxBytes,
            protocolPreference = protocolPreference
        ) { update ->
            trySend(update)
        }
    }

    /**
     * Fast single-TCP-flow download benchmark executed on an isolated single-stream connection pool
     * to prevent warm multi-stream HTTP/2 socket reuse from skewing 1-flow truth measurements.
     */
    suspend fun measureSingleStreamDownload(
        downloadUrl: String,
        durationSeconds: Int = 4,
        warmUpMillis: Long = 800L,
        maxBytes: Long? = null,
        protocolPreference: HttpProtocolPreference = HttpProtocolPreference.AUTO_HTTP2,
        hardwareTuningProfile: HardwareTuningProfile = HardwareTuningProfile.BALANCED,
        onProgress: (TransferProgressUpdate) -> Unit = {}
    ): TransferOutcome = measureDownload(
        downloadUrl = downloadUrl,
        parallelStreams = 1,
        durationSeconds = durationSeconds,
        warmUpMillis = warmUpMillis,
        loadedPingUrl = null,
        maxBytes = maxBytes,
        protocolPreference = protocolPreference,
        hardwareTuningProfile = hardwareTuningProfile,
        isolatedSingleStream = true,
        onProgress = onProgress
    )

    suspend fun measureDownload(
        downloadUrl: String,
        parallelStreams: Int = DEFAULT_PARALLEL_STREAMS,
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        warmUpMillis: Long = DEFAULT_WARMUP_MS,
        loadedPingUrl: String? = null,
        maxBytes: Long? = null,
        protocolPreference: HttpProtocolPreference = HttpProtocolPreference.AUTO_HTTP2,
        hardwareTuningProfile: HardwareTuningProfile = HardwareTuningProfile.BALANCED,
        isolatedSingleStream: Boolean = false,
        onProgress: (TransferProgressUpdate) -> Unit = {}
    ): TransferOutcome = withContext(Dispatchers.IO) {
        val activeClient = clientForProtocol(
            preference = protocolPreference,
            isolatedSingleStream = isolatedSingleStream
        )
        val streamCount = parallelStreams.coerceIn(1, MAX_PARALLEL_STREAMS)
        val totalDurationMs = durationSeconds.coerceAtLeast(1) * 1_000L
        val effectiveCap = maxBytes?.takeIf { it > 0L }
        val totalBytes = AtomicLong(0L)
        val streamBytes = AtomicLongArray(streamCount)
        val capReached = AtomicBoolean(false)
        val negotiatedProtocol = AtomicReference(
            if (protocolPreference == HttpProtocolPreference.FORCE_HTTP1_1) {
                Protocol.HTTP_1_1.toString()
            } else {
                Protocol.HTTP_2.toString()
            }
        )
        val latestLoadedLatency = AtomicReference<Double?>(null)
        val loadedSamples = Collections.synchronizedList(mutableListOf<Double>())
        val loadedTimeline = Collections.synchronizedList(mutableListOf<LatencySample>())
        val snapshots = mutableListOf<Pair<Long, Long>>()
        val uiSamples = mutableListOf<SpeedSample>()
        val startNs = System.nanoTime()

        fun elapsedMillis(): Long = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

        fun withinBudget(): Boolean {
            if (elapsedMillis() >= totalDurationMs) return false
            if (effectiveCap != null && totalBytes.get() >= effectiveCap) {
                capReached.set(true)
                return false
            }
            return true
        }

        coroutineScope {
            val tickerJob = launchSampler(
                startNs = startNs,
                totalDurationMs = totalDurationMs,
                warmUpMillis = warmUpMillis,
                totalBytes = totalBytes,
                streamBytes = streamBytes,
                negotiatedProtocol = negotiatedProtocol,
                latestLoadedLatency = latestLoadedLatency,
                loadedTimeline = loadedTimeline,
                snapshots = snapshots,
                uiSamples = uiSamples,
                shouldStop = { capReached.get() },
                onProgress = onProgress
            )

            val loadedPingJob = loadedPingUrl?.let { url ->
                launchLoadedLatencyProbe(
                    pingUrl = url,
                    startNs = startNs,
                    totalDurationMs = totalDurationMs,
                    phase = LatencySamplePhase.LOADED_DOWNLOAD,
                    shouldContinue = { withinBudget() },
                    loadedSamples = loadedSamples,
                    loadedTimeline = loadedTimeline,
                    latestLoadedLatency = latestLoadedLatency
                )
            }

            val scratchSize = hardwareTuningProfile.downloadScratchBytes.coerceIn(16 * 1024, 128 * 1024)
            val workerJobs = (0 until streamCount).map { streamIdx ->
                async {
                    val scratch = ByteArray(scratchSize)
                    while (isActive && withinBudget()) {
                        val call = activeClient.newCall(noStoreGet(downloadUrl))
                        try {
                            executeCancellable(call) { response ->
                                negotiatedProtocol.set(response.protocol.toString())
                                if (!response.isSuccessful) {
                                    throw IOException("Download HTTP ${response.code}")
                                }
                                val source = response.body?.source() ?: return@executeCancellable
                                while (isActive && withinBudget()) {
                                    val read = source.read(scratch)
                                    if (read == -1) break
                                    val readBytes = read.toLong()
                                    streamBytes.addAndGet(streamIdx, readBytes)
                                    val accumulated = totalBytes.addAndGet(readBytes)
                                    if (effectiveCap != null && accumulated >= effectiveCap) {
                                        capReached.set(true)
                                        break
                                    }
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (ioe: IOException) {
                            if (!isActive || !withinBudget()) break
                            if (totalBytes.get() == 0L) throw ioe
                        }
                    }
                }
            }

            workerJobs.awaitAll()
            loadedPingJob?.cancelAndJoin()
            tickerJob.cancelAndJoin()
        }

        val finalElapsed = elapsedMillis().coerceAtLeast(1L)
        val finalBytes = totalBytes.get()
        if (finalBytes == 0L) {
            throw IOException("Download server returned 0 bytes")
        }
        snapshots += (finalElapsed to finalBytes)
        val sampleList = uiSamples.toList()
        val steadyMbps = SpeedMath.calculateTrimmedMeanMbps(sampleList)
            ?: SpeedMath.calculateSteadyStateMbps(snapshots, warmUpMillis)
        val finalLoadedLatency = synchronized(loadedSamples) {
            SpeedMath.calculateMedian(loadedSamples)
        } ?: latestLoadedLatency.get()
        val finalTimeline = synchronized(loadedTimeline) { loadedTimeline.toList() }
        val stability = SpeedMath.calculateThroughputStability(sampleList)

        TransferOutcome(
            steadyStateMbps = steadyMbps,
            totalBytes = finalBytes,
            samples = sampleList,
            negotiatedProtocol = negotiatedProtocol.get(),
            loadedLatencyMs = finalLoadedLatency,
            cappedByDataLimit = capReached.get(),
            loadedLatencySamples = finalTimeline,
            stability = stability
        )
    }

    suspend fun measureUpload(
        uploadUrl: String,
        parallelStreams: Int = DEFAULT_PARALLEL_STREAMS,
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        warmUpMillis: Long = DEFAULT_WARMUP_MS,
        loadedPingUrl: String? = null,
        maxBytes: Long? = null,
        protocolPreference: HttpProtocolPreference = HttpProtocolPreference.AUTO_HTTP2,
        hardwareTuningProfile: HardwareTuningProfile = HardwareTuningProfile.BALANCED,
        onProgress: (TransferProgressUpdate) -> Unit = {}
    ): TransferOutcome = withContext(Dispatchers.IO) {
        val activeClient = clientForProtocol(protocolPreference)
        val streamCount = parallelStreams.coerceIn(1, MAX_PARALLEL_STREAMS)
        val totalDurationMs = durationSeconds.coerceAtLeast(1) * 1_000L
        val effectiveCap = maxBytes?.takeIf { it > 0L }
        val totalBytes = AtomicLong(0L)
        val streamBytes = AtomicLongArray(streamCount)
        val capReached = AtomicBoolean(false)
        val negotiatedProtocol = AtomicReference(
            if (protocolPreference == HttpProtocolPreference.FORCE_HTTP1_1) {
                Protocol.HTTP_1_1.toString()
            } else {
                Protocol.HTTP_2.toString()
            }
        )
        val latestLoadedLatency = AtomicReference<Double?>(null)
        val loadedSamples = Collections.synchronizedList(mutableListOf<Double>())
        val loadedTimeline = Collections.synchronizedList(mutableListOf<LatencySample>())
        val snapshots = mutableListOf<Pair<Long, Long>>()
        val uiSamples = mutableListOf<SpeedSample>()
        val payloadPool = RotatingPayloadPool(
            slotCount = RotatingPayloadPool.DEFAULT_SLOT_COUNT,
            slotSizeBytes = hardwareTuningProfile.uploadWriteSliceBytes.coerceAtLeast(64 * 1024)
        )
        val targetChunkBytes = hardwareTuningProfile.uploadChunkBytes
        val writeSliceBytes = hardwareTuningProfile.uploadWriteSliceBytes
        val startNs = System.nanoTime()

        fun elapsedMillis(): Long = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

        fun withinBudget(): Boolean {
            if (elapsedMillis() >= totalDurationMs) return false
            if (effectiveCap != null && totalBytes.get() >= effectiveCap) {
                capReached.set(true)
                return false
            }
            return true
        }

        coroutineScope {
            val tickerJob = launchSampler(
                startNs = startNs,
                totalDurationMs = totalDurationMs,
                warmUpMillis = warmUpMillis,
                totalBytes = totalBytes,
                streamBytes = streamBytes,
                negotiatedProtocol = negotiatedProtocol,
                latestLoadedLatency = latestLoadedLatency,
                loadedTimeline = loadedTimeline,
                snapshots = snapshots,
                uiSamples = uiSamples,
                shouldStop = { capReached.get() },
                onProgress = onProgress
            )

            val loadedPingJob = loadedPingUrl?.let { url ->
                launchLoadedLatencyProbe(
                    pingUrl = url,
                    startNs = startNs,
                    totalDurationMs = totalDurationMs,
                    phase = LatencySamplePhase.LOADED_UPLOAD,
                    shouldContinue = { withinBudget() },
                    loadedSamples = loadedSamples,
                    loadedTimeline = loadedTimeline,
                    latestLoadedLatency = latestLoadedLatency
                )
            }

            val workerJobs = (0 until streamCount).map { streamIdx ->
                async {
                    while (isActive && withinBudget()) {
                        val remainingCap = effectiveCap?.let { (it - totalBytes.get()).coerceAtLeast(0L) }
                        val chunkSize = if (remainingCap != null) {
                            remainingCap.coerceIn(64L * 1024L, targetChunkBytes)
                        } else {
                            targetChunkBytes
                        }
                        val body = UncompressibleUploadBody(
                            payloadPool = payloadPool,
                            totalPayloadBytes = chunkSize,
                            bytesCounter = totalBytes,
                            isActive = { isActive && withinBudget() },
                            streamIndex = streamIdx,
                            writeSliceBytes = writeSliceBytes,
                            perStreamBytesCounter = streamBytes
                        )
                        val request = Request.Builder()
                            .url(appendCacheBuster(uploadUrl))
                            .header("Cache-Control", "no-store, no-cache, must-revalidate")
                            .header("Pragma", "no-cache")
                            .header("Accept-Encoding", "identity")
                            .post(body)
                            .build()
                        val call = activeClient.newCall(request)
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
                            if (!isActive || !withinBudget()) break
                            if (totalBytes.get() == 0L) throw ioe
                        }
                    }
                }
            }

            workerJobs.awaitAll()
            loadedPingJob?.cancelAndJoin()
            tickerJob.cancelAndJoin()
        }

        val finalElapsed = elapsedMillis().coerceAtLeast(1L)
        val finalBytes = totalBytes.get()
        if (finalBytes == 0L) {
            throw IOException("Upload endpoint accepted 0 bytes")
        }
        snapshots += (finalElapsed to finalBytes)
        val sampleList = uiSamples.toList()
        val steadyMbps = SpeedMath.calculateTrimmedMeanMbps(sampleList)
            ?: SpeedMath.calculateSteadyStateMbps(snapshots, warmUpMillis)
        val finalLoadedLatency = synchronized(loadedSamples) {
            SpeedMath.calculateMedian(loadedSamples)
        } ?: latestLoadedLatency.get()
        val finalTimeline = synchronized(loadedTimeline) { loadedTimeline.toList() }
        val stability = SpeedMath.calculateThroughputStability(sampleList)

        TransferOutcome(
            steadyStateMbps = steadyMbps,
            totalBytes = finalBytes,
            samples = sampleList,
            negotiatedProtocol = negotiatedProtocol.get(),
            loadedLatencyMs = finalLoadedLatency,
            cappedByDataLimit = capReached.get(),
            loadedLatencySamples = finalTimeline,
            stability = stability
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
            warmUpMillis = 1_000L,
            loadedPingUrl = endpoints.pingUrl
        ) {}
        val upload = measureUpload(
            uploadUrl = endpoints.uploadUrl,
            parallelStreams = 4,
            durationSeconds = 4,
            warmUpMillis = 1_000L,
            loadedPingUrl = endpoints.pingUrl
        ) {}
        val grade = SpeedMath.computeBufferbloatGrade(
            idlePingMs = pingMs,
            loadedDownloadPingMs = download.loadedLatencyMs,
            loadedUploadPingMs = upload.loadedLatencyMs
        )

        return SpeedTestRecord(
            timestampMillis = System.currentTimeMillis(),
            networkType = env.transport.name,
            wifiSsid = env.wifiSsid,
            ispName = meta.ispName,
            serverHost = endpoints.hostLabel,
            edgeColo = meta.formattedEdge,
            pingMs = pingMs,
            jitterMs = jitterMs,
            loadedDownloadPingMs = download.loadedLatencyMs,
            loadedUploadPingMs = upload.loadedLatencyMs,
            bufferbloatGrade = grade,
            downloadMbps = download.steadyStateMbps,
            uploadMbps = upload.steadyStateMbps,
            bytesTransferred = download.totalBytes + upload.totalBytes,
            parallelStreams = 4,
            durationSeconds = 4,
            isBackgroundCheck = true
        )
    }

    /**
     * Probes RTT concurrently while bulk HTTP/2 download or upload streams saturate the link,
     * using [LatencyTracker]'s bounded [RollingLatencyWindow] to surface real router queue bloat.
     */
    private fun CoroutineScope.launchLoadedLatencyProbe(
        pingUrl: String,
        startNs: Long,
        totalDurationMs: Long,
        phase: LatencySamplePhase,
        shouldContinue: () -> Boolean,
        loadedSamples: MutableList<Double>,
        loadedTimeline: MutableList<LatencySample>,
        latestLoadedLatency: AtomicReference<Double?>
    ): Job = launch(Dispatchers.IO) {
        val window = latencyTracker.createRollingWindow()
        delay(350L)
        while (isActive && ((System.nanoTime() - startNs) / 1_000_000L) < totalDurationMs && shouldContinue()) {
            when (val probe = latencyTracker.probeOnce(pingUrl)) {
                is PingProbeResult.Success -> {
                    if (probe.rttMs.isFinite() && probe.rttMs >= 0.0) {
                        window.recordSuccess(probe.rttMs)
                        loadedSamples.add(probe.rttMs)
                        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
                        synchronized(loadedTimeline) {
                            loadedTimeline += LatencySample(
                                elapsedMs = elapsedMs,
                                rttMs = probe.rttMs,
                                phase = phase
                            )
                            if (loadedTimeline.size > MAX_LATENCY_TIMELINE_SAMPLES) {
                                loadedTimeline.removeAt(0)
                            }
                        }
                        latestLoadedLatency.set(window.snapshotStats().medianMs)
                    }
                }
                is PingProbeResult.Failed -> window.recordFailure()
            }
            delay(450L)
        }
    }

    private fun CoroutineScope.launchSampler(
        startNs: Long,
        totalDurationMs: Long,
        warmUpMillis: Long,
        totalBytes: AtomicLong,
        streamBytes: AtomicLongArray,
        negotiatedProtocol: AtomicReference<String>,
        latestLoadedLatency: AtomicReference<Double?>,
        loadedTimeline: MutableList<LatencySample>,
        snapshots: MutableList<Pair<Long, Long>>,
        uiSamples: MutableList<SpeedSample>,
        shouldStop: () -> Boolean,
        onProgress: (TransferProgressUpdate) -> Unit
    ): Job = launch(Dispatchers.Default) {
        val streamCount = streamBytes.length()
        val streamSnapshots = mutableListOf<Pair<Long, LongArray>>()
        snapshots += (0L to 0L)
        streamSnapshots += (0L to LongArray(streamCount))

        while (isActive && !shouldStop()) {
            delay(100L)
            val elapsed = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val currentBytes = totalBytes.get()
            val perStreamNow = LongArray(streamCount) { idx -> streamBytes.get(idx) }

            snapshots += (elapsed to currentBytes)
            streamSnapshots += (elapsed to perStreamNow)
            if (streamSnapshots.size > 16) {
                streamSnapshots.removeAt(0)
            }

            val liveMbps = SpeedMath.calculateWindowMbps(snapshots, windowMillis = 600L)
            val perStreamMbps = SpeedMath.calculatePerStreamWindowMbps(streamSnapshots, windowMillis = 600L)
            val isWarmUp = elapsed < warmUpMillis
            uiSamples += SpeedSample(elapsedMs = elapsed, mbps = liveMbps, isWarmUp = isWarmUp)
            if (uiSamples.size > 200) {
                uiSamples.removeAt(0)
            }
            val stability = SpeedMath.calculateThroughputStability(uiSamples)
            val timelineSnapshot = synchronized(loadedTimeline) { loadedTimeline.toList() }
            val progress = (elapsed.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
            val remainingMs = (totalDurationMs - elapsed).coerceAtLeast(0L)
            onProgress(
                TransferProgressUpdate(
                    progress = progress,
                    liveMbps = liveMbps,
                    samples = uiSamples.toList(),
                    bytesTransferred = currentBytes,
                    isWarmUp = isWarmUp,
                    protocol = negotiatedProtocol.get(),
                    loadedLatencyMs = latestLoadedLatency.get(),
                    streamThroughputMbps = perStreamMbps,
                    loadedLatencySamples = timelineSnapshot,
                    stability = stability,
                    remainingMillis = remainingMs
                )
            )
            if (elapsed >= totalDurationMs || shouldStop()) break
        }
    }

    private fun noStoreGet(url: String): Request = Request.Builder()
        .url(appendCacheBuster(url))
        .header("Cache-Control", "no-store, no-cache, must-revalidate")
        .header("Pragma", "no-cache")
        .header("Accept-Encoding", "identity")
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
        const val DEFAULT_PARALLEL_STREAMS = MeasurementConfig.DEFAULT_PARALLEL_STREAMS
        const val MAX_PARALLEL_STREAMS = MeasurementConfig.MAX_PARALLEL_STREAMS
        const val DEFAULT_DURATION_SECONDS = MeasurementConfig.DEFAULT_DURATION_SECONDS
        const val DEFAULT_WARMUP_MS = MeasurementConfig.DEFAULT_WARMUP_MS
        const val MAX_LATENCY_TIMELINE_SAMPLES = 64

        fun appendCacheBuster(url: String): String {
            val separator = if ('?' in url) '&' else '?'
            val token = UUID.randomUUID().toString().replace("-", "").take(12)
            return "$url${separator}cb=$token"
        }

        fun defaultOkHttpClient(): OkHttpClient {
            val dispatcher = Dispatcher().apply {
                maxRequests = MeasurementConfig.MAX_DISPATCHER_REQUESTS
                maxRequestsPerHost = MeasurementConfig.MAX_REQUESTS_PER_HOST
            }
            val endpointGuard = SafePublicEndpointInterceptor()
            return OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionSpecs(com.example.domain.security.HybridTlsTransportPolicy.connectionSpecs())
                .dns(SafePublicEndpointDns())
                .followSslRedirects(false)
                .addInterceptor(endpointGuard)
                .addNetworkInterceptor(endpointGuard)
                .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .connectionPool(
                    ConnectionPool(
                        MeasurementConfig.CONNECTION_POOL_MAX_IDLE,
                        MeasurementConfig.CONNECTION_POOL_KEEP_ALIVE_MINUTES,
                        TimeUnit.MINUTES
                    )
                )
                .pingInterval(MeasurementConfig.HTTP2_PING_INTERVAL_SECONDS, TimeUnit.SECONDS)
                .connectTimeout(MeasurementConfig.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(MeasurementConfig.READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(MeasurementConfig.WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build()
        }
    }
}
