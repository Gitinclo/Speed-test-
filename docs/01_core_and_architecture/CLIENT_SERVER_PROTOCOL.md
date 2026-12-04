# Client-Server Protocol Specification

> **Document ID:** `ST-01-06`  
> **Domain 01:** Core & System Architecture  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Measurement Pipeline](./MEASUREMENT_PIPELINE.md) · [Next: Test Execution State Machine →](./TEST_EXECUTION_STATE_MACHINE.md)

---

## 1. Protocol Overview

The **Speed-test- / PulseNet** HTTP/2 measurement protocol is deliberately minimal, stateless, and middlebox-resistant so both global Anycast CDNs (such as Cloudflare Edge) and lightweight self-hosted servers (Go, Rust, NGINX, Caddy, Node.js) can saturate multi-gigabit connections with negligible server-side CPU or disk I/O.

### Core Transport Requirements
- **Primary Transport:** HTTPS over TLS 1.3 / TLS 1.2 with ALPN negotiation preferring `h2` (HTTP/2) and falling back cleanly to `http/1.1` (future HTTP/3 QUIC upgrade via Cronet / native QUIC).
- **Zero Server-Side Disk I/O:** Download endpoints stream from pre-allocated in-memory buffers; upload endpoints drain incoming request bodies directly to a bit-bucket sink (`io.Discard` / `/dev/null` equivalent).
- **Zero Compression / Zero Caching:** Both client requests and server responses MUST forbid transparent proxy caching and HTTP content encoding.

---

## 2. Mandatory HTTP Headers & Cache-Buster Contract

Every measurement request issued by PulseNet (`SpeedTestEngine.noStoreGet`, `measureUpload`, and `LatencyTracker.executeHttpZeroByteProbe`) includes:

| Header / Query Parameter | Required Value | Purpose |
| --- | --- | --- |
| Query `cb` | 12-character hex UUID slice (`?cb=<hex>` or `&cb=<hex>`) | Defeats CDN edge caches, carrier transparent proxies, and OS HTTP caches. |
| Query `region` *(optional)* | `us-east`, `us-west`, `eu-west`, `ap-south`, `ap-east` | Appended whenever `ServerRegion != AUTO` to hint regional server selection. |
| `Cache-Control` | `no-store, no-cache, must-revalidate` | Instructs intermediaries never to store or serve cached payload copies. |
| `Pragma` | `no-cache` | Legacy HTTP/1.0 proxy cache-bypass compatibility. |
| `Accept-Encoding` | `identity` | Prevents gzip/brotli/zstd compression that would artificially inflate measured Mbps. |

### Recommended Server Response Headers
```http
Cache-Control: no-store, no-cache, must-revalidate, max-age=0
Pragma: no-cache
Content-Encoding: identity
Timing-Allow-Origin: *
Access-Control-Allow-Origin: *
```

---

## 3. Canonical Endpoint Contracts

PulseNet resolves two fully supported backend modes via `BackendEndpoints.resolve(settings)`:

### 3.1 Default Cloudflare Anycast Mode (`BackendMode.CLOUDFLARE`)

| Operation | Method | Endpoint Template | Notes |
| --- | :---: | --- | --- |
| **Edge Metadata** | `GET` | `https://speed.cloudflare.com/meta?cb=<nonce>` | Returns JSON with `clientIp`, `httpProtocol`, `asn`, `asOrganization`, `colo`, `country`, `city`. |
| **Idle & Loaded Ping** | `GET` | `https://speed.cloudflare.com/__down?bytes=0[&region=<r>]&cb=<nonce>` | Zero-byte payload reusing the primed TLS/HTTP2 socket. |
| **Bulk Download** | `GET` | `https://speed.cloudflare.com/__down?bytes=25000000[&region=<r>]&cb=<nonce>` | Streams 25 MB per request; workers loop until test duration or byte cap expires. |
| **Bulk Upload** | `POST` | `https://speed.cloudflare.com/__up[?region=<r>]&cb=<nonce>` | Accepts streaming `application/octet-stream` chunks of random bytes up to 8 MiB per POST. |

### 3.2 Self-Hosted / Custom ISP Server Mode (`BackendMode.CUSTOM`)

When a user configures a custom base URL (validated by `SpeedMath.isValidHttpUrl` allowing `http://` or `https://` with non-blank host and trailing slash normalized):

