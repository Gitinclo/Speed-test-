# Android Networking Engine: OkHttp HTTP/2 & Cronet HTTP/3 Roadmap

> **Document ID:** `ST-06-06`  
> **Domain 06:** Client SDKs & Cross-Platform Engines  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Mobile iOS Network Framework](./MOBILE_IOS_NETWORK_FRAMEWORK.md) · [Next: Mobile Background Test Restrictions →](./MOBILE_BACKGROUND_TEST_RESTRICTIONS.md)

---

## 1. OkHttp HTTP/2 Production Configuration (`SpeedTestEngine.defaultOkHttpClient`)

Default OkHttp client settings (`maxRequestsPerHost = 5`, `retryOnConnectionFailure = true`) throttle multi-stream speed benchmarks and hide transient TCP drops. PulseNet explicitly configures a dedicated high-throughput `OkHttpClient` shared by `SpeedTestEngine` and `LatencyTracker`:

| Parameter | OkHttp Default | PulseNet Tuned Value | Engineering Rationale |
| --- | :---: | :---: | --- |
| `Dispatcher.maxRequests` | `64` | `64` | Accommodates up to 8 parallel bulk streams + concurrent loaded latency probes + metadata queries. |
| `Dispatcher.maxRequestsPerHost` | `5` | `16` | Eliminates client-side queueing when 6–8 parallel download/upload streams + concurrent `/ping` probes hit the same Anycast host. |
| `protocols` | `HTTP_2, HTTP_1_1` | `listOf(Protocol.HTTP_2, Protocol.HTTP_1_1)` | Multiplexes streams cleanly over HTTP/2 while degrading gracefully on legacy custom HTTP/1.1 servers. |
| `connectionPool` | `5 idle / 5m` | `ConnectionPool(16, 2, TimeUnit.MINUTES)` | Keeps warm TLS 1.3 sockets alive across Ping → Download → Upload phases without lingering indefinitely. |
| `pingInterval` | `0 (disabled)` | `15 seconds` | Sends HTTP/2 `PING` keepalive frames so carrier NAT tables do not silently tear down idle connections. |
| `connectTimeout` | `10 s` | `10 s` | Fails fast on unreachable custom servers. |
| `readTimeout` / `writeTimeout` | `10 s` | `25 s` | Tolerates momentary cellular fadeouts during long 12s thorough streams without false timeout aborts. |
| `retryOnConnectionFailure` | `true` | `false` | Prevents OkHttp from masking broken sockets or injecting silent reconnect delays into RTT/throughput math. |

---

## 2. Coroutine-Safe Blocking Call Cancellation

OkHttp's synchronous `call.execute()` gives direct access to `ResponseBody.source().read(ByteArray)` for zero-allocation streaming, but blocking calls ignore Kotlin coroutine cancellation unless explicitly bridged.

Both `SpeedTestEngine` and `LatencyTracker` wrap `call.execute()` in `executeCancellable`:

```kotlin
private suspend inline fun <T> executeCancellable(
    call: Call,
    crossinline block: (okhttp3.Response) -> T
): T = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { call.cancel() }
    try {
        call.execute().use { response ->
            val result = block(response)
            if (cont.isActive) cont.resumeWith(Result.success(result))
        }
    } catch (e: Throwable) {
        if (cont.isActive) cont.resumeWith(Result.failure(e))
    }
}
```

**Guarantees:**
- User taps **Abort**, a **mid-test transport switch** fires, or a **byte data cap** triggers → coroutine cancellation invokes `call.cancel()` → underlying socket closes immediately with zero leaked descriptors.
- `Response.use { ... }` ensures `ResponseBody` is always closed back to the connection pool.

---

## 3. Protocol Negotiation Observability

Every download and upload response records `response.protocol.toString()` (`"h2"` or `"http/1.1"`) into an `AtomicReference<String>`, surfacing negotiated protocol telemetry live in `TransferProgressUpdate.protocol` and `TransferOutcome.negotiatedProtocol`.

---

## 4. Cronet / HTTP/3 QUIC Migration Path

While OkHttp HTTP/2 is ideal for broad compatibility and small APK footprint, **HTTP/3 over QUIC** eliminates TCP head-of-line blocking on lossy 5G/Wi-Fi links and supports 0-RTT connection setup:

| Dimension | OkHttp HTTP/2 (Live) | Cronet HTTP/3 QUIC (Planned Option) |
| --- | --- | --- |
| **APK Size Impact** | Minimal (~400 KB) | Medium (Google Play Services Cronet provider avoids bundling ~8 MB native `.so`) |
| **Head-of-Line Blocking** | Per-TCP-connection HoL under packet loss | Independent QUIC streams eliminate cross-stream HoL |
| **Custom Server Compat** | Universal (NGINX, Caddy, Go, Node.js) | Requires UDP/443 QUIC + `Alt-Svc: h3` enabled on edge node |
| **Diagnostic Mode** | Production default | Opt-in protocol toggle (`HTTP/2` vs `HTTP/3`) for A/B transport diagnostics |

---

## 5. Related Specifications

- [Download Engine Spec](../02_throughput_engines/DOWNLOAD_ENGINE_SPEC.md)
- [Upload Engine Spec](../02_throughput_engines/UPLOAD_ENGINE_SPEC.md)
- [HTTP/2, HTTP/3 & QUIC Throughput](../02_throughput_engines/HTTP2_HTTP3_QUIC_THROUGHPUT.md)
- [Android Kotlin Coroutines Engine](../18_mobile_app_architecture/ANDROID_KOTLIN_COROUTINES_ENGINE.md)
