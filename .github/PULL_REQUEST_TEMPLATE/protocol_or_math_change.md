## Summary of Protocol or Measurement Math Change
Describe what changed in the throughput engine, latency/bufferbloat tracker, transport client, or custom endpoint validator and **why**.

## Measurement Physics & Accuracy Checklist
- [ ] Throughput strictly uses decimal megabits (`1 Mbps = 1,000,000 bits/sec`); `MB/s = Mbps / 8.0`; `Gbps = Mbps / 1000.0`.
- [ ] Elapsed durations and RTT samples use monotonic `System.nanoTime()` exclusively (zero `System.currentTimeMillis()` timing deltas).
- [ ] Download/upload requests preserve `Cache-Control: no-store, no-cache`, `Accept-Encoding: identity`, and unique cache-buster parameters.
- [ ] TCP slow-start warm-up trimming (`WARMUP_QUICK_MS` / `WARMUP_THOROUGH_MS`) and 10 Hz (`100 ms`) bounded sampling (`MAX_LIVE_SAMPLES = 240`) remain intact.
- [ ] Single-stream download remains isolated on its dedicated `ConnectionPool(1, 30s)` client.

## Security & SSRF Guardrails
- [ ] Custom server endpoints pass `CustomEndpointValidator`, `SafePublicEndpointDns`, `SafePublicEndpointInterceptor`, and `followSslRedirects(false)`.
- [ ] Raw diagnostic sockets filter resolved IPs with `CustomEndpointValidator.checkAddressRestriction(addr) == null`.
- [ ] Zero `!!` force-unwraps introduced in `app/src/main/java`.
- [ ] Privacy redaction (`PiiRedactor`, `redactSensitiveExports = true` default) remains enforced.

## Verification Commands Run
- [ ] `gradle :app:testDebugUnitTest --console=plain`
- [ ] `gradle :app:compileDebugKotlin :app:compileReleaseKotlin :app:minifyReleaseWithR8 --console=plain`
- [ ] `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
