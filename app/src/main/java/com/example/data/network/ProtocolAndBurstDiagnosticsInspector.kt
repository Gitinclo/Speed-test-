package com.example.data.network

import com.example.domain.diagnostics.DevicePowerRuntimeSnapshot
import com.example.domain.diagnostics.ProtocolBurstPrivacyEvaluator
import com.example.domain.diagnostics.ProtocolSuiteAuditResult
import com.example.domain.diagnostics.ProtocolSuiteTarget
import com.example.domain.diagnostics.ProtocolTimingBreakdown
import com.example.domain.model.UserSettings
import com.example.domain.security.CustomEndpointValidator
import com.example.domain.security.EndpointValidationResult
import com.example.domain.security.HybridTlsTransportPolicy
import com.example.domain.security.SafePublicEndpointDns
import com.example.domain.security.SafePublicEndpointInterceptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Live network probe engine for PulseNet Module 7:
 *  - Cold-connection EventListener timing breakdown (DNS -> TCP -> TLS -> TTFB)
 *  - System DNS vs. DNS-over-HTTPS (Cloudflare DoH JSON) latency comparison
 *  - HTTP/3 (QUIC `Alt-Svc`) advertisement detection
 *  - Bounded 12-probe burst packet loss & p50/p95/p99 micro-jitter sweep (with 1 warm-up trim)
 *  - Zero-permission VPN / Private DNS / redacted HTTP Proxy & Battery/Power runtime inspection
 *
 * Every outbound URL passes strict public-endpoint validation and pinned public DNS resolution.
 */
