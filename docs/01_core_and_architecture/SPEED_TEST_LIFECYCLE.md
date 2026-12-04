# Speed Test Lifecycle Specification

> **Document ID:** `ST-01-04`  
> **Domain 01:** Core & System Architecture  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: System Design](./SYSTEM_DESIGN.md) · [Next: Measurement Pipeline →](./MEASUREMENT_PIPELINE.md)

---

## 1. Overview

Every benchmark run follows a strict, deterministic five-phase lifecycle designed to:
- Give the user unmistakable visual feedback of the current phase (**Idle → Latency → Download → Upload → Summary**),
- Keep every active phase immediately cancellable (critical for metered cellular plans),
- Prevent blended measurements when the OS switches transports (e.g., Wi-Fi dropping to 5G mid-download), and
- Respect active byte data caps and Private One-Off opt-out preferences.

---

## 2. Canonical State Machine

```text
                       ┌──────────────────────────┐
        ┌─────────────▶│           IDLE           │◀────────────┐
        │              └────────────┬─────────────┘             │
        │                           │ User Tap "Start"          │
        │                           ▼                           │
        │              ┌──────────────────────────┐             │
        │              │    PRE-FLIGHT & META     │             │
        │              │ • Connectivity snapshot  │             │
        │              │ • Resolve endpoints      │             │
        │              │ • Fetch /meta (ISP/ASN)  │             │
        │              │ • Register Switch Guard  │             │
        │              └────────────┬─────────────┘             │
        │                           │ Connected                 │
        │                           ▼                           │
        │              ┌──────────────────────────┐             │
        │              │    PHASE 1: LATENCY      │             │
        │              │ • Warm-up probe (1x)     │             │
        │              │ • 10..20 adaptive probes │             │
        │              │ • Idle Ping + Jitter     │             │
        │              └────────────┬─────────────┘             │
        │                           │ Valid RTTs >= 1           │
        │                           ▼                           │
        │              ┌──────────────────────────┐             │
        │              │    PHASE 2: DOWNLOAD     │             │
        │              │ • 1..8 HTTP/2 streams    │             │
        │              │ • 1.5s warm-up discard   │             │
        │              │ • Concurrent Loaded Ping │             │
        │              │ • Enforce DL Byte Cap    │             │
        │              └────────────┬─────────────┘             │
        │                           │ Duration / Cap            │
        │                           ▼                           │
        │              ┌──────────────────────────┐             │
        │              │     PHASE 3: UPLOAD      │             │
        │              │ • 1..8 HTTP/2 streams    │             │
        │              │ • 256 KiB random buffer  │             │
        │              │ • Concurrent Loaded Ping │             │
        │              │ • Enforce UL Byte Cap    │             │
        │              └────────────┬─────────────┘             │
        │                           │ Duration / Cap            │
        │                           ▼                           │
        │              ┌──────────────────────────┐             │
        │              │    PHASE 4: SUMMARY      │             │
        │              │ • Bufferbloat Grade A+–F │             │
        │              │ • Persist Room (unless   │             │
        │              │   Private One-Off = ON)  │             │
        │              │ • Enable PNG/JSON Share  │─────────────┘
        │              └──────────────────────────┘  Reset / New Run
        │
        │  [ABORT / ERROR PATHS FROM ANY ACTIVE PHASE]
        │  • User Abort button  ──▶ cancel coroutine + Call.cancel() ──▶ IDLE
        │  • NetworkSwitchSignal ──▶ cancel + Error("Transport switched")
        │  • Zero bytes / Timeout ──▶ cancel + Error(actionable reason)
        └───────────────────────────────────────────────────────┘
```

---

## 3. Phase-by-Phase Execution Contract

### Phase 0: Pre-Flight & Metadata Discovery
1. Capture `ConnectivityMonitor.snapshot()` (`transport`, `isConnected`, `isMetered`, `isValidated`, `isVpn`, `networkHandle`, Wi-Fi RSSI/PHY/band/SSID).
2. If `!isConnected`, fail fast before opening sockets.
3. Set `container.isForegroundTestRunning.set(true)` so `NetworkMonitorWorker` defers any overlapping background pings.
4. Resolve endpoints via `BackendEndpoints.resolve(settings)` and query `/meta` (`fetchEdgeMetadata`) with graceful fallback to `"Public Network"` or custom host label on timeout.
5. Launch `ConnectivityMonitor.observeMidTestSwitch(initialTransport, initialHandle)` in a sibling coroutine scoped to the benchmark job.