| Operation | Method | Path | Required Status | Expected Behavior |
| --- | :---: | --- | :---: | --- |
| **Reachability / Ping** | `GET` | `<base>/ping[?region=<r>]&cb=<nonce>` | `200` or `204` | Immediate empty response; used by `verifyCustomServer`, `LatencyTracker`, and `NetworkMonitorWorker`. |
| **Download Stream** | `GET` | `<base>/download[?region=<r>]&cb=<nonce>` | `200` | Streams uncompressible random/pseudo-random binary payload (`>= 25 MB` or chunked stream) with `Content-Type: application/octet-stream`. |
| **Upload Drain** | `POST` | `<base>/upload[?region=<r>]&cb=<nonce>` | `200` or `204` | Reads and discards the entire HTTP request body into memory-only sink and returns empty `200`/`204`. |
| **Edge Metadata** | `GET` | Fallback to `/meta` or local host label | `200` | Optional; if unreachable, PulseNet falls back to extracted host label without failing the test. |

---

## 4. Metadata DTO Contract (`/meta`)

```json
{
  "clientIp": "203.0.113.42",
  "httpProtocol": "HTTP/2",
  "asn": 13335,
  "asOrganization": "Example Fiber Telecom",
  "colo": "SIN",
  "country": "SG",
  "city": "Singapore"
}
```

Mapped directly in PulseNet via Moshi (`CloudflareMetaDto`) into `EdgeMetadata`. All fields are nullable with resilient defaults (`"Public Network"` or custom server hostname) so an unreachable metadata service never blocks speed benchmarking.

---

## 5. Wire-Level Sequence Diagram

```text
Client (PulseNet / Web / CLI)                         Edge Measurement Server
─────────────────────────────                         ───────────────────────
  │                                                             │
  ├── GET /meta?cb=a1b2c3d4e5f6 ───────────────────────────────▶│
  │◀── 200 OK { clientIp, asn, asOrganization, colo } ──────────┤
  │                                                             │
  ├── [Warm-Up] GET /ping?cb=... (uncounted, primes TLS/H2) ───▶│
  │◀── 200/204 (0 bytes) ───────────────────────────────────────┤
  │                                                             │
  ├── [Loop 10..20x, 50ms gap] GET /ping?cb=... ───────────────▶│
  │◀── 200/204 (monotonic System.nanoTime RTT) ─────────────────┤
  │                                                             │
  ├── [N=1..8 Parallel H2 Streams] GET /download?cb=... ───────▶│
  │◀══ Continuous 32 KiB socket reads (discarded) ══════════════┤
  │   ├── [Concurrent every 450ms] GET /ping?cb=... ───────────▶│
  │   │◀── 200/204 (Loaded Download RTT -> RollingWindow) ──────┤
  │                                                             │
  ├── [N=1..8 Parallel H2 Streams] POST /upload?cb=... ────────▶│
  │═══ Continuous 256 KiB random buffer writes (8 MiB chunks) ═▶│
  │   ├── [Concurrent every 450ms] GET /ping?cb=... ───────────▶│
  │   │◀── 200/204 (Loaded Upload RTT -> RollingWindow) ────────┤
  │◀── 200/204 (Upload drain acknowledged) ─────────────────────┤
```

---

## 6. Error Handling & Protocol Safeguards

- **Non-2xx Responses:** Any download/upload stream receiving non-2xx throws `IOException("Download HTTP <code>")` or `IOException("Upload HTTP <code>")`.
- **Zero-Byte Guard:** If an entire transfer phase finishes with `totalBytes == 0L`, the engine throws `IOException` rather than silently reporting `0.0 Mbps` as a valid speed test.
- **No Silent Retries (`retryOnConnectionFailure(false)`):** OkHttp automatic connection retries are explicitly disabled so TCP reconnect delays are never hidden inside RTT or throughput windows.
- **TCP Fallback Probes:** When HTTP probing is unsuitable (e.g., diagnostics targeting non-HTTP ports), `LatencyTracker` supports `ProbeStrategy.TCP_HANDSHAKE` measuring raw `Socket.connect()` SYN/SYN-ACK latency with `tcpNoDelay = true`.

---

## 7. Related Specifications

- [Download Engine Spec](../02_throughput_engines/DOWNLOAD_ENGINE_SPEC.md)
- [Upload Engine Spec](../02_throughput_engines/UPLOAD_ENGINE_SPEC.md)
- [Idle Latency Measurement](../03_latency_jitter_packet_loss/IDLE_LATENCY_MEASUREMENT.md)
- [Binary Header Layout](../11_protocol_wire_specs/BINARY_HEADER_LAYOUT.md)
- [Linux Kernel Sysctl Network Tuning](../19_server_infrastructure_and_linux/LINUX_KERNEL_SYSCTL_NETWORK_TUNING.md)
