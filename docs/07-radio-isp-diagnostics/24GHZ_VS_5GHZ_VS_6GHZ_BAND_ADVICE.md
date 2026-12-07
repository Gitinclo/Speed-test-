# 2.4 Ghz vs. 5 Ghz vs. 6 Ghz BAND ADVICE

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Radio, Wi-Fi, Cellular & ISP Diagnostics |
| **Component** | ConnectivityMonitor, NetworkDiagnosticsEngine, BottleneckAnalyzer & AI Copilot |
| **Owner** | RF, Access Network & ISP Telemetry Team |
| **Implementation Alignment** | Implemented (LAN/WAN, Dual-Stack, CGNAT, Multi-Region, ISP PDF, Firebase AI Copilot) |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **2.4 Ghz vs. 5 Ghz vs. 6 Ghz BAND ADVICE** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Specifies deterministic behavior, failure-mode handling, and observable telemetry contracts for **2.4 Ghz vs. 5 Ghz vs. 6 Ghz BAND ADVICE** aligned with PulseNet's Radio, Wi-Fi, Cellular & ISP Diagnostics baseline.

## 3. Domain Invariants & Engineering Guardrails
- Separates first-hop LAN router gateway latency from WAN internet RTT to isolate local Wi-Fi contention vs. ISP last-mile congestion.
- Detects IPv4/IPv6 dual-stack reachability, CGNAT (`100.64.0.0/10`), VPN transport flags, metered links, and Wi-Fi band/RSSI/link-speed metrics (`ConnectivityManager` + API 29+ `TransportInfo`).
- Single-stream vs. multi-stream download ratio flags ISP per-flow shaping, TCP window limits, or middlebox throttling.
- AI Network Copilot and router-LED photo diagnostics run through **Firebase AI Logic** (`Firebase.ai`) with default-on PII redaction and `RGB_565` downscaled bitmaps.
- ISP SLA evidence reports export via native Android `PdfDocument` with HMAC-SHA256 integrity digests (`TelemetryIntegritySigner`) and `FileProvider` scoped URIs.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/data/network/ConnectivityMonitor.kt`
- `app/src/main/java/com/example/data/network/NetworkDiagnosticsEngine.kt`
- `app/src/main/java/com/example/domain/diagnostics/BottleneckAnalyzer.kt`
- `app/src/main/java/com/example/data/export/IspEvidencePdfExporter.kt`
- `app/src/main/java/com/example/data/ai/PulseNetGeminiRepository.kt`

## 5. Verification, Calibration & Telemetry Gates
- Diagnostics & bottleneck analyzer tests: `gradle :app:testDebugUnitTest --console=plain`
- ISP PDF exporter & PII redaction tests validating zero raw SSID/IP leakage when `redactSensitiveExports = true`.
- Field check against regional PoPs (India/APAC, NA, EU) and TRAI/FCC SLA baselines.
