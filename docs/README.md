# PulseNet & Speed-test- Master Documentation Index

Welcome to the unified engineering documentation suite for **PulseNet** (`com.aistudio.pulsenet.kxwrmq`) and the **`Gitinclo/Speed-test-`** multi-platform speed test architecture.

All documentation, templates, workflows, and scripts live strictly outside `app/src/main/assets/` and `app/src/main/res/` so the compiled Android APK/AAB and single **7.1 MB** R8 Full Mode `classes.dex` remain lean while giving engineers, SREs, partners, and AI coding assistants complete architectural, protocol, algorithmic, Play Vitals, and operational specifications.

> **Scope Notice — Implemented Core vs. Architectural Reference & Roadmap:**
> - **Implemented & Locally Verified Core:** The native Android Kotlin/Compose app (`app/`), Node 20 Cloud Control Plane (`cloud/control-plane/`), GCP Spend Kill-Switch (`cloud/spend-killswitch/`), Firestore Rules (`firestore.rules` + `firestore.test.js`), Terraform IaC (`infra/terraform/`), and operational runbooks (`PLAY_STORE_LAUNCH_GUIDE.md`, `OBSERVABILITY_AND_SLO_BASELINE.md`, `INCIDENT_RESPONSE_RUNBOOK.md`, `CLOUD_BILLING_INDIA_RUNBOOK.md`, `openapi.yaml`). See [`../README.md`](../README.md) and [`../AUDIT_REPORT.md`](../AUDIT_REPORT.md) for the live-verified status matrix.
> - **Optional / Non-Core Prototype:** `cloud/edge-rust/` (isolated optional Rust edge crate, compiled in its own CI job, not required for production Cloud Run deployments).
> - **Architectural Reference & Roadmap Library:** The 12-domain (`509` files) and 25-domain (`500` files) specification suites below serve as long-term protocol, calibration, multi-platform, and SRE reference/roadmap blueprints; individual specs are not all implemented in the current Android/Cloud release.

- **Canonical Manifest:** [`../pulsenet_speedtest_docs_manifest.md`](../pulsenet_speedtest_docs_manifest.md)
- **Automated Pruning & Scaffolding Script:** [`../scripts/organize_speedtest_docs.sh`](../scripts/organize_speedtest_docs.sh)

---

## 1. PulseNet 12-Domain Engineering Reference Suite (509 Specs + GitHub Templates & CI Workflows)

Reference specifications aligned with PulseNet's verified Android Kotlin/Compose client (`Room v8`, `OkHttp 4.10.0`, `kotlinx.serialization 1.8.0`, recurring-only `Play Billing 7.1.1`, `R8 Full Mode` 7.1 MB DEX, 16 KB page alignment, `MemoryAndStorageOptimizer`) and `asia-south1` zero-dependency Node 20 Cloud Control Plane:

