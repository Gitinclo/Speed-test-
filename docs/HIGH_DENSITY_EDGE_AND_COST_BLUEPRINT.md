# PulseNet High-Density Networking & India Cloud vs. Bare-Metal Cost Blueprint

> **Last Updated:** `04/12/2026` (Engineering Extension: `2026-12-05`)  
> **Scope:** Applying single-core ultra-low-footprint networking (*"16 Million Web Servers on Just ONE CPU Core"*: IPv6 AnyIP, compact slab state, and `smoltcp` + `AF_XDP` kernel bypass) alongside PulseNet's Google Cloud India (`asia-south1`, Mumbai) Cloud Run control plane and Cloudflare Edge split-plane architecture.

---

## 1. Executive Summary

PulseNet's **split-plane architecture** deliberately separates two radically different network workloads:

| Plane | Workload Profile | Current Production Default | Optional High-Scale Extension |
| --- | --- | --- | --- |
| **Control Plane** | Compact signed JSON (~2–8 KB/req): telemetry sync, device registration, Play RTDN webhooks, billing verification | **GCP Cloud Run (`asia-south1`, Mumbai)** running zero-dependency Node.js 20 with typed-array ring slabs (`cloud/control-plane/`) | Remains on Cloud Run + Firestore (horizontal autoscaling, zero OS patching) |
| **Data / Payload Plane** | Multi-gigabit speed-test download/upload bursts (50–500 MB per test) | **Cloudflare Global Edge** (`$0` origin egress for PulseNet) | **Bare-Metal Rust Edge PoPs (`cloud/edge-rust/`)** using 16-byte `ConnSlot` slabs, IPv6 AnyIP, and `smoltcp` + `AF_XDP` kernel bypass |

**Core Conclusion:** Never serve raw speed-test payload bytes from GCP Cloud Run or Compute Engine in India (`₹8–₹11/GB` internet egress immediately breaches the **RBI ₹15,000/month recurring e-mandate cap** at ~1.3 TB/month). Keep the **Slab-Optimized Cloud Run Control Plane + Cloudflare Edge** up to ~100K–250K DAU, and introduce **dedicated bare-metal Rust `IPv6 AnyIP` + `AF_XDP` PoPs** only when self-hosted multi-gigabit telemetry or custom ISP peering becomes strategically required.

---

## 2. Single-Core Memory & Port Math (Kernel vs. Userspace)

The four stacks modeled interactively inside PulseNet Android's **Diagnostics → Kernel vs. Userspace Socket Lab** (`SocketEfficiencyCalculator`) follow exact per-connection memory envelopes:

| Architecture | Bytes / Connection | Per-Guest State | RAM for 1M Conns | RAM for 16M Conns | Fits in 10 GB? | IPv4 65,535 Port Ceiling Strategy |
| --- | :---: | :---: | :---: | :---: | :---: | --- |
| **Linux Process-per-Conn** | `4,194,304 B` (4 MB) | `4 MB` | `3.81 TB` | `61.0 TB` | No | Fails RAM long before port ceiling |
| **Linux Kernel `epoll` Socket** | `8,192 B` (8 KB) | `8 KB` | `7.63 GB` | `122.1 GB` | 1M yes / 16M no | Requires ≥245 IPv4 IPs or IPv6 AnyIP `/64` |
| **PulseNet Node.js Slab (`cloud/control-plane/`)** | `1,280 B` (~1.25 KB) | `16 B` ring meta | `1.19 GB` | `19.1 GB` | 1M yes / 16M no | Cloud Run L7 load balancer terminates edge |
| **Rust `smoltcp` + `AF_XDP` (`cloud/edge-rust/`)** | `620 B` | `16 B` `ConnSlot` | `591 MB` | `9.24 GB` | **Yes (both)** | Single locally routed IPv6 AnyIP `/64` (`ip -6 route replace local ... dev lo`) |

