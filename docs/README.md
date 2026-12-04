# PulseNet & Speed-test- Master Documentation Index

Welcome to the unified engineering documentation suite for **PulseNet** (`com.aistudio.pulsenet.kxwrmq`) and the **`Gitinclo/Speed-test-`** multi-platform speed test architecture.

All documentation lives outside `app/src/main/assets/` and `app/src/main/res/` so the Android APK remains lean while giving engineers, SREs, partners, and AI coding assistants complete architectural, protocol, algorithmic, and operational specifications.

---

## 1. Tier-1 Deep Core Specifications (Start Here)

These flagship technical specifications document the exact algorithms, wire contracts, thresholds, Room schemas, and Compose rendering pipelines implemented in **PulseNet Android** and standardized across **`Gitinclo/Speed-test-`**:

| Area | Deep Technical Specification | Highlights |
| --- | --- | --- |
| **Core Architecture** | [`01_core_and_architecture/README.md`](01_core_and_architecture/README.md) | Engineering philosophy, anti-cache/anti-compression rules, PulseNet baseline |
| **System Architecture** | [`01_core_and_architecture/ARCHITECTURE.md`](01_core_and_architecture/ARCHITECTURE.md) | Clean/MVVM layers, multi-platform parity, concurrency & invariants |
| **Test Lifecycle** | [`01_core_and_architecture/SPEED_TEST_LIFECYCLE.md`](01_core_and_architecture/SPEED_TEST_LIFECYCLE.md) | `Idle → Latency → Download → Upload → Summary`, abort & handover guards |
| **Wire / HTTP Protocol** | [`01_core_and_architecture/CLIENT_SERVER_PROTOCOL.md`](01_core_and_architecture/CLIENT_SERVER_PROTOCOL.md) | Cloudflare & custom `/ping`, `/download`, `/upload`, `/meta` contracts |
| **Download Engine** | [`02_throughput_engines/DOWNLOAD_ENGINE_SPEC.md`](02_throughput_engines/DOWNLOAD_ENGINE_SPEC.md) | 1–8 HTTP/2 streams, 32 KiB zero-alloc reads, 600 ms window, data caps |
| **Upload Engine** | [`02_throughput_engines/UPLOAD_ENGINE_SPEC.md`](02_throughput_engines/UPLOAD_ENGINE_SPEC.md) | 256 KiB random high-entropy pool, 8 MiB streaming POSTs, uplink bloat |
| **Warm-Up Trimming** | [`02_throughput_engines/WARMUP_AND_SLOW_START_TRIMMING.md`](02_throughput_engines/WARMUP_AND_SLOW_START_TRIMMING.md) | TCP slow-start BDP analysis, 1.5s warm-up discard, 10% trimmed mean |
| **Idle Latency** | [`03_latency_jitter_packet_loss/IDLE_LATENCY_MEASUREMENT.md`](03_latency_jitter_packet_loss/IDLE_LATENCY_MEASUREMENT.md) | `LatencyTracker` HTTP 0B & TCP SYN-ACK probes, adaptive convergence `SE <= 1.5 ms` |
| **Loaded Latency** | [`03_latency_jitter_packet_loss/LOADED_LATENCY_AND_BUFFERBLOAT.md`](03_latency_jitter_packet_loss/LOADED_LATENCY_AND_BUFFERBLOAT.md) | Concurrent `RollingLatencyWindow(16)` probing during DL & UL saturation |
| **Bufferbloat Grading** | [`03_latency_jitter_packet_loss/BUFFERBLOAT_GRADING_ALGORITHM.md`](03_latency_jitter_packet_loss/BUFFERBLOAT_GRADING_ALGORITHM.md) | Waveform-calibrated `A+` through `F` thresholds & `max(downDelta, upDelta)` |
| **Jitter & RFC 3550** | [`03_latency_jitter_packet_loss/JITTER_RFC3550_CALCULATION.md`](03_latency_jitter_packet_loss/JITTER_RFC3550_CALCULATION.md) | Chronological outlier trimming, PDV jitter, RFC 3550 Section A.8 formula |
| **Wi-Fi PHY & RSSI** | [`05_network_diagnostics_and_rf/WIFI_PHY_LINK_SPEED_AND_RSSI.md`](05_network_diagnostics_and_rf/WIFI_PHY_LINK_SPEED_AND_RSSI.md) | `ConnectivityMonitor`, API 29+ `transportInfo`, 2.4/5/6 GHz, `-75 dBm` alerts |
| **Android Networking** | [`06_client_sdks_and_platforms/MOBILE_ANDROID_OKHTTP_CRONET.md`](06_client_sdks_and_platforms/MOBILE_ANDROID_OKHTTP_CRONET.md) | Tuned OkHttp HTTP/2 pool, `suspendCancellableCoroutine`, Cronet HTTP/3 path |
| **Result JSON & Share** | [`07_telemetry_analytics_and_storage/RESULT_PAYLOAD_JSON_SCHEMA.md`](07_telemetry_analytics_and_storage/RESULT_PAYLOAD_JSON_SCHEMA.md) | `SpeedTestExportPayload` v1.0 JSON + 1080×1350 PNG via `FileProvider` |
| **Speedometer Gauge** | [`09_ui_ux_and_visualization/SPEEDOMETER_GAUGE_ANIMATION_SPEC.md`](09_ui_ux_and_visualization/SPEEDOMETER_GAUGE_ANIMATION_SPEC.md) | `CircularSpeedGauge` 270° piece-wise scale (`0..1G`), spring needle, peak hold |
| **Live Bandwidth Chart** | [`09_ui_ux_and_visualization/REALTIME_SPARKLINE_GRAPH_SPEC.md`](09_ui_ux_and_visualization/REALTIME_SPARKLINE_GRAPH_SPEC.md) | `RealtimeBandwidthChart` dual-series cubic spline, warm-up shade, scrubbing |
| **Coroutines & Worker** | [`18_mobile_app_architecture/ANDROID_KOTLIN_COROUTINES_ENGINE.md`](18_mobile_app_architecture/ANDROID_KOTLIN_COROUTINES_ENGINE.md) | Structured concurrency, `channelFlow`, 15-min `NetworkMonitorWorker` |
| **Room SQLite Schema** | [`18_mobile_app_architecture/LOCAL_SQLITE_HISTORY_MIGRATIONS.md`](18_mobile_app_architecture/LOCAL_SQLITE_HISTORY_MIGRATIONS.md) | `PulseNetDatabase` v3, `MIGRATION_1_2` & `MIGRATION_2_3`, Private One-Off mode |