| # | Domain | Directory (Lead Spec) | Files | Scope Summary |
| :---: | --- | --- | :---: | --- |
| 01 | **Measurement Physics & Throughput Algorithms** | [`01-measurement-physics/`](01-measurement-physics/THROUGHPUT_MATHEMATICS.md) | 50 | Decimal Mbps (`1e6` bps), TCP/TLS/IP overhead, slow-start warm-up trimming, EWMA, BDP, `RotatingPayloadPool`, ITU-T Y.1540 |
| 02 | **Latency, Jitter & Bufferbloat Engine** | [`02-latency-jitter-bufferbloat/`](02-latency-jitter-bufferbloat/IDLE_RTT_PING_METHODOLOGY.md) | 45 | Idle & loaded DL/UL RTT, Bufferbloat `A+`–`F`, Apple RPM, RFC 3550 jitter, P95/P99/P999, AQM fingerprinting, VoIP/Gaming MOS |
| 03 | **Network Protocols & Transport Layer** | [`03-network-protocols/`](03-network-protocols/HTTP2_MULTIPLEXING_STREAM_WEIGHTS.md) | 45 | HTTP/1.1, HTTP/2, HTTP/3 QUIC, Cloudflare edge, dual-stack IPv4/IPv6 Happy Eyeballs, CGNAT/464XLAT, TLS 1.3, OkHttp & Cronet |
| 04 | **Server Infrastructure, Anycast & Routing** | [`04-server-infrastructure/`](04-server-infrastructure/SERVER_SELECTION_ALGORITHM.md) | 45 | Server selection, Anycast vs. unicast, BGP/ASN affinity, slab rate limiting, Linux `sysctl`/`XDP`, `asia-south1` PoPs, optional Rust edge |
| 05 | **Android Client Architecture & Jetpack Compose** | [`05-android-client-architecture/`](05-android-client-architecture/CLEAN_ARCHITECTURE_LAYER_MAP.md) | 45 | Clean/MVI, manual `AppContainer` DI, 60/120 FPS Canvas gauges, Room v8, WorkManager, `ConnectivityManager`, Play Billing & ledgers |
| 06 | **Android RAM, ROM & Play Vitals Optimization** | [`06-ram-rom-vitals/`](06-ram-rom-vitals/GOOGLE_PLAY_FEB_2027_MEMORY_POLICY.md) | 45 | Play Feb 2027 memory policy, 90 MB FG / 45 MB BG targets, R8 Full Mode 7.1 MB DEX, Moshi removal, 16 KB alignment, `Mutex` WAL compaction |
| 07 | **Radio, Wi-Fi, Cellular & ISP Diagnostics** | [`07-radio-isp-diagnostics/`](07-radio-isp-diagnostics/ISP_THROTTLING_DETECTION_ENGINE.md) | 45 | ISP throttling & Wehe probes, FCC/TRAI/BEREC alignment, Wi-Fi 6E/7, 5G NR SA/NSA, LAN vs. WAN isolation, Firebase AI Copilot & ISP PDF |
| 08 | **Telemetry Schema, Analytics & Open Data** | [`08-telemetry-open-data/`](08-telemetry-open-data/TEST_RESULT_CANONICAL_SCHEMA_V3.md) | 40 | Canonical schema, H3 geo aggregation, PII truncation/redaction, signed sync, webhooks/Prometheus/Grafana/MQTT, hash-chained audit trail |
| 09 | **UI/UX, Accessibility & Data Visualization** | [`09-ui-ux-visualization/`](09-ui-ux-visualization/DESIGN_SYSTEM_OBSIDIAN_TELEMETRY.md) | 40 | Obsidian Telemetry M3 theme, WCAG AAA tokens, logarithmic Canvas gauge, empty-state Canvas radar, TalkBack, foldable adaptive layouts |
| 10 | **Calibration, Verification & Lab Testing** | [`10-calibration-qa-lab/`](10-calibration-qa-lab/LINUX_TC_NETEM_IMPAIRMENT_LAB.md) | 45 | `tc netem`/TBF/HTB lab, `iperf3`/NDT7 parity (`±2%` target), Room v1–v8 migrations, billing tamper tests, 4 GB RAM soak & R8 release QA |
| 11 | **Security, Anti-Abuse & Play Store Compliance** | [`11-security-play-compliance/`](11-security-play-compliance/GOOGLE_PLAY_DATA_SAFETY_FORM.md) | 40 | Play Data Safety, SDK 36, 16 KB compliance, `network_security_config`, SSRF/redirect defense, HMAC/nonce replay, DPDP 2023 & GDPR |
| 12 | **ADRs, Incident Runbooks & GitHub Automation** | [`12-runbooks-adrs/`](12-runbooks-adrs/ADR-0002-OKHTTP-OVER-CRONET-DEFAULT.md) | 24 + 16 | `ADR-0002`–`ADR-0010`, `RUNBOOK-01`–`RUNBOOK-15`, plus `CODEOWNERS`, 5 Issue templates, 2 PR templates, and 11 SHA-pinned CI/CD workflows in [`.github/`](../.github/workflows/android-ci.yml) |