### Phase 1: Idle Latency & Jitter (`LatencyTracker`)
- Executes `1` uncounted warm-up probe to prime DNS/TCP/TLS/HTTP2 state.
- Runs `10` target probes (up to `16`–`20` via adaptive convergence when standard error exceeds `1.5 ms` or packet loss > `0%`) paced at `50 ms` intervals.
- Emits live `PingProgressUpdate` updates (`completedProbes`, `totalProbes`, `currentPingMs`, `currentJitterMs`, `minPingMs`, `maxPingMs`, `packetLossPercent`).

### Phase 2: Multi-Stream Download + Concurrent Loaded Latency
- Spawns `streamCount` (`1..8`, default `6` in Thorough, `4` in Quick) parallel coroutines reading `32 KiB` buffers from cache-busted HTTP/2 GET streams.
- Runs a `10 Hz` (`100 ms`) sampler computing a `600 ms` sliding window live speed for `CircularSpeedGauge` and `RealtimeBandwidthChart`.
- Marks samples with `elapsed < warmUpMillis` (`1,500 ms` foreground) as `isWarmUp = true`.
- Concurrently launches `launchLoadedLatencyProbe()` after a `350 ms` offset, polling every `450 ms` into a bounded `RollingLatencyWindow(16)` to measure download Bufferbloat.
- Stops cleanly when `elapsed >= durationSeconds * 1000L` OR when `totalBytes >= downloadByteCap`.

### Phase 3: Multi-Stream Upload + Concurrent Loaded Latency
- Allocates a single shared `256 KiB` cryptographically randomized byte buffer (`Random.nextBytes`) reused across `1..8` parallel HTTP/2 POST workers (`UncompressibleUploadBody`, `8 MiB` logical chunks clamped to remaining byte cap).
- Runs the same `10 Hz` sampler, `1,500 ms` warm-up marking, and concurrent loaded latency probe (`RollingLatencyWindow`) to capture uplink Bufferbloat (frequently worse on asymmetric DOCSIS/DSL/LTE links).

### Phase 4: Summary, Grading & Privacy-Aware Persistence
1. Compute `steadyStateMbps` for Download and Upload using `SpeedMath.calculateTrimmedMeanMbps()` (10% upper/lower trim of post-warm-up samples), falling back to `calculateSteadyStateMbps()` if fewer than 5 post-warm-up samples exist (e.g., aggressive byte cap hit early).
2. Compute `BufferbloatGrade` (`A+` through `F`) from `max(loadedDownloadPingMs - idlePingMs, loadedUploadPingMs - idlePingMs)`.
3. Build `SpeedTestRecord` (including `cappedByDataLimit` flag).
4. **Privacy Guard:** If `settings.privateOneOffMode == false`, insert into Room `speed_test_records`; if `true`, retain strictly in volatile UI state for review/optional manual export and write **zero rows** to disk.
5. Clear `container.isForegroundTestRunning.set(false)` in a `finally` block.

---

## 4. Test Profiles & Compact Background Mode

| Profile | Streams | Duration / Direction | Warm-Up Discard | Idle Probes | Loaded Ping |
| --- | :---: | :---: | :---: | :---: | :---: |
| **Quick Mode** | `4` | `6 s` | `1,500 ms` | `10` (adaptive) | Enabled |
| **Thorough Mode** | `6`–`8` | `12 s` | `1,500 ms` | `10` (adaptive) | Enabled |
| **Compact Background (`runCompactBackgroundCheck`)** | `4` | `4 s` | `1,000 ms` | `5` (adaptive) | Enabled |

---

## 5. Abort & Fault Safeguards

| Trigger | Behavior | Persisted Record? |
| --- | --- | :---: |
| **User taps Abort** | Cancels benchmark `Job` → triggers `cont.invokeOnCancellation { call.cancel() }` across all HTTP/2 workers → transitions to `IDLE` | No |
| **Mid-test Transport Switch (`SwitchedTransport`)** | Immediately cancels active streams to avoid blending Wi-Fi and Cellular throughput → surfaces clear retry banner | No |
| **Connection Drop (`ConnectionLost`)** | Immediately cancels active streams → surfaces offline error state | No |
| **Active Data Cap Reached (`maxBytes`)** | Sets `capReached = true`, gracefully concludes current direction, marks `cappedByDataLimit = true`, advances to next phase / Summary | Yes (unless Private One-Off) |

---

## 6. Related Specifications

- [Client-Server Protocol](./CLIENT_SERVER_PROTOCOL.md)
- [Download Engine Spec](../02_throughput_engines/DOWNLOAD_ENGINE_SPEC.md)
- [Upload Engine Spec](../02_throughput_engines/UPLOAD_ENGINE_SPEC.md)
- [Loaded Latency & Bufferbloat](../03_latency_jitter_packet_loss/LOADED_LATENCY_AND_BUFFERBLOAT.md)