### What Was Applied Directly to PulseNet's Node.js Control Plane
1. **Zero-GC Typed-Array Ring Slabs (`cloud/control-plane/lib/slabRingLimiter.mjs`):** Replaced per-request `Array.filter()` heap churn in `SlidingWindowRateLimiter` with flat `Uint32Array`/`Float64Array` metadata (16 bytes/slot) and pooled `Float64Array` circular rings with O(1) pointer advancement and LRU eviction.
2. **Socket & Keep-Alive Discipline (`cloud/control-plane/server.mjs`):** Tuned `keepAliveTimeout` (`15s`), `headersTimeout` (`10s`), `requestTimeout` (`30s`), `maxRequestsPerSocket` (`1,000`), `maxConnections` (`2,048`), `socket.setNoDelay(true)`, and pre-allocated static UTF-8 error `Buffer`s.
3. **Runtime Observability (`GET /v1/runtime/footprint`):** Exposes non-PII live `rssBytes`, `heapUsedBytes`, `activeConnections`, `httpTuning`, and `rateLimiter` slab stats for Cloud Run right-sizing.

---

## 3. India Monthly Cost & Scaling Comparison (INR `₹` incl. 18% GST)

Assumptions: `1 USD = ₹85`, 18% Indian GST (`9% CGST + 9% SGST` intra-state or `18% IGST` inter-state; B2B GST-registered entities claim 18% ITC), average `120 MB` data per speed test, `1.5` tests per DAU per day.

| Scale Tier | Monthly Payload Egress | Naive GCP-Only Egress (Anti-Pattern) | **PulseNet Current: Cloud Run (`asia-south1`) + Cloudflare Edge** | **Hybrid: Cloud Run Control Plane + Bare-Metal Rust Edge PoP (Mumbai/Chennai)** |
| --- | :---: | :---: | :---: | :---: |
| **Launch (`10K DAU`)** | `~54 TB / mo` | `₹5,40,000+` *(breaks RBI ₹15K cap on Day 1)* | **`₹0 – ₹1,800 / mo`** *(Cloud Run free tier + compact Firestore sync; well under ₹15,000 e-mandate)* | `₹12,000 – ₹18,000 / mo` *(over-provisioned for launch)* |
| **Growth (`100K DAU`)** | `~540 TB / mo` | `₹54,00,000+` *(economically impossible)* | **`₹4,500 – ₹11,500 / mo`** *(slab-optimized Node Cloud Run + Firestore + Cloudflare Edge)* | `₹22,000 – ₹35,000 / mo` *(1–2 × 10 Gbps unmetered India bare-metal nodes + Cloud Run control plane)* |
| **High Scale (`1M DAU`)** | `~5.4 PB / mo` | `₹5.4 Crore+` | Custom Cloudflare Enterprise / ISP peering required | **`₹95,000 – ₹1,65,000 / mo`** *(4–6 × 25G/40G Rust `AF_XDP` + IPv6 AnyIP bare-metal PoPs with NIXI/ExtremeIX peering + Cloud Run control plane)* |

---

## 4. Break-Even & Migration Decision Triggers

Stay on **GCP `asia-south1` Cloud Run (Slab-Optimized Node.js) + Cloudflare Edge** until one of these concrete operational triggers occurs:

1. **Custom ISP Peering / SLA Verification:** Enterprise or Indian telecom partners require dedicated single-hop Mumbai/Delhi/Chennai/Bengaluru speed-test PoPs with deterministic server-side NIC timestamps.
2. **Sustained Control-Plane Concurrency > 10,000 RPS:** Even with slab rate limiting, if single-region Cloud Run CPU billing exceeds `₹25,000/month`, move hot stateless endpoints to regional compute while keeping Firestore + Play RTDN isolated.
3. **Self-Hosted Multi-Gigabit (10–100 Gbps) Payloads:** Deploy `cloud/edge-rust/` on dedicated Linux bare-metal nodes using `cloud/edge-rust/scripts/setup-ipv6-anyip-afxdp.sh` (`ip -6 route replace local <prefix>/64 dev lo`, single-queue `ethtool`, and `smoltcp` + `AF_XDP`), while keeping `cloud/spend-killswitch/` protecting GCP billing budgets.
