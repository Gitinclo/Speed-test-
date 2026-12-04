# Download Engine Specification

> **Document ID:** `ST-02-01`  
> **Domain 02:** Throughput & Bandwidth Engines  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [Next: Upload Engine Spec →](./UPLOAD_ENGINE_SPEC.md)

---

## 1. Engineering Objective

The Download Engine measures sustained downstream link capacity without being bottlenecked by single-stream TCP Receive Window (`rwnd`) scaling, Bandwidth-Delay Product (BDP) limits, proxy caching, transparent gzip compression, or mobile garbage-collection pauses.

---

## 2. Multi-Stream HTTP/2 Execution Architecture

In PulseNet Android (`SpeedTestEngine.measureDownload` & `streamDownload`), downstream measurement orchestrates three concurrent structured-concurrency roles inside a single `coroutineScope` on `Dispatchers.IO`:

```text
                       ┌────────────────────────────────────┐
                       │    SpeedTestEngine.measureDownload │
                       │    totalBytes: AtomicLong          │
                       │    capReached: AtomicBoolean       │
                       └────────┬───────────┬───────────┬───┘
                                │           │           │
       ┌────────────────────────┘           │           └───────────────────────┐
       ▼                                    ▼                                   ▼
┌──────────────────────┐        ┌───────────────────────┐        ┌──────────────────────────┐
│  N Parallel Workers  │        │  10 Hz Sampler Job    │        │  Loaded Latency Probe    │
│  (N = 1..8, def 6)   │        │  (Dispatchers.Default)│        │  (Dispatchers.IO)        │
│  • 32 KiB scratch    │        │  • Every 100 ms       │        │  • 350 ms initial offset │
│  • GET no-store + cb │───────▶│  • 600 ms window Mbps │        │  • Every 450 ms ping     │
│  • AtomicLong += read│        │  • Marks isWarmUp     │        │  • RollingLatencyWindow  │
│  • Stop on endMs/cap │        │  • Emits UI Flow      │        │  • Computes median RTT   │
└──────────────────────┘        └───────────────────────┘        └──────────────────────────┘
```

### 2.1 Stream Concurrency & Buffer Mechanics
- **Parallel Stream Bounds:** Clamped to `1..8` (`DEFAULT_PARALLEL_STREAMS = 6`, `MAX_PARALLEL_STREAMS = 8`). On high-BDP fiber/5G connections (e.g., 500 Mbps at 40 ms RTT → BDP = `2.5 MB`), 6 parallel HTTP/2 streams rapidly saturate the link without overwhelming mobile CPU cores.
- **Zero-Allocation Read Loop:** Each worker allocates a single `ByteArray(32 * 1024)` (`32 KiB`) scratch buffer **outside** the `while` loop and drains `response.body?.source()?.read(scratch)` directly into that scratch array without storing payload bytes in heap memory.
- **Continuous Re-Issuance:** If a `25 MB` stream finishes before `endMs` and before `maxBytes`, the worker immediately issues a fresh cache-busted `noStoreGet(downloadUrl)` request until the time window or byte budget expires.
- **Immediate Cancellation:** Every `Call.execute()` runs inside `executeCancellable(call)` using `suspendCancellableCoroutine` with `cont.invokeOnCancellation { call.cancel() }`.

---

## 3. Anti-Cache, Anti-Compression & Data Cap Enforcement

1. **Cache Defeat:** Every GET request appends `?cb=<12-hex-chars>` or `&cb=<12-hex-chars>` via `SpeedTestEngine.appendCacheBuster()` plus `Cache-Control: no-store, no-cache, must-revalidate` and `Pragma: no-cache`.
2. **Compression Bypass:** Sets `Accept-Encoding: identity` so transparent ISP proxies or OkHttp's transparent gzip layer cannot compress payload streams and report artificially inflated speeds.
3. **Active Per-Direction Byte Cap (`maxBytes`):**
   - Checked on every `read(scratch)` iteration via `val accumulated = totalBytes.addAndGet(read.toLong())`.
   - The moment `accumulated >= effectiveCap`, `capReached.set(true)` terminates all parallel workers, stops the loaded-latency probe and sampler, and returns `TransferOutcome(..., cappedByDataLimit = true)`.

