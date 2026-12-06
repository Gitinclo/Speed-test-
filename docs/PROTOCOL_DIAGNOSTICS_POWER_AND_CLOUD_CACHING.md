# PulseNet Protocol Optimization, Burst Loss, Adaptive Power & Cloud Caching Guide

**Last Updated:** 2026-12-05  
**Scope:** PulseNet Android (`com.aistudio.pulsenet.kxwrmq`) + Node.js Cloud Control Plane (`cloud/control-plane/`)

---

## 1. End-to-End Architecture Summary

PulseNet's **Protocol, Burst Loss, Privacy & Runtime Suite (Module 7)** unites six networking, mobile runtime, and cloud efficiency layers into a deterministic, zero-extra-permission production pipeline:

1. **Cold Protocol Handshake & DNS/DoH Profiler (`ProtocolAndBurstDiagnosticsInspector`):**
   - Captures nanosecond-accurate `EventListener` timings (`dnsMs`, `tcpMs`, `tlsMs`, `ttfbMs`) on a fresh non-pooled HTTPS connection with `Accept-Encoding: identity`.
   - Compares system resolver lookup latency (`InetAddress.getAllByName`) against Cloudflare DNS-over-HTTPS (`https://cloudflare-dns.com/dns-query`).
   - Parses `Alt-Svc` response headers for HTTP/3 (`h3` / `h3-29`) advertisement alongside negotiated ALPN protocol (`HTTP/2` vs `HTTP/1.1`).
2. **12-Probe Burst Packet-Loss & Micro-Jitter Engine (`ProtocolBurstPrivacyEvaluator`):**
   - Executes an explicit 1-probe warm-up trim followed by 12 spaced `HEAD` probes (`35 ms` cadence, `Accept-Encoding: identity`, `Cache-Control: no-store`).
   - Computes exact packet-loss percentage, nearest-rank `p50` / `p95` / `p99` RTT percentiles, RFC 3550 mean inter-sample jitter, jitter-spike indicators (`rtt > max(p50 * 1.65, p50 + 15 ms)`), and a deterministic `0–100` stability score.
3. **Zero-Permission VPN, Private DNS & Redacted Proxy Posture (`ConnectivityMonitor` + `ProtocolBurstPrivacyEvaluator`):**
   - Reads `NetworkCapabilities.TRANSPORT_VPN`, `LinkProperties.isPrivateDnsActive` / `privateDnsServerName` (API 28+), and `LinkProperties.httpProxy` without requesting any additional dangerous permissions.
   - Strips embedded proxy credentials, query strings, and raw local octets before updating UI state or reports.
4. **Battery, Power Saver, Doze & Data Saver Guardrails (`DevicePowerRuntimeInspector`):**
   - Inspects `PowerManager` (`isPowerSaveMode`, `isDeviceIdleMode`), `BatteryManager` (level + charging state), and `ConnectivityManager.restrictBackgroundStatus`.
   - Shared directly by **Diagnostics** (live status strip) and **WorkManager** (`ScheduledSpeedWorker` and `NetworkMonitorWorker`), automatically deferring background network probes when Power Saver is on, Data Saver restricts background traffic, the device is in Doze while unplugged, or unplugged battery drops below `20%`.
5. **Cloud Control-Plane Bounded LRU ETag & Gzip Layer (`cloud/control-plane/lib/responseCache.mjs`):**
   - Adds a fixed-memory (`64` entries / `256 KiB` cap) LRU response cache for read-only public metadata endpoints (`GET /v1/diagnostics/edge-profile` and `GET /v1/security/crypto-posture`).
   - Supports strong SHA-256 `ETag` + `If-None-Match` (`304 Not Modified`), `Cache-Control: public, max-age=30, stale-while-revalidate=60`, `Vary: Accept-Encoding`, and conditional `gzip` compression (only when `Accept-Encoding` allows `gzip`, raw size `>= 256` bytes, and compressed output is smaller).
   - Adds private per-device `ETag` / `304 Not Modified` validation on plaintext `GET /v1/sync/telemetry` without cross-device cache sharing and never compressing encrypted AES-256-GCM envelopes.

---

## 2. Quantitative Benchmarks & Cost Impact Model

### 2.1 Protocol Overhead Comparison (Typical Mobile 4G/5G Link)

