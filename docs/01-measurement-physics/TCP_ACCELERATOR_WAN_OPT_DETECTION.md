# TCP ACCELERATOR WAN OPT DETECTION

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Measurement Physics & Throughput Algorithms |
| **Component** | PulseNet Throughput Engine (SpeedTestEngine / SpeedMath / RotatingPayloadPool) |
| **Owner** | Measurement Physics & Core Engine Team |
| **Implementation Alignment** | Implemented in Android Core Engine & Verified by Unit Suites |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **TCP ACCELERATOR WAN OPT DETECTION** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Specifies deterministic behavior, failure-mode handling, and observable telemetry contracts for **TCP ACCELERATOR WAN OPT DETECTION** aligned with PulseNet's Measurement Physics & Throughput Algorithms baseline.

## 3. Domain Invariants & Engineering Guardrails
- Throughput is strictly calculated in **decimal megabits per second**: `1 Mbps = 1,000,000 bits/sec`, `MB/s = Mbps / 8.0`, `Gbps = Mbps / 1000.0`.
- Elapsed intervals MUST use monotonic `System.nanoTime()` (never wall-clock `System.currentTimeMillis()`).
- All transfer requests MUST enforce `Cache-Control: no-store, no-cache`, `Accept-Encoding: identity`, and unique cache-buster nonces.
- Initial TCP slow-start warm-up (`WARMUP_QUICK_MS = 1000 ms`, `WARMUP_THOROUGH_MS = 2000 ms`) is trimmed prior to steady-state aggregation.
- UI telemetry samples at **10 Hz** (`100 ms` cadence) with bounded sample history (`MAX_LIVE_SAMPLES = 240`) and zero per-chunk upload allocations via `RotatingPayloadPool`.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/data/network/SpeedTestEngine.kt`
- `app/src/main/java/com/example/domain/math/SpeedMath.kt`
- `app/src/main/java/com/example/data/network/RotatingPayloadPool.kt`
- `app/src/main/java/com/example/data/network/UncompressibleUploadBody.kt`
- `app/src/main/java/com/example/domain/model/DomainErrorsAndConfig.kt`

## 5. Verification, Calibration & Telemetry Gates
- Unit & deterministic math suite: `gradle :app:testDebugUnitTest --tests "com.example.SpeedMathTest" --console=plain`
- Isolated single-stream vs. multi-stream verification via dedicated `ConnectionPool(1, 30s)` and `Dispatcher(maxRequestsPerHost = 1)`.
- Lab ground-truth parity: compare steady-state output against `iperf3` and `tc netem` token-bucket shaping within `±2%` (lab) / `±5%` (field).
