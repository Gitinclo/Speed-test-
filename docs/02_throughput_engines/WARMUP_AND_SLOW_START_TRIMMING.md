# Warm-Up & TCP Slow-Start Trimming Specification

> **Document ID:** `ST-02-17`  
> **Domain 02:** Throughput & Bandwidth Engines  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Throughput Sampling Windows](./THROUGHPUT_SAMPLING_WINDOWS.md) · [Next: Moving Average & Percentiles →](./MOVING_AVERAGE_AND_PERCENTILES.md)

---

## 1. Why TCP Slow-Start Distorts Naive Speed Tests

Every new TCP connection begins in **Slow Start** (RFC 5681 / CUBIC / BBR Startup) with a modest initial congestion window (`IW10 ≈ 14.6 KB`). Reaching full saturation on a 500 Mbps link with a 30 ms RTT requires growing `cwnd` to the Bandwidth-Delay Product:

$$\text{BDP} = \frac{500 \times 10^6 \text{ bps}}{8} \times 0.030 \text{ s} \approx 1.875 \text{ MB}$$

Doubling `cwnd` each RTT from `14.6 KB` to `1.875 MB` takes $\lceil \log_2(1875 / 14.6) \rceil = 8\text{ RTTs} \approx 240\text{ ms}$ (plus TLS 1.3 + HTTP/2 framing setup and radio RRC ramp-up on cellular networks, often reaching **800–1,400 ms**).

If a speed test divides total transferred bytes by total wall time from $t = 0$, the initial ramp drags down reported throughput by **10%–25%**. Conversely, reporting peak instantaneous bursts misleads users on ISP "PowerBoost" links.

---

## 2. Two-Stage Steady-State Estimation Algorithm (`SpeedMath`)

PulseNet implements a deterministic two-stage warm-up discard + trimmed-mean pipeline shared by both `measureDownload` and `measureUpload`:

```text
Throughput (Mbps)
  ▲
  │        ┌─ Warm-Up Zone (Excluded from Final Score) ─┐
  │        │                                            │   Steady-State Window (Scored)
  │        │                 ╭───────────╮    ╭─────────┼────────────────────────────────╮
  │        │            ╭────╯           ╰────╯         │  Drop bottom 10% & top 10%     │
  │        │       ╭────╯                               │  Average inner 80% samples     │
  │        │   ╭───╯                                    │                                │
  │        ╰───╯                                        │                                │
  └────────┴────────────────────────────────────────────┴────────────────────────────────▶ t
         t = 0                                   t = warmUpMs (1.5s)               t = 12s
```

### Stage 1: Warm-Up Window Marking (`SpeedTestEngine.launchSampler`)
- Every `100 ms`, the sampler computes a `600 ms` sliding-window speed (`SpeedMath.calculateWindowMbps`) and appends `SpeedSample(elapsedMs, mbps, isWarmUp = elapsed < warmUpMillis)`.
- **Foreground Default:** `warmUpMillis = 1_500L` (`1.5 s`).
- **Compact Background Check:** `warmUpMillis = 1_000L` (`1.0 s` out of `4 s`).
- **UI Transparency:** `CircularSpeedGauge` displays a `"WARM-UP"` pill during `isWarmUp == true` and switches to `"STEADY"` once steady-state scoring begins; `RealtimeBandwidthChart` shades `[0 .. warmUpMillis]` with a vertical dashed divider so users visually understand why initial ramp samples are excluded.

### Stage 2: 10% Trimmed Mean (`SpeedMath.calculateTrimmedMeanMbps`)
1. Filter all collected `SpeedSample` entries where `!isWarmUp && mbps.isFinite() && mbps > 0.0`.
2. Sort the steady-state sample values ascending: $s_0 \le s_1 \le \dots \le s_{n-1}$.
3. Require at least $n \ge 5$ steady-state samples.
4. Compute symmetric trim count:
   $$k = \min\left(\lfloor 0.10 \cdot n \rfloor,\; \left\lfloor \frac{n - 1}{2} \right\rfloor\right)$$
5. Discard the lowest $k$ samples (momentary radio stalls / GC pauses) and highest $k$ samples (short ISP burst spikes), then compute the arithmetic mean of $s_k \dots s_{n-k-1}$.

### Fallback: Cumulative Post-Warm-Up Delta (`SpeedMath.calculateSteadyStateMbps`)
When fewer than 5 post-warm-up samples exist (for example, when a fast fiber connection hits an active `50 MB` user data cap in under 2 seconds):
1. Locate the latest snapshot `baseline` with `elapsedMs <= warmUpMillis`.
2. Compute:
   $$\text{Mbps}_{\text{fallback}} = \text{bytesToMbps}(\text{last.bytes} - \text{baseline.bytes},\; \text{last.ms} - \text{baseline.ms})$$
3. If the entire run ended before `warmUpMillis`, fall back cleanly to `bytesToMbps(last.bytes, last.ms)`.

---

## 3. Worked Numerical Example

Suppose a 12-second download records 15 warm-up samples (`0.1s..1.5s`, averaging `140 Mbps`) and 100 post-warm-up samples (`1.6s..11.5s`):
- Lowest 10 steady samples (brief Wi-Fi interference dips): `210–270 Mbps` → **trimmed (`k = 10`)**.
- Highest 10 steady samples (burst jitter spikes): `385–430 Mbps` → **trimmed (`k = 10`)**.
- Inner 80 samples: tightly clustered around **`342.4 Mbps`** → reported `steadyStateMbps = 342.4`.

A naive `totalBytes / totalTime` calculation would have under-reported `~312 Mbps` due to the 1.5s slow-start ramp, while a naive peak reporter would have over-reported `430 Mbps`.

---

## 4. Verification Matrix

- Warm-up samples (`isWarmUp == true`) MUST never alter `calculateTrimmedMeanMbps()` output.
- Non-finite (`NaN`, `Infinity`) and `<= 0.0` samples MUST be filtered prior to sorting.
- Sample lists with `< 5` steady-state points MUST return `null` from `calculateTrimmedMeanMbps()` so the engine seamlessly falls back to `calculateSteadyStateMbps()`.

---

## 5. Related Specifications

- [Download Engine Spec](./DOWNLOAD_ENGINE_SPEC.md)
- [Upload Engine Spec](./UPLOAD_ENGINE_SPEC.md)
- [Throughput Trimmed Mean Formula](../15_algorithms_and_math_models/THROUGHPUT_TRIMMED_MEAN_FORMULA.md)
- [Realtime Sparkline Graph Spec](../09_ui_ux_and_visualization/REALTIME_SPARKLINE_GRAPH_SPEC.md)
