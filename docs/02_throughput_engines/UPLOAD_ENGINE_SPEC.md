# Upload Engine Specification

> **Document ID:** `ST-02-02`  
> **Domain 02:** Throughput & Bandwidth Engines  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Download Engine Spec](./DOWNLOAD_ENGINE_SPEC.md) · [Next: Bidirectional Simultaneous Test →](./BIDIRECTIONAL_SIMULTANEOUS_TEST.md)

---

## 1. Engineering Objective

Upload speed measurement presents two hazards that rarely affect downloads:
1. **Silent Proxy/Modem Compression:** Uploading repeated zero bytes (`0x00`) or ASCII patterns lets transparent VPNs, LTE/5G PDCP compression layers, or middleboxes compress the stream 50×–100×, producing wildly inflated fake Mbps numbers.
2. **Client Buffer Bloat / Premature Byte Counting:** Counting bytes when written to an oversized in-memory request buffer (rather than flushed into the transport sink) reports local RAM copy speed instead of real WAN uplink throughput.

The **Speed-test- / PulseNet Upload Engine** eliminates both pitfalls via shared high-entropy random payload buffers, incremental streaming `RequestBody` accounting, and strict byte-cap clamping.

---

## 2. PulseNet Streaming Architecture (`SpeedTestEngine.measureUpload`)

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                    Shared High-Entropy Payload Pool                     │
│       val randomBuffer = ByteArray(256 * 1024).also { Random.nextBytes }│
│       (Allocated ONCE per upload test — ~0.25 MB total RAM footprint)   │
└───────────────────────────────┬─────────────────────────────────────────┘
                                │ Read-only slice writes (zero per-chunk alloc)
          ┌─────────────────────┼─────────────────────┐
          ▼                     ▼                     ▼
┌───────────────────┐ ┌───────────────────┐ ┌───────────────────┐
│ Worker 1 (HTTP/2) │ │ Worker 2 (HTTP/2) │ │ Worker N (1..8)   │
│ Uncompressible    │ │ Uncompressible    │ │ Uncompressible    │
│ UploadBody        │ │ UploadBody        │ │ UploadBody        │
│ • 8 MiB chunk cap │ │ • 8 MiB chunk cap │ │ • 8 MiB chunk cap │
│ • Checks isActive │ │ • Checks isActive │ │ • Checks isActive │
│ • AtomicLong += n │ │ • AtomicLong += n │ │ • AtomicLong += n │
└─────────┬─────────┘ └─────────┬─────────┘ └─────────┬─────────┘
          └─────────────────────┼─────────────────────┘
                                │ HTTPS POST /__up or /upload?cb=<nonce>
                                ▼
             ┌──────────────────────────────────────┐
             │ Edge Server Bit-Bucket POST Drain    │
             │ Reads body -> discards -> 200/204 OK │
             └──────────────────────────────────────┘
```

### 2.1 High-Entropy Anti-Compression Buffer
- At the start of `measureUpload()`, PulseNet generates a single **`256 KiB` (`262,144` bytes)** random buffer via `Random.nextBytes(it)`.
- Because the buffer has Shannon entropy ≈ `8.0 bits/byte`, LZ4/Deflate/Brotli/Zstd compressors cannot achieve meaningful compression ratios (`~1.00x`).
- Sharing one immutable `256 KiB` buffer across all `1..8` parallel upload workers keeps heap allocation constant regardless of concurrency level or test duration.

### 2.2 Streaming `UncompressibleUploadBody` & Chunk Sizing
- Each HTTP/2 `POST` request sends an `UncompressibleUploadBody` with logical `totalPayloadBytes`:
  - **Uncapped:** `8 MiB` (`8 * 1024 * 1024` bytes) per POST request — large enough to amortize HTTP framing overhead while keeping individual POST completions responsive.
  - **With Active Data Cap (`effectiveCap`):** Dynamically clamped to `remainingCap.coerceIn(64 KiB, 8 MiB)` so the final POST never overshoots a user's cellular budget by multiple megabytes.
- Inside `writeTo(sink: BufferedSink)`:
  - Writes slices of `randomBuffer` sequentially, checking `isActive()` before every slice so cancellation or timer expiration aborts mid-POST immediately.
  - Increments the shared `totalBytes: AtomicLong` as bytes are pushed to OkHttp's sink.

---

## 3. Concurrent Uplink Bufferbloat Measurement

Asymmetric residential broadband (e.g., 500 Mbps down / 20 Mbps up DOCSIS or 4G/5G) almost always exhibits its worst **Bufferbloat** during **upload** saturation, where small uplink router queues swell to 200–1,000+ ms.

- `measureUpload()` launches `launchLoadedLatencyProbe()` concurrently with the upload workers (`350 ms` start delay, `450 ms` probe interval) feeding `RollingLatencyWindow(16)`.
- The median loaded upload RTT is returned as `TransferOutcome.loadedLatencyMs`, persisted into `speed_test_records.loadedUploadPingMs`, and evaluated alongside `loadedDownloadPingMs` in `SpeedMath.computeBufferbloatGrade()`.

---

## 4. Cross-Platform Upload Considerations (`Gitinclo/Speed-test-`)

| Platform | Transport Mechanism | Key Constraint |
| --- | --- | --- |
| **Android (PulseNet)** | OkHttp HTTP/2 streaming `RequestBody` (`UncompressibleUploadBody`) | Zero-copy slice writes; `retryOnConnectionFailure(false)` prevents silent double-counts. |
| **iOS (`URLSession`)** | `URLSessionUploadTask` with `InputStream` / `NWConnection` | Avoids buffering full multi-MB `Data` payloads in memory. |
| **Web Browser** | `XMLHttpRequest.upload.onprogress` or `fetch` + `ReadableStream` (HTTP/2 duplex) / WebSocket binary chunks | Many browsers lack full-duplex `fetch` streaming over HTTP/1.1; fall back to sized `ArrayBuffer` XHR chunks (`256 KiB`–`4 MiB`) inside Web Workers. |
| **CLI / Go / Rust** | `io.Reader` infinite random-ring stream over HTTP/2 or QUIC | Saturates 1–10 Gbps uplinks with `< 5%` CPU overhead. |

---

## 5. Headers, Guards & Steady-State Scoring

- **Mandatory Request Headers:**
  - `Cache-Control: no-store, no-cache, must-revalidate`
  - `Pragma: no-cache`
  - `Accept-Encoding: identity`
  - Unique `cb=<12-hex-chars>` query parameter on every POST request.
- **Steady-State Scoring:** Identical to Download (`1,500 ms` warm-up discard, `600 ms` live sliding window at `10 Hz`, `10%`-trimmed mean across post-warm-up samples with cumulative delta fallback).
- **Zero-Byte Guard:** If `totalBytes.get() == 0L`, throws `IOException("Upload endpoint accepted 0 bytes")`.

---

## 6. Related Specifications

- [Download Engine Spec](./DOWNLOAD_ENGINE_SPEC.md)
- [Warm-Up & Slow-Start Trimming](./WARMUP_AND_SLOW_START_TRIMMING.md)
- [Loaded Latency & Bufferbloat](../03_latency_jitter_packet_loss/LOADED_LATENCY_AND_BUFFERBLOAT.md)
- [Payload Randomization & Anti-Compression](../08_security_anti_cheat_and_abuse/PAYLOAD_RANDOMIZATION_ANTI_COMPRESSION.md)
