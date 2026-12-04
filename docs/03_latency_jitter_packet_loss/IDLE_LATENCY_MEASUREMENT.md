# Idle Latency Measurement Specification (`LatencyTracker`)

> **Document ID:** `ST-03-01`  
> **Domain 03:** Latency, Jitter, Packet Loss & Bufferbloat  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [Next: Loaded Latency & Bufferbloat →](./LOADED_LATENCY_AND_BUFFERBLOAT.md)

---

## 1. Engineering Objective

Idle latency (unloaded Round-Trip Time, RTT) establishes the baseline responsiveness of a network path when no bulk traffic is saturating router queues. Accurate idle RTT measurement on unprivileged mobile and browser sandboxes (where raw `CAP_NET_RAW` ICMP sockets are restricted or blocked by corporate/cellular firewalls) requires carefully primed ICMP-like probes, monotonic nanosecond timers, outlier spike trimming, and statistically managed sample sizes.

---

## 2. PulseNet `LatencyTracker` Architecture

Implemented in `com.example.data.network.LatencyTracker`, the service supports two unprivileged ICMP-like probe strategies, pluggable `PingProbeExecutor` injection for deterministic testing, reactive `Flow<LatencyProgressSnapshot>` streaming (`trackLatency()`), single-shot probing (`probeOnce()`), and bounded rolling windows (`RollingLatencyWindow`).

### 2.1 Transport Probe Strategies (`ProbeStrategy`)

| Strategy | Mechanism | When Used |
| --- | --- | --- |
| **`HTTP_ZERO_BYTE`** *(Default)* | Issues cache-busted `GET` (`?cb=<nonce>`, `Cache-Control: no-store`, `Accept-Encoding: identity`) to `/__down?bytes=0` or `/ping` over a warmed HTTP/2 OkHttp connection; accepts `2xx` / `204`. | Default for PulseNet Speed Tests, Loaded Latency probing, and `NetworkMonitorWorker` checks. Measures pure round-trip over an already established TLS/HTTP2 tunnel without DNS/TLS overhead after warm-up. |
| **`TCP_HANDSHAKE`** | Opens a fresh `Socket()` with `tcpNoDelay = true` and times `socket.connect(InetSocketAddress(host, port), timeoutMs)` (TCP `SYN → SYN-ACK`). | Diagnostics when targeting raw host/port endpoints (`parseHostAndPort()` defaults `http → 80`, `https → 443`) or comparing transport-layer RTT against HTTP/2 RTT. |

### 2.2 Monotonic Timing
All RTT durations are timed strictly using `System.nanoTime()`:

$$\text{rttMs} = \frac{\text{System.nanoTime}() - \text{startNs}}{1{,}000{,}000.0}$$

Wall-clock `System.currentTimeMillis()` is recorded solely for event timestamps, never for RTT subtraction, guaranteeing immunity to NTP/carrier clock jumps.

---

## 3. Sample Size Management & Adaptive Convergence

`LatencyTrackerConfig` enforces strict statistical sample bounds so measurements are neither under-sampled on noisy cellular/Wi-Fi links nor needlessly slow on clean fiber links:

| Parameter | Default | Bounds | Role |
| --- | :---: | :---: | --- |
| `minSamples` | `3` | `3..50` | Minimum required samples before convergence can be declared. |
| `targetSamples` | `10` | `minSamples..50` | Initial planned probe count per session (`5` for compact background checks). |
| `maxSamples` | `20` | `targetSamples..50` | Upper adaptive bound (`target + 6`, capped at `50` in `SpeedTestEngine`). |
| `warmUpProbes` | `1` | `0..3` | Uncounted priming probes executed first (negative sequence numbers `-1`, `-2`, ...). |
| `intervalMillis` | `50 ms` | `>= 0 ms` | Inter-probe pacing to avoid microburst self-correlation. |
| `probeTimeoutMillis` | `3,000 ms` | `>= 250 ms` | Per-probe timeout before classifying as `PingProbeResult.Failed`. |
| `convergenceStdErrorMs` | `1.5 ms` | `> 0.0` | Target Standard Error of the Mean ($\text{SE} = s / \sqrt{n}$). |

### Adaptive Extension Loop (`ADAPTIVE_STEP_SAMPLES = 4`)
When `seq == plannedCount` and `plannedCount < effectiveMaxSamples`, `shouldExtendSampleSize()` extends `plannedCount` by `+4` probes (up to `effectiveMaxSamples`) if ANY of the following hold:
1. Valid received samples `< effectiveMinSamples`,
2. `packetLossPercent > 0.0`, OR
3. `!stats.isConverged` (i.e., $\text{SE} > 1.5\text{ ms}$).

On stable fiber ($\text{SE} \approx 0.2\text{ ms}$), tracking completes cleanly at `10` samples in ~0.7 seconds. On noisy 4G/Wi-Fi, it automatically gathers `14`–`20` samples to tighten confidence intervals and marks `LatencyReport.adaptedSampleCount = true`.

---

## 4. Outlier Trimming & Statistical Outputs (`LatencyStats`)

To eliminate isolated OS scheduler stalls or Wi-Fi beacon spikes **without breaking chronological probe ordering** (which is required for accurate jitter deltas):

1. **Order-Preserving Upper-Tail Trim (`trimOutliersPreservingOrder`):**
   - If `valid.size < 3`: keep all samples.
   - If `3 <= valid.size <= 7`: drop the `1` slowest sample by index.
   - If `valid.size >= 8`: drop the slowest `floor(valid.size * 0.10)` samples (at least `1`).
   - Remaining samples stay in their **original arrival sequence**.
2. **Computed Metrics (`LatencyStats`):**
   - `pingMs`: arithmetic mean of the trimmed chronological samples.
   - `medianMs`, `minMs`, `maxMs`, `p95Ms`: order statistics computed across all valid finite samples (`p95Index = ceil(n * 0.95) - 1`).
   - `jitterMs`: average consecutive absolute RTT delta (Packet Delay Variation, PDV) on the trimmed chronological list.
   - `rfc3550JitterMs`: smoothed RFC 3550 Section A.8 interarrival jitter.
   - `stdDevMs` & `standardErrorMs`: unbiased sample standard deviation ($n - 1$ denominator) and $\text{SE} = s / \sqrt{n}$.
   - `packetLossPercent`: `((sentCount - receivedCount) / sentCount) * 100.0`.
3. **Total Failure Guard:** If `validRtts.isEmpty()` after all probes complete, throws `IOException` carrying the last probe failure reason.

---

## 5. Verification Criteria

- Unit tests (`LatencyTrackerTest`) verify: warm-up probe exclusion, clamping to `[3..50]`, adaptive extension when variance exceeds `convergenceStdErrorMs`, order-preserving outlier trimming, PDV + RFC 3550 jitter math, packet loss accounting, TCP handshake socket probing, and bounded `RollingLatencyWindow` eviction.

---

## 6. Related Specifications

- [Loaded Latency & Bufferbloat](./LOADED_LATENCY_AND_BUFFERBLOAT.md)
- [Bufferbloat Grading Algorithm](./BUFFERBLOAT_GRADING_ALGORITHM.md)
- [Jitter RFC 3550 Calculation](./JITTER_RFC3550_CALCULATION.md)
- [ICMP vs. TCP vs. UDP Ping](./ICMP_VS_TCP_VS_UDP_PING.md)