---

## 2. Complete 25-Domain Engineering Suite (500 Markdown Specifications)

Every domain directory contains **20 canonical Markdown specifications** (`25 × 20 = 500` files total), aligned across both **PulseNet Android** and the multi-platform **`Gitinclo/Speed-test-`** ecosystem:

| # | Domain | Directory (Lead Spec) | Files | Scope Summary |
| :---: | --- | --- | :---: | --- |
| 01 | **Core & System Architecture** | [`01_core_and_architecture/`](01_core_and_architecture/README.md) | 20 | System design, test lifecycle, client-server protocol, monotonic timers, RFC 6349 & ITU-T Y.1540 |
| 02 | **Throughput & Bandwidth Engines** | [`02_throughput_engines/`](02_throughput_engines/DOWNLOAD_ENGINE_SPEC.md) | 20 | Parallel download/upload engines, TCP window/BDP, BBR/CUBIC, HTTP/2 & QUIC, warm-up trimming |
| 03 | **Latency, Jitter, Packet Loss & Bufferbloat** | [`03_latency_jitter_packet_loss/`](03_latency_jitter_packet_loss/IDLE_LATENCY_MEASUREMENT.md) | 20 | Idle & loaded RTT, Waveform Bufferbloat grading, RPM, RFC 3550 jitter, IPDV, UDP loss, MOS |
| 04 | **Server Selection, Edge Nodes & Anycast** | [`04_server_selection_and_anycast/`](04_server_selection_and_anycast/SERVER_DISCOVERY_ALGORITHM.md) | 20 | Server discovery, GeoIP/BGP Anycast, proximity probing, Happy Eyeballs, bare-metal NIC offloads |
| 05 | **Network Diagnostics & QoE** | [`05_network_diagnostics_and_rf/`](05_network_diagnostics_and_rf/WIFI_PHY_LINK_SPEED_AND_RSSI.md) | 20 | Connection type, Wi-Fi PHY/RSSI, 5G RSRP/SINR, VPN/CGNAT/captive portal, gaming/video QoE |
| 06 | **Client SDKs & Cross-Platform Engines** | [`06_client_sdks_and_platforms/`](06_client_sdks_and_platforms/MOBILE_ANDROID_OKHTTP_CRONET.md) | 20 | Android OkHttp/Cronet, iOS Network.framework, Web Workers/WASM, CLI/OpenWrt, Data Saver SDK |
| 07 | **Telemetry, Analytics & Speed Indexes** | [`07_telemetry_analytics_and_storage/`](07_telemetry_analytics_and_storage/RESULT_PAYLOAD_JSON_SCHEMA.md) | 20 | Result JSON schema, ClickHouse/Timescale, Kafka ingestion, H3 maps, share cards, GDPR/CCPA |
| 08 | **Security, Anti-Cheat & Abuse Prevention** | [`08_security_anti_cheat_and_abuse/`](08_security_anti_cheat_and_abuse/RESULT_INTEGRITY_HMAC_SIGNING.md) | 20 | HMAC signing, nonce anti-replay, App Check, token-bucket rate limits, DDoS & anti-compression |
| 09 | **UI/UX, Gauges & Data Visualization** | [`09_ui_ux_and_visualization/`](09_ui_ux_and_visualization/SPEEDOMETER_GAUGE_ANIMATION_SPEC.md) | 20 | Circular gauge animation, real-time sparkline, non-linear scale, WCAG/RTL, dark mode, 60fps |
| 10 | **Testing, QA, Operations & Governance** | [`10_testing_qa_ops_and_governance/`](10_testing_qa_ops_and_governance/LOCAL_DEVELOPMENT_DOCKER_COMPOSE.md) | 20 | Docker Compose lab, `tc netem`, iPerf3/Flent calibration, chaos testing, runbooks, governance |
| 11 | **Wire Protocol & Framing Specifications** | [`11_protocol_wire_specs/`](11_protocol_wire_specs/CONTROL_CHANNEL_FRAMING.md) | 20 | Binary headers, control framing, capability negotiation, chunk ACKs, QUIC datagrams, PCAP |
| 12 | **ISP & Enterprise SLA Features** | [`12_isp_and_enterprise_features/`](12_isp_and_enterprise_features/ISP_SLA_VERIFICATION_MODE.md) | 20 | SLA verification, FCC Broadband Labels, cron tests, TR-069/USP, multi-WAN, RBAC, PDF certs |
| 13 | **Wi-Fi & Local LAN Diagnostics** | [`13_wifi_and_lan_diagnostics/`](13_wifi_and_lan_diagnostics/WIFI_STANDARDS_80211_BE_AX_AC.md) | 20 | 802.11be/ax/ac, 2.4/5/6 GHz bands, MCS/spatial streams, mesh backhaul, double NAT, LAN iPerf |
| 14 | **Cellular & Mobile Radio Metrics** | [`14_cellular_and_mobile_radio/`](14_cellular_and_mobile_radio/5G_SA_VS_5G_NSA_DETECTION.md) | 20 | 5G SA/NSA, mmWave/sub-6, RSRP/RSRQ/SINR, carrier throttling, handovers, Starlink LEO profile |
| 15 | **Algorithms & Mathematical Models** | [`15_algorithms_and_math_models/`](15_algorithms_and_math_models/THROUGHPUT_TRIMMED_MEAN_FORMULA.md) | 20 | Trimmed mean, EMA, RFC 3550 math, CUBIC/BBR, BDP, Z-score/IQR, T-Digest, spline interpolation |
| 16 | **Database & Data Engineering** | [`16_database_and_data_engineering/`](16_database_and_data_engineering/POSTGRESQL_METADATA_SCHEMA.md) | 20 | PostgreSQL, ClickHouse DDL, Redis sessions, partitioning, Flink rollups, zero-downtime DR |
| 17 | **Frontend Web Application Architecture** | [`17_frontend_web_architecture/`](17_frontend_web_architecture/SPA_STATE_MANAGEMENT_STORE.md) | 20 | SPA store, Web Worker isolation, Streams API, Canvas vs SVG, rAF sync, IndexedDB, Web Vitals |
| 18 | **Mobile App Architecture** | [`18_mobile_app_architecture/`](18_mobile_app_architecture/ANDROID_KOTLIN_COROUTINES_ENGINE.md) | 20 | Android Coroutines, iOS Swift Concurrency, ConnectivityManager, Room migrations, Play Data Safety |
| 19 | **Server Infrastructure & Linux Tuning** | [`19_server_infrastructure_and_linux/`](19_server_infrastructure_and_linux/LINUX_KERNEL_SYSCTL_NETWORK_TUNING.md) | 20 | Linux `sysctl`, TCP rmem/wmem, NIC ring buffers, IRQ affinity, BBR, Go/Rust daemons, BGP FRR |
| 20 | **Observability, SRE & Incident Ops** | [`20_observability_sre_and_incident_ops/`](20_observability_sre_and_incident_ops/SLI_SLO_SLA_AVAILABILITY_ACCURACY.md) | 20 | SLI/SLO burn rates, OpenTelemetry, global canaries, on-call escalation, incident runbooks |
| 21 | **QA, Calibration & Measurement Accuracy** | [`21_qa_calibration_and_accuracy/`](21_qa_calibration_and_accuracy/ACCURACY_BENCHMARK_VS_OOKLA_FAST_MLAB.md) | 20 | Ookla/Fast/M-Lab calibration, Fiber/DOCSIS/DSL/5G/Starlink profiles, fuzzing, 24h soak tests |
| 22 | **Open Source & Community Hosting** | [`22_open_source_and_community/`](22_open_source_and_community/GOVERNANCE_AND_MAINTAINERS.md) | 20 | Maintainers, RFC/ADR templates, community test server hosting, issue/PR checklists, roadmap |
| 23 | **Partner & Ecosystem Integrations** | [`23_partner_and_ecosystem_integrations/`](23_partner_and_ecosystem_integrations/REST_API_OPENAPI_SPECIFICATION.md) | 20 | OpenAPI REST, GraphQL, webhooks, Prometheus/Grafana/Home Assistant, Python & Node.js SDKs |
| 24 | **Legal, Privacy & Network Compliance** | [`24_legal_compliance_and_policies/`](24_legal_compliance_and_policies/TERMS_OF_SERVICE.md) | 20 | ToS, Privacy Policy, DPA, CC-BY 4.0 Open Data, VPAT accessibility, COPPA, compliance audits |
| 25 | **Product Strategy & Growth** | [`25_product_strategy_and_monetization/`](25_product_strategy_and_monetization/PRODUCT_VISION_AND_POSITIONING.md) | 20 | Product vision, personas, competitive landscape, ad-free monetization, ASO, viral sharing, 6G R&D |

---

## 3. Standalone Master Specification & Modular Reference Suite (Preserved)

The original PulseNet standalone specification and pre-existing modular reference collections remain intact and fully cross-referenced:

- [**PulseNet Master Technical Specification (`PULSENET_SPECIFICATION.md`)**](PULSENET_SPECIFICATION.md) — Standalone 1,000+ line Android engineering manual covering architecture, Cloudflare & custom HTTP/2 contracts, math, `ConnectivityManager` safeguards, WorkManager, Room, and UI testing matrices.

| Collection | Directory | Scope |
| --- | --- | --- |
| Diagnostic Fault Runbooks | [`reference/diagnostic_runbooks/`](reference/diagnostic_runbooks/INDEX.md) | Remediation guides for transport switches, captive portals, TLS, bufferbloat, and compression |
| Android Platform & Play Compliance Notes | [`reference/android_platform_notes/`](reference/android_platform_notes/INDEX.md) | API 26–36 compatibility notes for `ConnectivityManager`, WorkManager, Room, and Play compliance |
