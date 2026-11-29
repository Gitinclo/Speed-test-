# PulseNet Repository Documentation Index

Welcome to the **PulseNet** engineering documentation suite. All documentation in this directory is intentionally stored outside `app/src/main/assets/` and `app/src/main/res/` so the Android APK remains lean while giving developers and AI assistants full architectural, protocol, and diagnostic context.

## Core Specification

- [**PulseNet Master Technical Specification (`PULSENET_SPECIFICATION.md`)**](PULSENET_SPECIFICATION.md) — Standalone 1,000+ line engineering manual covering system architecture, Cloudflare & custom HTTP/2 server contracts, throughput math, TCP slow-start filtering, `ConnectivityManager.NetworkCallback` mid-test safeguards, WorkManager 24/7 Wi-Fi checks, Room/DataStore persistence, dark precision telemetry UI, and testing matrices.

## Modular Knowledge Base (`reference/`)

| Collection | Directory | File Count | Scope |
| --- | --- | --- | --- |
| Global Edge & Colocation Diagnostics | [`reference/edge_regions/`](reference/edge_regions/INDEX.md) | 250 | Regional RTT baselines, Anycast PoP routing, and ISP peering profiles across India, APAC, Europe, North America, LATAM, and MEA |
| Cellular & Broadband Network Profiles | [`reference/network_profiles/`](reference/network_profiles/INDEX.md) | 200 | Bandwidth-Delay Product (BDP) tables, TCP window sizing, and parallel stream recommendations for 4G/5G, Wi-Fi 5/6/6E/7, and FTTH |
| Diagnostic Fault Runbooks | [`reference/diagnostic_runbooks/`](reference/diagnostic_runbooks/INDEX.md) | 200 | Remediation guides for mid-test transport switches, captive portals, TLS failures, bufferbloat jitter spikes, and proxy compression |
| Telemetry & Math Benchmarks | [`reference/telemetry_benchmarks/`](reference/telemetry_benchmarks/INDEX.md) | 150 | Worked throughput test vectors, slow-start warm-up trims, outlier ping rejection cases, and cellular data budget matrices |
| Custom Server Deployment Recipes | [`reference/server_deployments/`](reference/server_deployments/INDEX.md) | 120 | NGINX, Caddy, Go, Node.js, and VPS tuning configs for `/ping`, `/download`, and `/upload` endpoints |
| Android Platform & Play Compliance Notes | [`reference/android_platform_notes/`](reference/android_platform_notes/INDEX.md) | 100 | API 26–36 compatibility notes for `ConnectivityManager`, optional Wi-Fi SSID permissions, `WorkManager`, `Room`, and Play Store compliance |
