# ADR 0002 Okhttp OVER CRONET DEFAULT

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
PulseNet needs predictable multi-stream HTTP/2 & HTTP/1.1 throughput saturation, deterministic isolated 1-stream connection pools (`ConnectionPool(1, 30s)`), custom SSRF DNS/redirect interceptors (`SafePublicEndpointDns`, `SafePublicEndpointInterceptor`), and compact APK/DEX size without bundling Chromium native libraries (~8–12 MB `.so` footprint).

## 2. Decision
Standardize on **OkHttp 4.10.0** as the default transport engine for all speed tests, diagnostics, and Cloud Control Plane sync, while preserving an optional future Cronet HTTP/3 adapter interface.

## 3. Consequences & Trade-Offs
- **Positive:** Keeps single release `classes.dex` at `7.0 MB` and avoids multi-ABI Chromium `.so` bloat that would violate Play 16 KB / ROM budgets.
- **Positive:** Full programmatic control over `followSslRedirects(false)`, per-stream buffers, and `evictAll()` memory trim hooks.
- **Trade-off:** Native HTTP/3 (QUIC) requires an optional dynamic-feature or Play Services Cronet provider rather than built-in OkHttp.

## 4. PulseNet Codebase Alignment
- `AGENTS.md`
- `AUDIT_REPORT.md`
- `docs/INCIDENT_RESPONSE_RUNBOOK.md`
- `docs/CLOUD_BILLING_INDIA_RUNBOOK.md`
- `app/build.gradle.kts`
- `app/proguard-rules.pro`

## 5. Verification & Compliance Gates
- Validate Android build, unit tests (121 tests), and release R8 shrinking:
  `gradle :app:compileDebugKotlin :app:compileReleaseKotlin :app:minifyReleaseWithR8 :app:testDebugUnitTest --console=plain`
- Confirm zero `!!` force-unwraps across `app/src/main/java`.