| Layer | Cold HTTP/1.1 + Cleartext DNS | HTTP/2 + Private DNS (DoT) | HTTP/3 (QUIC `h3`) Edge Target |
| --- | --- | --- | --- |
| DNS Resolution | 25–90 ms (ISP resolver variance) | 12–30 ms (cached DoT/DoH) | 12–30 ms (cached DoT/DoH) |
| Transport + TLS Setup | 1 RTT TCP + 1–2 RTT TLS | 1 RTT TCP + 1 RTT TLS 1.3 | 1 RTT combined QUIC+TLS (0-RTT resume) |
| Head-of-Line Blocking under 2% Loss | Severe across serial sockets | Single TCP stream stalls all streams | Per-stream QUIC recovery (no cross-stream stall) |
| PulseNet Verification Method | Measured via `EventListener` + burst sweep | Measured via `EventListener` + `LinkProperties` | Verified via `Alt-Svc` `h3` header inspection |

### 2.2 Cloud Control-Plane Caching & Compression Efficiency

For a Cloud Run (`asia-south1`, `1 vCPU`, `256–512 MiB` RAM) control-plane instance serving periodic mobile diagnostics polls:

| Route | Uncompressed JSON | Gzip Response | `304 Not Modified` Body | Cache Isolation Policy |
| --- | --- | --- | --- | --- |
| `GET /v1/diagnostics/edge-profile` | ~470 B | ~285 B (~39% smaller) | `0 B` (100% body saved) | Public LRU cache (`30s` TTL, `256 KiB` cap) |
| `GET /v1/security/crypto-posture` | ~760 B | ~420 B (~45% smaller) | `0 B` (100% body saved) | Public LRU cache (`30s` TTL, `256 KiB` cap) |
| `GET /v1/sync/telemetry` (plaintext) | Variable (up to 200 records) | Uncompressed (`identity`) | `0 B` when `If-None-Match` matches | `Cache-Control: private, no-cache` (per-device only) |
| `GET /v1/sync/telemetry` (AES-256-GCM) | Variable encrypted envelope | Never compressed | N/A (fresh nonce/IV per call) | `Cache-Control: no-store` (zero compression side channels) |

All live cache counters (`entries`, `currentBytes`, `hits`, `misses`, `hitRatio`, `notModified304Count`, `evictions`, `bytesSavedByGzip`, `bytesSavedBy304`) are exported in `GET /v1/runtime/footprint`.

---

## 3. Adaptive Background Guardrail Decision Matrix

| Device Signal | `ScheduledSpeedWorker` Action | `NetworkMonitorWorker` Action |
| --- | --- | --- |
| Android Power Saver (`isPowerSaveMode = true`) | Deferred (`Result.success`, logged) | Skips edge ping; logs passive state |
| Data Saver (`RESTRICT_BACKGROUND_STATUS_ENABLED`) | Deferred (`Result.success`, logged) | Skips edge ping; logs passive state |
| Battery `< 20%` and unplugged (`requireBatteryNotLow = true`) | Deferred (`Result.success`, logged) | Skips edge ping; logs passive state |
| Charging required & unplugged | Deferred (`Result.success`, logged) | Runs passive snapshot if battery OK |
| Device in Doze Idle & unplugged | Deferred (`Result.success`, logged) | Skips edge ping; logs passive state |
| All guardrails clear | Proceeds to metered/quota check & test | Runs lightweight 0-byte edge ping |

---

## 4. Security & Privacy Verification Checklist

- **Public-Endpoint Validation:** All probes in `ProtocolAndBurstDiagnosticsInspector` validate URLs with `CustomEndpointValidator.validatePublicHttpsBaseUrl` and pin DNS resolution with `SafePublicEndpointDns` + `SafePublicEndpointInterceptor`, blocking loopback, RFC 1918, CGNAT, link-local, and cloud metadata targets.
- **Zero Redirect Following:** Probes disable HTTP/HTTPS redirects (`followRedirects = false`, `followSslRedirects = false`) to prevent redirect-based bypasses.
- **Credential-Safe Proxy Reporting:** `ProtocolBurstPrivacyEvaluator.redactProxySummary` strips userinfo (`user:pass@`), paths, and masks IPv4 host suffixes (`a.b.x.x`) before UI display.
- **Compression Side-Channel Prevention:** Encrypted AEAD telemetry envelopes are never gzip-compressed on the control plane.

---

## 5. Verification Commands

```bash
# Android Kotlin debug + release compile & full JVM/Robolectric/Compose test suite
gradle :app:compileDebugKotlin :app:compileReleaseKotlin :app:testDebugUnitTest --console=plain

# Node.js control plane & spend kill-switch syntax + unit/integration test suite
node --check cloud/control-plane/server.mjs cloud/control-plane/lib/*.mjs cloud/spend-killswitch/index.mjs
node --test cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs
```
