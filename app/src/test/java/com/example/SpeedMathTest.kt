package com.example

import com.example.domain.math.SpeedMath
import com.example.domain.model.SpeedUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedMathTest {

    @Test
    fun `bytesToMbps uses decimal megabits conversion`() {
        // 125,000,000 bytes in 10 seconds = 100.0 Mbps
        val mbps = SpeedMath.bytesToMbps(bytes = 125_000_000L, durationMillis = 10_000L)
        assertEquals(100.0, mbps, 0.001)
    }

    @Test
    fun `convertMbpsForUnit divides by 8 for MB per second`() {
        assertEquals(100.0, SpeedMath.convertMbpsForUnit(100.0, SpeedUnit.MBPS), 0.001)
        assertEquals(12.5, SpeedMath.convertMbpsForUnit(100.0, SpeedUnit.MB_PER_SEC), 0.001)
    }

    @Test
    fun `calculateSteadyStateMbps trims slow start warm up window`() {
        // 0..1500ms accumulates 10 MB; 1500..11500ms (10s) accumulates +250 MB (200 Mbps)
        val snapshots = listOf(
            0L to 0L,
            1_000L to 5_000_000L,
            1_500L to 10_000_000L,
            6_500L to 135_000_000L,
            11_500L to 260_000_000L
        )
        val steadyMbps = SpeedMath.calculateSteadyStateMbps(snapshots, warmUpMillis = 1_500L)
        assertEquals(200.0, steadyMbps, 0.01)
    }

    @Test
    fun `computePingAndJitter discards slowest outlier and computes consecutive variance`() {
        // Chronological: [10.0, 12.0, 14.0, 200.0, 12.0] -> discards 200.0 -> [10.0, 12.0, 14.0, 12.0]
        // Mean = 48 / 4 = 12.0 ms; Consecutive deltas = |12-10|=2, |14-12|=2, |12-14|=2 -> Jitter = 2.0 ms
        val result = SpeedMath.computePingAndJitter(listOf(10.0, 12.0, 14.0, 200.0, 12.0))
        assertEquals(4, result.trimmedCount)
        assertEquals(12.0, result.pingMs, 0.01)
        assertEquals(2.0, result.jitterMs, 0.01)
    }

    @Test
    fun `speedToGaugeProgress is monotonic between 0 and 1`() {
        val points = listOf(0.0, 10.0, 25.0, 50.0, 100.0, 250.0, 500.0, 1000.0, 2500.0)
        val mapped = points.map { SpeedMath.speedToGaugeProgress(it) }
        assertEquals(0f, mapped.first(), 0.001f)
        assertEquals(1f, mapped.last(), 0.001f)
        for (i in 0 until mapped.lastIndex) {
            assertTrue(mapped[i] <= mapped[i + 1])
        }
    }

    @Test
    fun `url normalization and validation handles trailing slash and blocks private SSRF targets`() {
        assertEquals("https://speed.example.com", SpeedMath.normalizeBaseUrl("  https://speed.example.com/  "))
        assertTrue(SpeedMath.isValidHttpUrl("https://speed.example.com/"))
        assertTrue(SpeedMath.isValidHttpUrl("http://speed.example.com:8080"))
        assertFalse(SpeedMath.isValidHttpUrl("http://192.168.1.50:8080"))
        assertFalse(SpeedMath.isValidHttpUrl("http://127.0.0.1:8080"))
        assertFalse(SpeedMath.isValidHttpUrl("ftp://speed.example.com"))
        assertFalse(SpeedMath.isValidHttpUrl("not a url"))
    }
}
