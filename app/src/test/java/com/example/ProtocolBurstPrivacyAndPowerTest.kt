package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.network.DevicePowerRuntimeInspector
import com.example.domain.diagnostics.DataSaverStatus
import com.example.domain.diagnostics.DevicePowerRuntimeSnapshot
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.PrivacyPostureGrade
import com.example.domain.diagnostics.ProtocolBurstPrivacyEvaluator
import com.example.domain.diagnostics.ProtocolSuiteAuditResult
import com.example.domain.diagnostics.ProtocolSuiteTarget
import com.example.domain.diagnostics.ProtocolTimingBreakdown
import com.example.domain.model.NetworkEnvironment
import com.example.domain.model.NetworkTransport
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.DiagnosticsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProtocolBurstPrivacyAndPowerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `Alt-Svc parser detects HTTP3 h3 advertisements and ignores non-h3 headers`() {
        val (adv1, summary1) = ProtocolBurstPrivacyEvaluator.parseAltSvcForHttp3(
            """h3=":443"; ma=86400, h3-29=":443"; ma=86400"""
        )
        assertTrue(adv1)
        assertEquals("h3 (:443)", summary1)

        val (adv2, summary2) = ProtocolBurstPrivacyEvaluator.parseAltSvcForHttp3(
            """h2=":443"; ma=3600"""
        )
        assertFalse(adv2)
        assertNull(summary2)

        val (adv3, summary3) = ProtocolBurstPrivacyEvaluator.parseAltSvcForHttp3(null)
        assertFalse(adv3)
        assertNull(summary3)
    }

    @Test
    fun `burst packet loss evaluator computes exact loss percent, percentiles, RFC3550 jitter, and spike flags`() {
        val samples = listOf<Double?>(
            12.0, 14.0, 13.0, 15.0,
            null, // 1 lost packet
            14.0, 58.0, // clear jitter spike (> p50 * 1.65 and +15ms)
            13.0, 14.0, 15.0, 13.0, 14.0
        )
        val metrics = ProtocolBurstPrivacyEvaluator.computeBurstMetrics(samples)

        assertEquals(12, metrics.sentCount)
        assertEquals(11, metrics.receivedCount)
        assertEquals(1, metrics.lostCount)
        assertEquals(8.333, metrics.lossPercent, 0.05)
        assertNotNull(metrics.p50Ms)
        assertNotNull(metrics.p95Ms)
        assertNotNull(metrics.p99Ms)
        assertEquals(14.0, metrics.p50Ms!!, 0.01)
        assertEquals(58.0, metrics.p95Ms!!, 0.01)
        assertTrue((metrics.jitterMs ?: 0.0) > 5.0)
        assertEquals(12, metrics.slots.size)
        assertFalse(metrics.slots[4].succeeded)
        assertTrue(metrics.slots[6].isJitterSpike)
        assertTrue(metrics.stabilityScore in 1..85)
    }

    @Test
    fun `privacy posture evaluator redacts proxy credentials and masks IPv4 octets`() {
        val redactedCredProxy = ProtocolBurstPrivacyEvaluator.redactProxySummary(
            host = "http://alice:superSecret123@10.24.88.19/proxy?token=abc",
            port = 8080
        )
        assertEquals("10.24.x.x:8080", redactedCredProxy)
        assertFalse(redactedCredProxy!!.contains("alice"))
        assertFalse(redactedCredProxy.contains("superSecret123"))

        val hardened = ProtocolBurstPrivacyEvaluator.evaluatePrivacyPosture(
            env = NetworkEnvironment(
                transport = NetworkTransport.WIFI,
                isConnected = true,
                isVpn = true,
                wifiRssiDbm = -54,
                wifiLinkSpeedMbps = 866,
                wifiFrequencyMhz = 5180
            ),
            privateDnsActive = true,
            privateDnsServerName = "one.one.one.one",
            httpProxyHost = null,
            httpProxyPort = null,
            dohReachable = true
        )
        assertEquals(PrivacyPostureGrade.HARDENED, hardened.grade)
        assertEquals("one.one.one.one", hardened.privateDnsHostRedacted)

        val proxyAdvisory = ProtocolBurstPrivacyEvaluator.evaluatePrivacyPosture(
            env = NetworkEnvironment(transport = NetworkTransport.WIFI, isConnected = true, isVpn = false),
            privateDnsActive = false,
            privateDnsServerName = null,
            httpProxyHost = "corp-proxy.internal",
            httpProxyPort = 3128,
            dohReachable = true
        )
        assertEquals(PrivacyPostureGrade.ADVISORY, proxyAdvisory.grade)
        assertTrue(proxyAdvisory.httpProxyDetected)
        assertEquals("corp-proxy.internal:3128", proxyAdvisory.httpProxySummaryRedacted)
    }

    @Test
    fun `adaptive background execution evaluator defers on Power Saver, Data Saver, Doze, and low battery`() {
        val powerSave = ProtocolBurstPrivacyEvaluator.evaluateBackgroundExecution(
            batteryPercent = 80,
            isCharging = false,
            isPowerSaveMode = true,
            isDeviceIdleDoze = false,
            dataSaverStatus = DataSaverStatus.DISABLED
        )
        assertFalse(powerSave.allowed)
        assertTrue(powerSave.reason.contains("Power Saver"))

        val dataSaver = ProtocolBurstPrivacyEvaluator.evaluateBackgroundExecution(
            batteryPercent = 80,
            isCharging = true,
            isPowerSaveMode = false,
            isDeviceIdleDoze = false,
            dataSaverStatus = DataSaverStatus.ENABLED_RESTRICTED
        )
        assertFalse(dataSaver.allowed)
        assertTrue(dataSaver.reason.contains("Data Saver"))

        val lowBattery = ProtocolBurstPrivacyEvaluator.evaluateBackgroundExecution(
            batteryPercent = 14,
            isCharging = false,
            isPowerSaveMode = false,
            isDeviceIdleDoze = false,
            dataSaverStatus = DataSaverStatus.DISABLED,
            requireBatteryNotLow = true
        )
        assertFalse(lowBattery.allowed)
        assertTrue(lowBattery.reason.contains("14%"))

        val chargingLowBattery = ProtocolBurstPrivacyEvaluator.evaluateBackgroundExecution(
            batteryPercent = 14,
            isCharging = true,
            isPowerSaveMode = false,
            isDeviceIdleDoze = false,
            dataSaverStatus = DataSaverStatus.DISABLED,
            requireBatteryNotLow = true,
            requireCharging = true
        )
        assertTrue(chargingLowBattery.allowed)
    }

    @Test
    fun `DevicePowerRuntimeInspector captures valid snapshot without extra permissions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inspector = DevicePowerRuntimeInspector(context)
        val snapshot = inspector.captureSnapshot(requireBatteryNotLow = true, requireCharging = false)
        assertTrue(snapshot.batteryPercent in 0..100)
        assertNotNull(snapshot.decision.reason)
    }

    @Test
    fun `DiagnosticsScreen Module 7 renders Protocol Waterfall, Burst Loss, Privacy, Power, and expandable insights`() {
        val timing = ProtocolTimingBreakdown(
            dnsMs = 14.2,
            tcpMs = 18.5,
            tlsMs = 24.0,
            ttfbMs = 31.3,
            totalMs = 88.0,
            negotiatedProtocol = "HTTP/2 (h2)",
            http3Advertised = true,
            altSvcSummary = "h3 (:443)",
            systemDnsMs = 16.0,
            dohDnsMs = 12.4
        )
        val burst = ProtocolBurstPrivacyEvaluator.computeBurstMetrics(
            listOf(12.0, 13.0, 12.5, 14.0, 13.0, 12.8, 13.4, 14.2, 12.9, 13.1, 13.5, 12.7)
        )
        val privacy = ProtocolBurstPrivacyEvaluator.evaluatePrivacyPosture(
            env = NetworkEnvironment(
                transport = NetworkTransport.WIFI,
                isConnected = true,
                isVpn = true,
                wifiRssiDbm = -52,
                wifiLinkSpeedMbps = 1200,
                wifiFrequencyMhz = 5200
            ),
            privateDnsActive = true,
            privateDnsServerName = "dns.google",
            httpProxyHost = null,
            httpProxyPort = null,
            dohReachable = true
        )
        val power = DevicePowerRuntimeSnapshot(
            batteryPercent = 82,
            isCharging = false,
            isPowerSaveMode = false,
            isDeviceIdleDoze = false,
            dataSaverStatus = DataSaverStatus.DISABLED,
            decision = ProtocolBurstPrivacyEvaluator.evaluateBackgroundExecution(
                batteryPercent = 82,
                isCharging = false,
                isPowerSaveMode = false,
                isDeviceIdleDoze = false,
                dataSaverStatus = DataSaverStatus.DISABLED
            )
        )
        val audit = ProtocolSuiteAuditResult(
            target = ProtocolSuiteTarget.CLOUDFLARE_EDGE,
            targetLabel = ProtocolSuiteTarget.CLOUDFLARE_EDGE.label,
            targetHost = "speed.cloudflare.com",
            protocolTiming = timing,
            burstMetrics = burst,
            privacyPosture = privacy,
            powerRuntime = power,
            overallScore = ProtocolBurstPrivacyEvaluator.computeOverallScore(timing, burst, privacy),
            recommendations = ProtocolBurstPrivacyEvaluator.buildRecommendations(timing, burst, privacy, power),
            measuredAtMillis = System.currentTimeMillis()
        )

        var selectedTarget: ProtocolSuiteTarget? = null
        composeTestRule.setContent {
            PulseNetTheme {
                DiagnosticsScreen(
                    uiState = DiagnosticsUiState(
                        selectedProtocolTarget = ProtocolSuiteTarget.CLOUDFLARE_EDGE,
                        protocolSuiteAudit = DiagnosticModuleState.Ready(audit)
                    ),
                    onRunAll = {},
                    onCancelAll = {},
                    onRunLanWan = {},
                    onRunDualStack = {},
                    onRunMultiRegion = {},
                    onSelectProtocolTarget = { selectedTarget = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("diag_protocol_suite_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("protocol_http3_badge").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("protocol_waterfall_canvas").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("burst_loss_strip_canvas").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("privacy_posture_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("power_runtime_strip").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("protocol_target_google_edge").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(ProtocolSuiteTarget.GOOGLE_EDGE, selectedTarget)

        composeTestRule.onNodeWithTag("protocol_recommendations_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("protocol_recommendations_list").performScrollTo().assertIsDisplayed()
    }
}