### Key ADRs & Operational Runbooks
- **Architecture Decision Records:** [`ADR-0002` OkHttp Default](12-runbooks-adrs/ADR-0002-OKHTTP-OVER-CRONET-DEFAULT.md) • [`ADR-0003` Kotlinx Serialization over Moshi](12-runbooks-adrs/ADR-0003-KOTLINX-SERIALIZATION-OVER-MOSHI.md) • [`ADR-0004` Canvas Gauge over Raster/Lottie](12-runbooks-adrs/ADR-0004-CANVAS-GAUGE-OVER-LOTTIE-RASTER.md) • [`ADR-0005` Room WAL Truncate Compaction](12-runbooks-adrs/ADR-0005-ROOM-WAL-TRUNCATE-COMPACTION.md) • [`ADR-0006` Adaptive Multi-Stream Scaling](12-runbooks-adrs/ADR-0006-MULTI-STREAM-ADAPTIVE-SCALING.md) • [`ADR-0007` Loaded-Ping Bufferbloat](12-runbooks-adrs/ADR-0007-BUFFERBLOAT-LOADED-PING-METHOD.md) • [`ADR-0008` IPv6 Happy Eyeballs](12-runbooks-adrs/ADR-0008-IPV6-HAPPY-EYEBALLS-RACING.md) • [`ADR-0009` Append-Only Billing Ledger](12-runbooks-adrs/ADR-0009-APPEND-ONLY-BILLING-LEDGER.md) • [`ADR-0010` Zero LeakCanary in APK](12-runbooks-adrs/ADR-0010-ZERO-LEAKCANARY-IN-RELEASE-APK.md)
- **Operational, Launch & Observability Runbooks:** [`PLAY_STORE_LAUNCH_GUIDE.md`](PLAY_STORE_LAUNCH_GUIDE.md) • [`OBSERVABILITY_AND_SLO_BASELINE.md`](OBSERVABILITY_AND_SLO_BASELINE.md) • [`DEPENDABOT_PR_TRIAGE_GUIDE.md`](DEPENDABOT_PR_TRIAGE_GUIDE.md) • [`INCIDENT_RESPONSE_RUNBOOK.md`](INCIDENT_RESPONSE_RUNBOOK.md) • [`CLOUD_BILLING_INDIA_RUNBOOK.md`](CLOUD_BILLING_INDIA_RUNBOOK.md) • [`HIGH_DENSITY_EDGE_AND_COST_BLUEPRINT.md`](HIGH_DENSITY_EDGE_AND_COST_BLUEPRINT.md) • [`POST_QUANTUM_ENCRYPTION_AUDIT_AND_MIGRATION.md`](POST_QUANTUM_ENCRYPTION_AUDIT_AND_MIGRATION.md) • [`PROTOCOL_DIAGNOSTICS_POWER_AND_CLOUD_CACHING.md`](PROTOCOL_DIAGNOSTICS_POWER_AND_CLOUD_CACHING.md) • [`openapi.yaml`](openapi.yaml)

---

## 2. Preserved 25-Domain Multi-Platform Reference Suite (500 Specifications)

Every pre-existing domain directory (`25 × 20 = 500` specifications) remains intact alongside the 12-domain PulseNet suite:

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

- [**PulseNet Master Technical Specification (`PULSENET_SPECIFICATION.md`)**](PULSENET_SPECIFICATION.md) — Standalone Android engineering manual covering architecture, Cloudflare & custom HTTP/2 contracts, math, `ConnectivityManager` safeguards, WorkManager, Room, and UI testing matrices.

| Collection | Directory | Scope |
| --- | --- | --- |
| Diagnostic Fault Runbooks | [`reference/diagnostic_runbooks/`](reference/diagnostic_runbooks/INDEX.md) | Remediation guides for transport switches, captive portals, TLS, bufferbloat, and compression |
| Android Platform & Play Compliance Notes | [`reference/android_platform_notes/`](reference/android_platform_notes/INDEX.md) | API 26–36 compatibility notes for `ConnectivityManager`, WorkManager, Room, and Play compliance |
