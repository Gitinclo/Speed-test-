# Core & System Architecture — Domain 01 Hub

> **Document ID:** `ST-01-01`  
> **Domain 01:** Core & System Architecture  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [Next: System Architecture →](./ARCHITECTURE.md)

---

## 1. Mission & Engineering Philosophy

Measuring real-world internet throughput and responsiveness is deceptively subtle. Naive single-connection HTTP downloads measure OS/CDN caching, TCP slow-start ramps, middlebox gzip compression, or throttled origin servers rather than the subscriber's actual last-mile link.

The **Speed-test- / PulseNet** platform is engineered around five non-negotiable measurement principles:

1. **Anti-Cache & Anti-Compression by Construction:** Every probe and bulk transfer carries unique cache-busting query tokens (`cb=<12-char-hex>`), strict `Cache-Control: no-store, no-cache, must-revalidate`, `Pragma: no-cache`, `Accept-Encoding: identity`, and cryptographically random upload byte streams.
2. **Multi-Stream Saturation & TCP Slow-Start Trimming:** Parallel HTTP/2 streams (default `6`, configurable `1..8` in PulseNet) overcome single-stream BDP/TCP window limits while discarding the initial warm-up ramp (`1,500 ms` foreground / `1,000 ms` compact background) before calculating a 10%-trimmed steady-state mean.
3. **Responsiveness Under Load (Bufferbloat):** Peak Mbps alone hides router queue bloat. Concurrent ICMP-like RTT probes run during download and upload saturation to compute Waveform-calibrated **A+ through F** Bufferbloat grades.
4. **Transport Isolation & Metered Protection:** Active `ConnectivityManager.NetworkCallback` monitoring aborts runs immediately upon mid-test Wi-Fi↔Cellular handovers or loss, while hard byte caps (`50 / 150 / 300 / 500 MB`) protect cellular data plans.
5. **Privacy-First Local & Open Telemetry:** Transparent disclosure of IP/ISP/ASN metadata, zero-permission `FileProvider` PNG/JSON sharing, and a first-class **Private One-Off Mode** that executes full benchmarks without persisting history to SQLite/Room.

---

## 2. PulseNet Android Reference Baseline

The live Android application in this repository serves as the reference native mobile client for the `Gitinclo/Speed-test-` specification suite:

| Attribute | Live PulseNet Android Value |
| --- | --- |
| **Application ID / Namespace** | `com.aistudio.pulsenet.kxwrmq` / `com.example` |
| **SDK Baseline** | `minSdk 26` (Android 8.0) · `targetSdk 36` |
| **UI & Design System** | Jetpack Compose + Material 3 Dark Precision Telemetry (`#070B12` Obsidian, `#00E5FF` Cyan, `#10B981` Emerald, `#F59E0B` Amber) |
| **Transport Engine** | `SpeedTestEngine` (OkHttp HTTP/2 + HTTP/1.1 fallback, 64 max requests, 16 per host, 15s HTTP/2 keepalive ping) |
| **Latency Engine** | `LatencyTracker` (HTTP zero-byte & TCP SYN-ACK probes, adaptive convergence `SE <= 1.5 ms`, PDV + RFC 3550 jitter, `RollingLatencyWindow`) |
| **Background Watchdog** | `NetworkMonitorWorker` (`WorkManager`, 15-min periodic Wi-Fi health & RSSI/PHY/band/ping checks, 30-day Room pruning) |
| **Persistence** | Room SQLite (`pulsenet_telemetry.db`, Schema v3 with `MIGRATION_1_2` & `MIGRATION_2_3`) + Jetpack DataStore |
| **Export & Sharing** | `SpeedTestShareExporter` (v1.0 JSON schema + 1080×1350 PNG summary card via `FileProvider`) |

---

## 3. Domain 01 Document Directory

