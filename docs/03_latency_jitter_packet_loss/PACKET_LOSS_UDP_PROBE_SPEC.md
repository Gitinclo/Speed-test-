# Packet Loss UDP Probe Spec

> **Document ID:** `ST-03-07`  
> **Domain 03:** Latency, Jitter, Packet Loss & Bufferbloat  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Inter Packet Delay Variation IPDV](./INTER_PACKET_DELAY_VARIATION_IPDV.md) · [Next: Packet Reordering & Duplication →](./PACKET_REORDERING_AND_DUPLICATION.md)

---

## 1. Purpose & Engineering Scope

This specification defines the architecture, behavioral invariants, and verification contract for **Packet Loss UDP Probe Spec** within the **Latency, Jitter, Packet Loss & Bufferbloat** domain.

- **Domain Context:** Idle RTT measurement, concurrent loaded latency (Bufferbloat) probing, Waveform A+–F grading, PDV & RFC 3550 jitter estimators, outlier filtering, and packet loss tracking.
- **Target Scope:** Ensures consistent, deterministic behavior across web, mobile, desktop, CLI, and edge server deployments without introducing measurement bias, silent truncation, or client-side resource exhaustion.

---

## 2. PulseNet Android & Multi-Platform Alignment

| Platform / Layer | Current Status & Alignment |
| --- | --- |
| **PulseNet Android (`com.aistudio.pulsenet.kxwrmq`)** | Implemented in `LatencyTracker.kt` (HTTP zero-byte & TCP SYN-ACK probes, adaptive convergence SE <= 1.5 ms, RFC 3550 jitter, `RollingLatencyWindow`) and `SpeedMath.computeBufferbloatGrade`. |
| **Multi-Platform (`Gitinclo/Speed-test-`)** | Protocol-level latency, jitter, packet loss, and RPM responsiveness methodology across mobile, desktop, web, and edge servers. |

---

## 3. Architectural Design & Core Mechanics

### 3.1 Key Responsibilities

1. **Measurement Integrity:** Prevent caching, middlebox compression, clock drift, or UI-thread contention from distorting `Packet Loss UDP Probe Spec` telemetry.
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
- **Domain Core References:** [Idle Latency Measurement](./IDLE_LATENCY_MEASUREMENT.md) · [Loaded Latency & Bufferbloat](./LOADED_LATENCY_AND_BUFFERBLOAT.md) · [Bufferbloat Grading](./BUFFERBLOAT_GRADING_ALGORITHM.md) · [RFC 3550 Jitter](./JITTER_RFC3550_CALCULATION.md)
