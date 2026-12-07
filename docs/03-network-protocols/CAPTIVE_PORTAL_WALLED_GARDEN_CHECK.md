# CAPTIVE PORTAL WALLED GARDEN CHECK

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Network Protocols & Transport Layer |
| **Component** | PulseNet OkHttp Transport, Dual-Stack Diagnostics & SSRF-Safe Socket Layer |
| **Owner** | Transport & Protocol Systems Team |
| **Implementation Alignment** | Implemented (OkHttp HTTP/2 + HTTP/1.1 + Dual-Stack Socket Probes; HTTP/3 Cronet Planned Adapter) |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **CAPTIVE PORTAL WALLED GARDEN CHECK** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Compaction runs under `MemoryAndStorageOptimizer.maintenanceMutex`: trims `network_health_logs` to 500 rows, prunes share cache to `8 MB / 15 files`, and executes `PRAGMA wal_checkpoint(TRUNCATE)` + `PRAGMA optimize`.

## 3. Domain Invariants & Engineering Guardrails
- Default transport uses tuned **OkHttp 4.10.0** supporting TLS 1.3, HTTP/2 multiplexing, and HTTP/1.1 keep-alive fallback.
- All custom and speed-test OkHttp clients enforce `.followSslRedirects(false)`, `SafePublicEndpointDns`, and `SafePublicEndpointInterceptor` to block HTTPS→HTTP downgrades and cross-host redirects.
- Raw socket diagnostic probes MUST filter every resolved IP via `CustomEndpointValidator.checkAddressRestriction(addr) == null` prior to `socket.connect(...)`.
- Hardware tuning profiles (`HardwareTuningProfile`) scale concurrency across 4 / 6 / 8 parallel streams with 32 KB / 64 KB / 128 KB I/O buffers.
- Captive portal, VPN tunnel, and metered-link capabilities are inspected via `ConnectivityManager.NetworkCapabilities` before emitting measurements.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/data/network/SpeedTestEngine.kt`
- `app/src/main/java/com/example/data/network/BackendEndpoints.kt`
- `app/src/main/java/com/example/data/network/NetworkDiagnosticsEngine.kt`
- `app/src/main/java/com/example/domain/security/CustomEndpointValidator.kt`
- `app/src/main/java/com/example/data/network/ConnectivityMonitor.kt`

## 5. Verification, Calibration & Telemetry Gates
- SSRF, redirect downgrade, and protocol guard verification: `gradle :app:testDebugUnitTest --console=plain`
- Multi-connection concurrency sweep (1–32 streams) inside Android Diagnostics verifying P50/P99 latency and socket reuse %.
- TLS/HTTPS enforcement checked against `app/src/main/res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`).
