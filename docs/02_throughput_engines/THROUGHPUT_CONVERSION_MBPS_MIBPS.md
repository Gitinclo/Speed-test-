# Throughput Conversion Mbps MiBps

> **Document ID:** `ST-02-19`  
> **Domain 02:** Throughput & Bandwidth Engines  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Moving Average & Percentiles](./MOVING_AVERAGE_AND_PERCENTILES.md) · [Next: Saturation Detection Algorithm →](./SATURATION_DETECTION_ALGORITHM.md)

---

## 1. Purpose & Engineering Scope

This specification defines the architecture, behavioral invariants, and verification contract for **Throughput Conversion Mbps MiBps** within the **Throughput & Bandwidth Engines** domain.

- **Domain Context:** Parallel multi-stream download/upload transfer loops, TCP window scaling, slow-start warm-up trimming, anti-compression buffers, and steady-state throughput math.
- **Target Scope:** Ensures consistent, deterministic behavior across web, mobile, desktop, CLI, and edge server deployments without introducing measurement bias, silent truncation, or client-side resource exhaustion.

---

## 2. PulseNet Android & Multi-Platform Alignment

| Platform / Layer | Current Status & Alignment |
| --- | --- |
| **PulseNet Android (`com.aistudio.pulsenet.kxwrmq`)** | Implemented in `SpeedTestEngine.kt` (1–8 parallel OkHttp HTTP/2 streams, 32 KiB read / 256 KiB random upload buffers, 600 ms sliding window, 10% trimmed mean) and `SpeedMath.kt`. |
| **Multi-Platform (`Gitinclo/Speed-test-`)** | Cross-platform transfer engine specifications spanning HTTP/2, HTTP/3 QUIC, WebSockets, WebRTC DataChannels, and UDP pacing engines. |

---

## 3. Architectural Design & Core Mechanics

### 3.1 Key Responsibilities

1. **Measurement Integrity:** Prevent caching, middlebox compression, clock drift, or UI-thread contention from distorting `Throughput Conversion Mbps MiBps` telemetry.
2. **Deterministic Lifecycle:** Enforce explicit start, active sampling, graceful cancellation/abort, and teardown states so partial or interrupted runs never corrupt persisted history or aggregate indexes.
3. **Bounded Resource Footprint:** Keep memory buffers, rolling sample windows, and concurrency pools strictly bounded so mobile and constrained embedded devices remain responsive.

### 3.2 Operational Flow

```text
┌──────────────────────┐     ┌─────────────────────────┐     ┌────────────────────────┐
│  Config & Pre-Check  │────▶│  Execution / Telemetry  │────▶│  Validation & Output   │
│  • Input bounds      │     │  • Bounded concurrency  │     │  • Outlier/error guard │
│  • Transport check   │     │  • Monotonic timing     │     │  • Schema persistence  │
└──────────────────────┘     └─────────────────────────┘     └────────────────────────┘
```

---

## 4. Configuration Parameters & Guardrails

| Parameter / Guardrail | Recommended Default | Rationale |
| --- | --- | --- |
| **Monotonic Clock Source** | `System.nanoTime()` / `CLOCK_MONOTONIC` / `performance.now()` | Eliminates negative or skewed deltas caused by NTP wall-clock adjustments. |
| **Cache & Compression Bypass** | `Cache-Control: no-store`, `Accept-Encoding: identity`, unique `cb` nonce | Prevents CDN/proxy/ISP middleboxes from inflating throughput or returning stale probes. |
| **Cancellation Responsiveness** | Immediate socket/call teardown on user cancel or transport switch | Protects metered cellular data caps and prevents mixed Wi-Fi/Cellular readings. |
| **Error & Timeout Policy** | Bounded per-operation timeout + structured error state | Surfaces actionable diagnostics instead of hanging indefinitely on degraded links. |

---

## 5. Edge Cases & Failure Modes

- **Mid-Session Transport Handover:** Switching between Wi-Fi, Cellular, or VPN mid-operation invalidates steady-state assumptions; clients must abort or flag the session rather than blending transports.
- **Degraded / High-Loss Links:** When packet loss or extreme latency spikes occur, adaptive bounds and outlier rejection must preserve statistical integrity without infinite retries.
- **Privacy & Metered Awareness:** Respect active byte caps and local-only/Private One-Off opt-outs before initiating high-volume transfers or writing persistent records.

---

## 6. Verification & Acceptance Criteria

- [ ] **Deterministic Unit Tests:** Verify boundary inputs (zero, negative, NaN/Inf, saturation extremes) under deterministic test fixtures.
- [ ] **Cross-Platform Parity:** Confirm metric units (decimal Mbps = `bytes * 8 / (seconds * 1_000_000)`, milliseconds for RTT/jitter) match across Android, iOS, Web, and CLI clients.
- [ ] **No APK / Runtime Bloat:** Confirm documentation and server-side assets remain excluded from compiled mobile binaries.

---

## 7. Related Specifications

- **Master Reference:** [PulseNet Master Technical Specification](../PULSENET_SPECIFICATION.md)
- **Domain Core References:** [Download Engine Spec](./DOWNLOAD_ENGINE_SPEC.md) · [Upload Engine Spec](./UPLOAD_ENGINE_SPEC.md) · [Warm-Up & Slow-Start Trimming](./WARMUP_AND_SLOW_START_TRIMMING.md)