class ProtocolAndBurstDiagnosticsInspector(
    private val connectivityMonitor: ConnectivityMonitor,
    private val powerRuntimeInspector: DevicePowerRuntimeInspector? = null,
    private val baseClient: OkHttpClient? = null
) {

    suspend fun runAudit(
        target: ProtocolSuiteTarget,
        settings: UserSettings,
        controlPlaneBaseUrl: String,
        burstProbeCount: Int = DEFAULT_BURST_PROBES,
        onProgress: (String) -> Unit = {}
    ): ProtocolSuiteAuditResult = withContext(Dispatchers.IO) {
        val targetUrl = resolveTargetUrl(target, controlPlaneBaseUrl)
        require(targetUrl.startsWith("https://", ignoreCase = true)) {
            "Selected probe target must use HTTPS."
        }
        when (val validation = CustomEndpointValidator.validateUrl(targetUrl)) {
            is EndpointValidationResult.Rejected -> throw IllegalArgumentException(validation.reason)
            is EndpointValidationResult.Allowed -> Unit
        }
        val host = runCatching { URI(targetUrl).host.orEmpty() }.getOrDefault("")
        require(host.isNotBlank()) { "Target hostname could not be parsed." }

        // 1. System DNS vs. DoH latency comparison
        onProgress("Comparing System DNS vs. DoH latency…")
        coroutineContext.ensureActive()
        val systemDnsMs = measureSystemDnsMs(host)
        val dohDnsMs = measureCloudflareDohMs(host)

        // 2. Cold handshake timing breakdown (DNS / TCP / TLS / TTFB) + Alt-Svc HTTP/3 check
        onProgress("Measuring TCP/TLS handshake & HTTP/3 Alt-Svc…")
        coroutineContext.ensureActive()
        val timing = measureColdHandshakeAndProtocol(
            url = targetUrl,
            systemDnsMs = systemDnsMs,
            dohDnsMs = dohDnsMs
        )

        // 3. 12-probe burst packet-loss & micro-jitter sweep (warm-up trimmed)
        val clampedCount = burstProbeCount.coerceIn(4, 16)
        onProgress("Running $clampedCount-probe burst packet-loss & jitter sweep…")
        val burstRtts = runBurstPacketLossSweep(targetUrl, clampedCount)
        val burstMetrics = ProtocolBurstPrivacyEvaluator.computeBurstMetrics(burstRtts)

        // 4. Privacy posture (VPN / Private DNS / redacted HTTP Proxy) + Power runtime audit
        onProgress("Inspecting VPN, Private DNS & battery guardrails…")
        val env = connectivityMonitor.snapshot()
        val linkPrivacy = connectivityMonitor.captureLinkPrivacySignals()
        val privacyPosture = ProtocolBurstPrivacyEvaluator.evaluatePrivacyPosture(
            env = env,
            privateDnsActive = linkPrivacy.privateDnsActive,
            privateDnsServerName = linkPrivacy.privateDnsServerName,
            httpProxyHost = linkPrivacy.httpProxyHost,
            httpProxyPort = linkPrivacy.httpProxyPort,
            dohReachable = dohDnsMs != null
        )

        val powerSnapshot: DevicePowerRuntimeSnapshot = powerRuntimeInspector?.captureSnapshot(
            requireBatteryNotLow = settings.requireBatteryNotLow,
            requireCharging = settings.requireChargingForBackground
        ) ?: DevicePowerRuntimeSnapshot(
            batteryPercent = 100,
            isCharging = false,
            isPowerSaveMode = false,
            isDeviceIdleDoze = false,
            dataSaverStatus = com.example.domain.diagnostics.DataSaverStatus.UNKNOWN,
            decision = ProtocolBurstPrivacyEvaluator.evaluateBackgroundExecution(
                batteryPercent = 100,
                isCharging = false,
                isPowerSaveMode = false,
                isDeviceIdleDoze = false,
                dataSaverStatus = com.example.domain.diagnostics.DataSaverStatus.UNKNOWN,
                requireBatteryNotLow = settings.requireBatteryNotLow,
                requireCharging = settings.requireChargingForBackground
            )
        )

        val overallScore = ProtocolBurstPrivacyEvaluator.computeOverallScore(
            timing = timing,
            burst = burstMetrics,
            privacy = privacyPosture
        )
        val recommendations = ProtocolBurstPrivacyEvaluator.buildRecommendations(
            timing = timing,
            burst = burstMetrics,
            privacy = privacyPosture,
            power = powerSnapshot
        )

        ProtocolSuiteAuditResult(
            target = target,
            targetLabel = target.label,
            targetHost = host,
            protocolTiming = timing,
            burstMetrics = burstMetrics,
            privacyPosture = privacyPosture,
            powerRuntime = powerSnapshot,
            overallScore = overallScore,
            recommendations = recommendations,
            measuredAtMillis = System.currentTimeMillis()
        )
    }

    private fun resolveTargetUrl(
        target: ProtocolSuiteTarget,
        controlPlaneBaseUrl: String
    ): String {
        return when (target) {
            ProtocolSuiteTarget.CLOUDFLARE_EDGE -> target.defaultUrl
            ProtocolSuiteTarget.GOOGLE_EDGE -> target.defaultUrl
            ProtocolSuiteTarget.CONTROL_PLANE -> {
                val base = controlPlaneBaseUrl.trim().trimEnd('/')
                require(base.isNotBlank()) {
                    "Configure a Cloud Control Plane HTTPS URL in Settings before scanning it."
                }
                "$base/v1/diagnostics/edge-profile"
            }
        }
    }

    private fun measureSystemDnsMs(host: String): Double? {
        return runCatching {
            val start = System.nanoTime()
            val addresses = InetAddress.getAllByName(host)
            val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
            val publicOnly = addresses.any { CustomEndpointValidator.checkAddressRestriction(it) == null }
            if (publicOnly) elapsedMs else null
        }.getOrNull()
    }

    private fun measureCloudflareDohMs(host: String): Double? {
        val dohUrl = "https://cloudflare-dns.com/dns-query?name=$host&type=A"
        if (!CustomEndpointValidator.validateUrl(dohUrl).isAllowed) return null
        val client = buildSafeClient(reusePool = false)
        val request = Request.Builder()
            .url(dohUrl)
            .header("Accept", "application/dns-json")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .get()
            .build()

        return runCatching {
            val start = System.nanoTime()
            client.newCall(request).execute().use { response ->
                val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
                if (response.isSuccessful) elapsedMs else null
            }
        }.getOrNull()
    }

    private fun measureColdHandshakeAndProtocol(
        url: String,
        systemDnsMs: Double?,
        dohDnsMs: Double?
    ): ProtocolTimingBreakdown {
        val listener = HandshakeTimingListener()
        val client = buildSafeClient(reusePool = false, eventListener = listener)
        val request = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .get()
            .build()

        val wallStart = System.nanoTime()
        client.newCall(request).execute().use { response ->
            val wallMs = ((System.nanoTime() - wallStart) / 1_000_000.0).coerceAtLeast(0.1)
            val altSvc = response.header("Alt-Svc")
            val (http3Adv, altSvcSummary) = ProtocolBurstPrivacyEvaluator.parseAltSvcForHttp3(altSvc)
            val proto = when (response.protocol) {
                Protocol.HTTP_2 -> "HTTP/2 (h2)"
                Protocol.HTTP_1_1 -> "HTTP/1.1"
                Protocol.QUIC, Protocol.H2_PRIOR_KNOWLEDGE -> response.protocol.toString()
                else -> response.protocol.toString()
            }

            val dnsMs = listener.dnsMs ?: (systemDnsMs ?: 0.0)
            val tcpMs = listener.tcpMs ?: 0.0
            val tlsMs = listener.tlsMs ?: 0.0
            val ttfbMs = listener.ttfbMs ?: (wallMs - dnsMs - tcpMs - tlsMs).coerceAtLeast(0.5)
            val totalMs = maxOf(wallMs, dnsMs + tcpMs + tlsMs + ttfbMs)

            return ProtocolTimingBreakdown(
                dnsMs = dnsMs,
                tcpMs = tcpMs,
                tlsMs = tlsMs,
                ttfbMs = ttfbMs,
                totalMs = totalMs,
                negotiatedProtocol = proto,
                http3Advertised = http3Adv,
                altSvcSummary = altSvcSummary,
                systemDnsMs = systemDnsMs,
                dohDnsMs = dohDnsMs
            )
        }
    }

    private suspend fun runBurstPacketLossSweep(
        url: String,
        probeCount: Int
    ): List<Double?> {
        val client = buildSafeClient(reusePool = true)
        val request = Request.Builder()
            .url(url)
            .head()
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .build()

        // Explicit 1-probe warm-up trimmed before recording burst samples
        runCatching { client.newCall(request).execute().close() }

        val samples = ArrayList<Double?>(probeCount)
        for (i in 0 until probeCount) {
            coroutineContext.ensureActive()
            val start = System.nanoTime()
            val rttMs: Double? = try {
                client.newCall(request).execute().use { response ->
                    val elapsed = (System.nanoTime() - start) / 1_000_000.0
                    if (response.code in 200..499) elapsed else null
                }
            } catch (_: IOException) {
                null
            }
            samples.add(rttMs)
            if (i < probeCount - 1) {
                delay(BURST_INTERVAL_MS)
            }
        }
        return samples
    }

    private fun buildSafeClient(
        reusePool: Boolean,
        eventListener: EventListener? = null
    ): OkHttpClient {
        val builder = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectionSpecs(HybridTlsTransportPolicy.connectionSpecs())
            .dns(SafePublicEndpointDns())
            .connectionPool(
                if (reusePool) ConnectionPool(2, 15, TimeUnit.SECONDS)
                else ConnectionPool(0, 1, TimeUnit.MILLISECONDS)
            )
        val hasSafeInterceptor = baseClient?.interceptors?.any { it is SafePublicEndpointInterceptor } == true
        if (!hasSafeInterceptor) {
            builder.addInterceptor(SafePublicEndpointInterceptor())
        }
        if (eventListener != null) {
            builder.eventListener(eventListener)
        }
        return builder.build()
    }

    private class HandshakeTimingListener : EventListener() {
        private var dnsStartNs: Long = 0L
        private var connectStartNs: Long = 0L
        private var tlsStartNs: Long = 0L
        private var reqDoneNs: Long = 0L

        @Volatile var dnsMs: Double? = null
        @Volatile var tcpMs: Double? = null
        @Volatile var tlsMs: Double? = null
        @Volatile var ttfbMs: Double? = null

        override fun dnsStart(call: Call, domainName: String) {
            dnsStartNs = System.nanoTime()
        }

        override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
            if (dnsStartNs > 0L) {
                dnsMs = ((System.nanoTime() - dnsStartNs) / 1_000_000.0).coerceAtLeast(0.0)
            }
        }

        override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
            connectStartNs = System.nanoTime()
        }

        override fun secureConnectStart(call: Call) {
            val now = System.nanoTime()
            if (connectStartNs > 0L) {
                tcpMs = ((now - connectStartNs) / 1_000_000.0).coerceAtLeast(0.0)
            }
            tlsStartNs = now
        }

        override fun secureConnectEnd(call: Call, handshake: Handshake?) {
            if (tlsStartNs > 0L) {
                tlsMs = ((System.nanoTime() - tlsStartNs) / 1_000_000.0).coerceAtLeast(0.0)
            }
        }

        override fun requestHeadersEnd(call: Call, request: Request) {
            reqDoneNs = System.nanoTime()
        }

        override fun responseHeadersStart(call: Call) {
            if (reqDoneNs > 0L) {
                ttfbMs = ((System.nanoTime() - reqDoneNs) / 1_000_000.0).coerceAtLeast(0.0)
            }
        }
    }

    companion object {
        const val DEFAULT_BURST_PROBES = 12
        private const val BURST_INTERVAL_MS = 35L
    }
}
