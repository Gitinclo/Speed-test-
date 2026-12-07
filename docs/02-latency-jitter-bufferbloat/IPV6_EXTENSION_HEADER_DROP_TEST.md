# IPV6 EXTENSION HEADER DROP TEST

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Latency, Jitter & Bufferbloat Engine |
| **Component** | PulseNet Latency Tracker & Bufferbloat Grader (LatencyTracker / BottleneckAnalyzer) |
| **Owner** | Network Latency & QoE Telemetry Team |
| **Implementation Alignment** | Implemented in LatencyTracker & Diagnostics Engine |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **IPV6 EXTENSION HEADER DROP TEST** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Dual-stack diagnostics filter all resolved IPv4/IPv6 addresses through `CustomEndpointValidator.checkAddressRestriction`; optional Rust edge module supports IPv6 AnyIP `/64` beyond the 65,535 IPv4 ephemeral port ceiling.

## 3. Domain Invariants & Engineering Guardrails
- Idle RTT is measured with zero-byte HTTP probes and monotonic `System.nanoTime()` timestamps before load saturation begins.
- Loaded download and upload latency are probed concurrently during active transfer phases to quantify queuing delay (`delta = loadedMedianMs - idleMedianMs`).
- Bufferbloat grading (`A+` through `F`) evaluates `max(downloadDeltaMs, uploadDeltaMs)` against Waveform-calibrated responsiveness tiers.
- Jitter follows **RFC 3550 Section A.8** (`J(i) = J(i-1) + (|D(i-1,i)| - J(i-1)) / 16`) alongside chronological outlier filtering and P50/P95/P99 percentiles.
- VoIP / Gaming MOS (`1.0–4.5`) synthesizes RTT, RFC 3550 jitter, and packet loss percentage into deterministic Layer-7 readiness scores.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/data/network/LatencyTracker.kt`
- `app/src/main/java/com/example/domain/math/SpeedMath.kt`
- `app/src/main/java/com/example/domain/diagnostics/BottleneckAnalyzer.kt`
- `app/src/main/java/com/example/data/network/NetworkDiagnosticsEngine.kt`

## 5. Verification, Calibration & Telemetry Gates
- Deterministic latency & bufferbloat unit tests: `gradle :app:testDebugUnitTest --console=plain`
- Synthetic queue delay verification using Linux `tc netem delay` + `tbf`/`fq_codel` AQM profiles.
- Check `speed_test_records` columns (`loadedDownloadPingMs`, `loadedUploadPingMs`, `bufferbloatGrade`, `rfc3550JitterMs`, `mosScore`).