---

## 4. Real-Time & Steady-State Throughput Mathematics

### 4.1 Decimal Mbps Conversion (`SpeedMath.bytesToMbps`)
All speed test metrics use **decimal SI megabits per second** (consistent with ISP line rates and ITU-T standards):

$$\text{Mbps} = \frac{\text{bytes} \times 8}{\left(\frac{\text{durationMillis}}{1000.0}\right) \times 1{,}000{,}000}$$

Display conversion to megabytes per second (`SpeedUnit.MB_PER_SEC`) divides decimal Mbps by `8.0`.

### 4.2 10 Hz Live Sliding Window (`SpeedMath.calculateWindowMbps`)
- Sampled every `100 ms` into `(elapsedMs, totalBytes)` snapshots.
- Computes instantaneous throughput over a trailing **`600 ms`** sliding window (`anchor = last snapshot <= latest.elapsed - 600 ms`), smoothing out socket read bursts while preserving crisp needle responsiveness on `CircularSpeedGauge` and `RealtimeBandwidthChart`.
- `uiSamples` is bounded to a maximum of **200 entries** to cap chart memory and render cost.

### 4.3 Final Steady-State Speed (`TransferOutcome.steadyStateMbps`)
1. **Primary Estimator (`SpeedMath.calculateTrimmedMeanMbps`):** Filters post-warm-up samples (`!isWarmUp && mbps.isFinite() && mbps > 0.0`), sorts ascending, drops the lowest 10% and highest 10% (`trimFraction = 0.10`), and averages the inner 80% (requires `>= 5` steady-state samples).
2. **Fallback Estimator (`SpeedMath.calculateSteadyStateMbps`):** If fewer than 5 steady-state samples exist (e.g., an aggressive 50 MB data cap stopped the download in <2 s), computes `(last.bytes - baselineAtWarmup.bytes)` over `(last.ms - baselineAtWarmup.ms)`.

---

## 5. Configuration Reference

| Constant / Parameter | PulseNet Value | Multi-Platform Range |
| --- | :---: | :---: |
| `DEFAULT_PARALLEL_STREAMS` | `6` (`4` in Quick / Background) | `1..16` |
| `MAX_PARALLEL_STREAMS` | `8` | `8..16` (10G desktop/CLI) |
| `DEFAULT_DURATION_SECONDS` | `12 s` (`6 s` Quick, `4 s` Compact) | `5..15 s` |
| `DEFAULT_WARMUP_MS` | `1,500 ms` (`1,000 ms` Compact) | `1,000..2,500 ms` |
| Worker Read Buffer | `32 KiB` (`32 * 1024` bytes) | `32..256 KiB` |
| Sampler Cadence / Window | `100 ms` (10 Hz) / `600 ms` window | `100..250 ms` / `500..1000 ms` |
| Download Chunk URL (Cloudflare) | `25,000,000` bytes (`25 MB`) | `10..100 MB` |

---

## 6. Verification Criteria

- **Zero-Byte Failure:** Server returning `0` bytes MUST throw `IOException("Download server returned 0 bytes")`.
- **Single-Worker Resilience:** If one parallel worker encounters a transient `IOException` after bytes have already flowed (`totalBytes > 0`), remaining workers continue seamlessly; if `totalBytes == 0`, the failure propagates immediately.
- **Data Cap Accuracy:** When `maxBytes` is set, download terminates promptly upon crossing the cap and surfaces `cappedByDataLimit = true` in both `TransferOutcome` and persisted `SpeedTestRecord`.

---

## 7. Related Specifications

- [Upload Engine Spec](./UPLOAD_ENGINE_SPEC.md)
- [Warm-Up & Slow-Start Trimming](./WARMUP_AND_SLOW_START_TRIMMING.md)
- [Loaded Latency & Bufferbloat](../03_latency_jitter_packet_loss/LOADED_LATENCY_AND_BUFFERBLOAT.md)
- [Android OkHttp & Cronet](../06_client_sdks_and_platforms/MOBILE_ANDROID_OKHTTP_CRONET.md)
