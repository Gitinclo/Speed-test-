package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.domain.diagnostics.ConcurrencyBenchmarkAnalyzer
import com.example.domain.diagnostics.ConcurrencySweepPreset
import com.example.domain.diagnostics.DiagnosticModuleState
import com.example.domain.diagnostics.SocketArchitectureProfile
import com.example.domain.diagnostics.SocketEfficiencyCalculator
import com.example.domain.diagnostics.SocketLabConfig
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.theme.PulseNetTheme
import com.example.ui.viewmodel.DiagnosticsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SocketEfficiencyAndConcurrencyTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun socketEfficiencyCalculator_models16MillionEndpointsIn10GbWithKernelBypass() {
        val report = SocketEfficiencyCalculator.evaluate(
            SocketLabConfig(targetConnections = 16_000_000L, ramBudgetGb = 10)
        )

        assertTrue(report.ipv4PortCeilingExceeded)
        assertEquals(245L, report.ipv4IpsRequiredAt65kPorts)

        val rust = report.comparisons.first { it.profile == SocketArchitectureProfile.RUST_SMOLTCP_AF_XDP }
        val epoll = report.comparisons.first { it.profile == SocketArchitectureProfile.LINUX_EPOLL_KERNEL }
        val process = report.comparisons.first { it.profile == SocketArchitectureProfile.PROCESS_PER_CONN }

        assertTrue("Rust smoltcp + AF_XDP should fit 16M idle endpoints inside 10 GB", rust.fitsInRamBudget)
        assertFalse("Linux kernel epoll should overflow 10 GB at 16M endpoints", epoll.fitsInRamBudget)
        assertFalse("Process-per-connection should overflow 10 GB", process.fitsInRamBudget)
        assertTrue(rust.memorySavingsVsEpollX > 13.0)
    }

    @Test
    fun socketEfficiencyCalculator_underIpv4PortCeilingDoesNotFlagPortOverflow() {
        val report = SocketEfficiencyCalculator.evaluate(
            SocketLabConfig(targetConnections = 10_000L, ramBudgetGb = 2)
        )

        assertFalse(report.ipv4PortCeilingExceeded)
        assertEquals(1L, report.ipv4IpsRequiredAt65kPorts)
        val nodeSlab = report.comparisons.first { it.profile == SocketArchitectureProfile.NODE_SLAB_EVENT_LOOP }
        assertTrue(nodeSlab.fitsInRamBudget)
    }

    @Test
    fun concurrencyBenchmarkAnalyzer_computesPercentilesReuseAndScalingEfficiency() {
        val tier1 = ConcurrencyBenchmarkAnalyzer.buildTierMetric(
            concurrencyLevel = 1,
            latenciesMs = listOf(20.0, 22.0, 24.0, 26.0),
            failedRequests = 0,
            elapsedMs = 100.0,
            totalConnectionsAcquired = 4,
            newConnectionsOpened = 1,
            heapDeltaKb = 32L
        )
        val tier8 = ConcurrencyBenchmarkAnalyzer.buildTierMetric(
            concurrencyLevel = 8,
            latenciesMs = List(16) { idx -> 25.0 + idx * 1.5 },
            failedRequests = 0,
            elapsedMs = 80.0,
            totalConnectionsAcquired = 16,
            newConnectionsOpened = 8,
            heapDeltaKb = 128L
        )

        assertEquals(0.75, tier1.reusedConnectionRatio, 0.01)
        assertEquals(0.50, tier8.reusedConnectionRatio, 0.01)
        assertTrue(tier8.p99Ms >= tier8.p95Ms)
        assertTrue(tier8.p95Ms >= tier8.p50Ms)

        val summary = ConcurrencyBenchmarkAnalyzer.summarize(
            targetHost = "speed.cloudflare.com",
            preset = ConcurrencySweepPreset.QUICK_SWEEP,
            tiers = listOf(tier1, tier8),
            measuredAtMillis = 1_700_000_000_000L
        )

        assertEquals(8, summary.optimalConcurrency)
        assertTrue(summary.peakRequestsPerSecond > tier1.requestsPerSecond)
        assertTrue(summary.scalingEfficiencyPercent in 1.0..100.0)
        assertTrue(summary.verdictHeadline.contains("8 Parallel Streams"))
    }

    @Test
    fun diagnosticsScreen_socketLabAndConcurrencyCardsRenderAndRespondToInteractions() {
        val readyConcurrency = ConcurrencyBenchmarkAnalyzer.summarize(
            targetHost = "speed.cloudflare.com",
            preset = ConcurrencySweepPreset.QUICK_SWEEP,
            tiers = listOf(
                ConcurrencyBenchmarkAnalyzer.buildTierMetric(
                    concurrencyLevel = 1,
                    latenciesMs = listOf(18.0, 20.0),
                    failedRequests = 0,
                    elapsedMs = 50.0,
                    totalConnectionsAcquired = 2,
                    newConnectionsOpened = 1,
                    heapDeltaKb = 16L
                ),
                ConcurrencyBenchmarkAnalyzer.buildTierMetric(
                    concurrencyLevel = 16,
                    latenciesMs = List(16) { 24.0 },
                    failedRequests = 0,
                    elapsedMs = 40.0,
                    totalConnectionsAcquired = 16,
                    newConnectionsOpened = 8,
                    heapDeltaKb = 96L
                )
            )
        )

        var state by mutableStateOf(
            DiagnosticsUiState(
                socketLabConfig = SocketLabConfig(targetConnections = 10_000L, ramBudgetGb = 10),
                socketLabReport = SocketEfficiencyCalculator.evaluate(
                    SocketLabConfig(targetConnections = 10_000L, ramBudgetGb = 10)
                ),
                concurrencyBenchmark = DiagnosticModuleState.Ready(readyConcurrency)
            )
        )

        composeRule.setContent {
            PulseNetTheme {
                DiagnosticsScreen(
                    uiState = state,
                    onRunAll = {},
                    onCancelAll = {},
                    onRunLanWan = {},
                    onRunDualStack = {},
                    onRunMultiRegion = {},
                    onSelectSocketLabConnections = { count ->
                        val nextCfg = state.socketLabConfig.copy(targetConnections = count)
                        state = state.copy(
                            socketLabConfig = nextCfg,
                            socketLabReport = SocketEfficiencyCalculator.evaluate(nextCfg)
                        )
                    },
                    onSelectSocketLabRamGb = { ram ->
                        val nextCfg = state.socketLabConfig.copy(ramBudgetGb = ram)
                        state = state.copy(
                            socketLabConfig = nextCfg,
                            socketLabReport = SocketEfficiencyCalculator.evaluate(nextCfg)
                        )
                    },
                    onSelectConcurrencyPreset = { preset ->
                        state = state.copy(selectedConcurrencyPreset = preset)
                    }
                )
            }
        }

        // Concurrency benchmark card & verdict banner render
        composeRule.onNodeWithTag("diag_concurrency_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("concurrency_verdict_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("concurrency_preset_FULL_SWEEP").performScrollTo().performClick()
        assertEquals(ConcurrencySweepPreset.FULL_SWEEP, state.selectedConcurrencyPreset)

        // Socket Efficiency Lab reacts to 16M endpoint selection and shows IPv4 port ceiling banner
        composeRule.onNodeWithTag("socket_efficiency_lab_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("socket_lab_conn_16000000").performScrollTo().performClick()
        composeRule.onNodeWithTag("socket_lab_ipv4_ceiling_banner").performScrollTo().assertIsDisplayed()
        assertEquals(16_000_000L, state.socketLabConfig.targetConnections)
    }
}
