# Network Emulation Tc Netem Guide

> **Document ID:** `ST-10-02`  
> **Domain 10:** Testing, QA, Operations & Governance  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Local Development Docker Compose](./LOCAL_DEVELOPMENT_DOCKER_COMPOSE.md) · [Next: Packet Loss & Jitter Test Suite →](./PACKET_LOSS_AND_JITTER_TEST_SUITE.md)

---

## 1. Purpose & Engineering Scope

This specification defines the architecture, behavioral invariants, and verification contract for **Network Emulation Tc Netem Guide** within the **Testing, QA, Operations & Governance** domain.

- **Domain Context:** Local test harnesses, Linux `tc netem` network emulation, iPerf3/Flent calibration, chaos testing, CI/CD canary rollouts, SRE runbooks, and project governance.
- **Target Scope:** Ensures consistent, deterministic behavior across web, mobile, desktop, CLI, and edge server deployments without introducing measurement bias, silent truncation, or client-side resource exhaustion.

---

## 2. PulseNet Android & Multi-Platform Alignment

| Platform / Layer | Current Status & Alignment |
| --- | --- |
| **PulseNet Android (`com.aistudio.pulsenet.kxwrmq`)** | PulseNet maintains 35+ local JVM & Robolectric unit/UI tests covering `SpeedMath`, `LatencyTracker`, `SpeedTestEngine`, `NetworkMonitorWorker`, Bufferbloat grading, Privacy/Data Caps, and Share/Settings dialogs. |
| **Multi-Platform (`Gitinclo/Speed-test-`)** | End-to-end validation, load testing, observability dashboards, and open-source contributor governance across all Speed-test- repos. |

---

## 3. Architectural Design & Core Mechanics

### 3.1 Key Responsibilities

1. **Measurement Integrity:** Prevent caching, middlebox compression, clock drift, or UI-thread contention from distorting `Network Emulation Tc Netem Guide` telemetry.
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
- **Domain Core References:** [Speed Test Lifecycle](../01_core_and_architecture/SPEED_TEST_LIFECYCLE.md) · [Idle Latency Measurement](../03_latency_jitter_packet_loss/IDLE_LATENCY_MEASUREMENT.md)
