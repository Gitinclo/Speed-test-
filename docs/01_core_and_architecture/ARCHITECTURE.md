# System Architecture

> **Document ID:** `ST-01-02`  
> **Domain 01:** Core & System Architecture  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Core Hub](./README.md) · [Next: System Design →](./SYSTEM_DESIGN.md)

---

## 1. Architectural Overview

The Speed-test- / PulseNet architecture separates **high-frequency network measurement I/O**, **deterministic statistical computation**, **local durable storage**, and **60 fps reactive visualization** into strictly decoupled layers. On mobile clients, zero heavy computation or blocking I/O is permitted on the UI main thread; on edge servers, data-plane transfer endpoints remain stateless and decoupled from control-plane metadata or analytics pipelines.

```text
┌───────────────────────────────────────────────────────────────────────────────────┐
│                           CLIENT APPLICATION LAYER                                │
│  (PulseNet Android Compose · Web SPA/Workers · iOS SwiftUI · Desktop/CLI)         │
├──────────────────────────────┬────────────────────────────────────────────────────┤
│   Presentation (Main/UI)     │   Background & OS Integration                      │
│   • CircularSpeedGauge       │   • NetworkMonitorWorker (WorkManager 15m)         │
│   • RealtimeBandwidthChart   │   • ConnectivityMonitor (NetworkCallback)          │
│   • TelemetryCards / Badges  │   • SpeedTestShareExporter (FileProvider PNG/JSON) │
│   • QuickSettingsDialog      │                                                    │
├──────────────────────────────┴────────────────────────────────────────────────────┤
│                        DOMAIN & ORCHESTRATION LAYER                               │
│   • SpeedTestViewModel (StateFlow lifecycle, abort & handover guards)             │
│   • SpeedMath (Decimal Mbps, 600ms window, 10% trimmed mean, Bufferbloat A+..F)   │
│   • Domain Models (SpeedTestRecord, UserSettings, ServerRegion, TestMode)         │
├──────────────────────────────────────┬────────────────────────────────────────────┤
│        NETWORK DATA PLANE            │          LOCAL STORAGE LAYER               │
│   • SpeedTestEngine (OkHttp HTTP/2)  │   • PulseNetDatabase (Room SQLite v3)      │
│     - Parallel Download Workers (1-8)│     - speed_test_records                   │
│     - Parallel Upload Workers (1-8)  │     - network_health_logs (30d retention)  │
│     - 10 Hz Sampler Coroutine        │   • SettingsRepository (Jetpack DataStore) │
│   • LatencyTracker                   │   • Private One-Off Mode (bypasses Room)   │
│     - HTTP Zero-Byte / TCP SYN-ACK   │                                            │
│     - RollingLatencyWindow (cap=16)  │                                            │
└──────────────────┬───────────────────┴────────────────────────────────────────────┘
                   │  HTTPS / TLS 1.3 / HTTP/2 (Cache-Control: no-store)
                   ▼
┌───────────────────────────────────────────────────────────────────────────────────┐
│                         EDGE MEASUREMENT INFRASTRUCTURE                           │
│   Default: Cloudflare Anycast Edge (speed.cloudflare.com /meta, /__down, /__up)   │
│   Custom:  Self-Hosted High-Throughput Node (/ping, /download, /upload)           │
│            Stateless Zero-Copy GET Streamer + Bit-Bucket POST Drain               │
└───────────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Layer Responsibilities & Dependency Direction

PulseNet adheres to **Clean Architecture + MVVM** with explicit **manual Constructor Injection** wired in `AppContainer` (`PulseNetApplication`), avoiding heavy reflection DI frameworks for fast cold start and deterministic Robolectric unit testing.

### 2.1 Presentation Layer (`com.example.ui.*`)
- **Unidirectional Data Flow:** Screens observe immutable `StateFlow` snapshots via `collectAsStateWithLifecycle()`.
- **60 fps Canvas Isolation:** `CircularSpeedGauge` and `RealtimeBandwidthChart` consume pre-aggregated 10 Hz `SpeedSample` lists and animate needle/sweep interpolation with Compose `spring()` physics rather than re-triggering layout passes on every socket read.
- **Adaptive Layout:** Supports Compact handheld phones and Medium/Expanded tablets/foldables via responsive spacing and `WindowInsets` edge-to-edge compliance (`enableEdgeToEdge()`).

### 2.2 Domain & Math Layer (`com.example.domain.*`)
- **Pure Kotlin, Zero Android Framework Dependencies:** `SpeedMath` and domain models (`SpeedTestRecord`, `NetworkHealthLog`, `UserSettings`, `BufferbloatGrade`, `ServerRegion`, `TestMode`) execute identically on local JVM unit tests and Android devices.
- **Single Source of Truth for Metrics:** Decimal Mbps (`bytes * 8 / (seconds * 1_000_000)`), MB/s display conversion (`Mbps / 8`), piece-wise gauge scaling, and Bufferbloat A+–F grading are centralized so UI, Room persistence, and JSON/PNG exporters never drift.

### 2.3 Network Data Plane (`com.example.data.network.*`)
- **`BackendEndpoints`:** Resolves either Cloudflare Anycast endpoints or validated custom HTTP/HTTPS base URLs with optional region parameters (`AUTO`, `US_EAST`, `US_WEST`, `EU_WEST`, `AP_SOUTH`, `AP_EAST`).
- **`SpeedTestEngine`:** Orchestrates parallel HTTP/2 streams on `Dispatchers.IO`, a `100 ms` (`10 Hz`) sampling coroutine on `Dispatchers.Default`, and concurrent loaded-latency probing via `LatencyTracker`.
- **`LatencyTracker`:** Dedicated ICMP-like latency service supporting `HTTP_ZERO_BYTE` and `TCP_HANDSHAKE` strategies, warm-up priming, adaptive sample sizing (`3..50`, default `10`, adaptive max `20`), outlier trimming, and `RollingLatencyWindow`.
- **`ConnectivityMonitor`:** Wraps `ConnectivityManager` and `WifiManager` to supply instantaneous `NetworkEnvironment` snapshots (transport, metered, validated, VPN, RSSI, PHY link speed, band, optional SSID) and real-time `observeMidTestSwitch()` cancellation signals.

### 2.4 Persistence & Background Monitoring (`com.example.data.local.*`, `com.example.worker.*`)
- **`PulseNetDatabase` (Room v3):** Stores manual/background `SpeedTestRecordEntity` rows and periodic `NetworkHealthLogEntity` rows with explicit forward-only migrations (`MIGRATION_1_2`, `MIGRATION_2_3`).
- **`SettingsRepository` (DataStore):** Persists `TestMode`, `ServerRegion`, `SpeedUnit`, `BackendMode`, custom server URL, active byte cap (`dataCapMb`), Private One-Off toggle, and background monitoring toggle.
- **`NetworkMonitorWorker` (WorkManager):** Runs every `>= 15` minutes with `NetworkType.NOT_REQUIRED` so offline intervals are logged honestly alongside Wi-Fi link degradation (`RSSI < -75 dBm` or `ping > 120 ms`). Automatically skips active HTTP probes if `container.isForegroundTestRunning` is `true` to prevent contention.

---

## 3. Multi-Platform Architecture Parity (`Gitinclo/Speed-test-`)

To keep Android, iOS, Web, Desktop, and CLI clients mutually calibrated against the same edge infrastructure:

| Subsystem | PulseNet Android | iOS Client | Web Client | CLI / Daemon |
| --- | --- | --- | --- | --- |
| **Concurrency** | Kotlin Coroutines (`Dispatchers.IO`) | Swift Concurrency (`TaskGroup`) | Web Workers + `OffscreenCanvas` | Go goroutines / Rust Tokio |
| **HTTP Engine** | OkHttp HTTP/2 (Cronet HTTP/3 future) | `URLSession` / `Network.framework` | `fetch` + `ReadableStream` | `net/http` / `hyper` + QUIC |
| **Latency Probe** | `LatencyTracker` (HTTP 0B / TCP SYN) | `NWConnection` / HTTP 0B | `fetch` 0B + Resource Timing | ICMP / TCP SYN / HTTP 0B |
| **Local History** | Room SQLite v3 | CoreData / SQLite | IndexedDB | SQLite / JSONL |
| **Export Contract** | `SpeedTestExportPayload` v1.0 | Same v1.0 JSON schema | Same v1.0 JSON schema | Same v1.0 JSON schema |

---

## 4. Architectural Invariants

1. **No Concurrency Contention Between Background & Foreground:** `NetworkMonitorWorker` inspects `isForegroundTestRunning: AtomicBoolean` before firing network probes.
2. **Hard Cancellation Guarantees:** All blocking OkHttp `Call.execute()` operations wrap inside `suspendCancellableCoroutine` with `cont.invokeOnCancellation { call.cancel() }` so user aborts or mid-test transport switches close sockets within milliseconds.
3. **Zero Storage Permissions Required:** Exporting PNG and JSON artifacts writes strictly to `context.cacheDir/shared_reports/` and grants temporary URI read access via `FileProvider`.
4. **No Floating-Point Division by Zero or NaN Leakage:** Every math entry point guards `durationMillis <= 0`, `bytes <= 0`, and non-finite `Double` values before updating UI state or database records.

---

## 5. Related Specifications

- [Speed Test Lifecycle](./SPEED_TEST_LIFECYCLE.md)
- [Client-Server Protocol](./CLIENT_SERVER_PROTOCOL.md)
- [Download Engine Spec](../02_throughput_engines/DOWNLOAD_ENGINE_SPEC.md)
- [Android Kotlin Coroutines Engine](../18_mobile_app_architecture/ANDROID_KOTLIN_COROUTINES_ENGINE.md)
- [Local SQLite History Migrations](../18_mobile_app_architecture/LOCAL_SQLITE_HISTORY_MIGRATIONS.md)