| # | Document | Focus |
| --- | --- | --- |
| 01 | [`README.md`](./README.md) | Domain overview, measurement principles, and PulseNet baseline |
| 02 | [`ARCHITECTURE.md`](./ARCHITECTURE.md) | End-to-end client-edge architecture and PulseNet MVVM/Clean layers |
| 03 | [`SYSTEM_DESIGN.md`](./SYSTEM_DESIGN.md) | High-level distributed system design across clients, control plane, and edge |
| 04 | [`SPEED_TEST_LIFECYCLE.md`](./SPEED_TEST_LIFECYCLE.md) | Phase state machine (`Idle → Latency → Download → Upload → Summary`) & abort guards |
| 05 | [`MEASUREMENT_PIPELINE.md`](./MEASUREMENT_PIPELINE.md) | End-to-end telemetry transformation from socket bytes to trimmed steady-state metrics |
| 06 | [`CLIENT_SERVER_PROTOCOL.md`](./CLIENT_SERVER_PROTOCOL.md) | HTTP/2 REST/streaming contract (`/meta`, `/ping`, `/download`, `/upload`) |
| 07 | [`TEST_EXECUTION_STATE_MACHINE.md`](./TEST_EXECUTION_STATE_MACHINE.md) | Strict transition matrix and error/cancellation recovery invariants |
| 08 | [`DATA_FLOW_DIAGRAM.md`](./DATA_FLOW_DIAGRAM.md) | Flow of samples, UI state, Room persistence, and share exports |
| 09 | [`SERVICE_TOPOLOGY.md`](./SERVICE_TOPOLOGY.md) | Regional PoPs, Anycast edge nodes, control directory, and telemetry ingestion |
| 10 | [`EDGE_NETWORK_DESIGN.md`](./EDGE_NETWORK_DESIGN.md) | Unthrottled edge node placement and ISP peering strategy |
| 11 | [`MULTI_REGION_DEPLOYMENT.md`](./MULTI_REGION_DEPLOYMENT.md) | Multi-region routing (`AUTO`, `US_EAST`, `US_WEST`, `EU_WEST`, `AP_SOUTH`, `AP_EAST`) |
| 12 | [`HIGH_AVAILABILITY_AND_FAILOVER.md`](./HIGH_AVAILABILITY_AND_FAILOVER.md) | Active health checks, node draining, and automatic fallback |
| 13 | [`SCALABILITY_PLAN.md`](./SCALABILITY_PLAN.md) | Horizontal scaling for concurrent multi-Gbps measurement workloads |
| 14 | [`CAPACITY_PLANNING_10G_100G.md`](./CAPACITY_PLANNING_10G_100G.md) | 10G/100G NIC headroom, CPU/IRQ budgets, and concurrent session math |
| 15 | [`ZERO_COPY_NETWORKING_DESIGN.md`](./ZERO_COPY_NETWORKING_DESIGN.md) | `sendfile`/mmap payload pools and zero-allocation client scratch buffers |
| 16 | [`CLOCK_SYNCHRONIZATION_NTP_PTP.md`](./CLOCK_SYNCHRONIZATION_NTP_PTP.md) | Server-side NTP/PTP alignment for multi-node telemetry correlation |
| 17 | [`MONOTONIC_TIMER_SPEC.md`](./MONOTONIC_TIMER_SPEC.md) | Monotonic clock requirements (`System.nanoTime()`, `performance.now()`) |
| 18 | [`DESIGN_TRADEOFFS.md`](./DESIGN_TRADEOFFS.md) | HTTP/2 vs. raw sockets, trimmed mean vs. peak, quick vs. thorough profiles |
| 19 | [`RFC_6349_COMPLIANCE.md`](./RFC_6349_COMPLIANCE.md) | Alignment with RFC 6349 Framework for TCP Throughput Testing |
| 20 | [`ITU_T_Y1540_ALIGNMENT.md`](./ITU_T_Y1540_ALIGNMENT.md) | Alignment with ITU-T Y.1540 IP packet transfer performance parameters |

---

## 4. Cross-Domain Deep Specifications

- **Throughput Engines:** [Download Engine Spec](../02_throughput_engines/DOWNLOAD_ENGINE_SPEC.md) · [Upload Engine Spec](../02_throughput_engines/UPLOAD_ENGINE_SPEC.md) · [Warm-Up & Slow-Start Trimming](../02_throughput_engines/WARMUP_AND_SLOW_START_TRIMMING.md)
- **Latency & Bufferbloat:** [Idle Latency Measurement](../03_latency_jitter_packet_loss/IDLE_LATENCY_MEASUREMENT.md) · [Loaded Latency & Bufferbloat](../03_latency_jitter_packet_loss/LOADED_LATENCY_AND_BUFFERBLOAT.md) · [Bufferbloat Grading](../03_latency_jitter_packet_loss/BUFFERBLOAT_GRADING_ALGORITHM.md) · [RFC 3550 Jitter](../03_latency_jitter_packet_loss/JITTER_RFC3550_CALCULATION.md)
- **Mobile & Visualization:** [Android OkHttp & Cronet](../06_client_sdks_and_platforms/MOBILE_ANDROID_OKHTTP_CRONET.md) · [Android Coroutines Engine](../18_mobile_app_architecture/ANDROID_KOTLIN_COROUTINES_ENGINE.md) · [Speedometer Gauge Spec](../09_ui_ux_and_visualization/SPEEDOMETER_GAUGE_ANIMATION_SPEC.md) · [Realtime Sparkline Chart Spec](../09_ui_ux_and_visualization/REALTIME_SPARKLINE_GRAPH_SPEC.md)
