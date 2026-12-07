# ADR 0004 CANVAS GAUGE OVER LOTTIE RASTER

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
Large raster PNG/JPEG drawables (such as the retired 524 KB empty-state JPEG) and JSON-heavy Lottie animations allocate large native bitmap buffers and inflate APK ROM footprint.

## 2. Decision
Render all speedometer gauges, real-time throughput sparklines, and empty-state radar graphics directly via **Jetpack Compose `Canvas`** vector drawing primitives.

## 3. Consequences & Trade-Offs
- **Positive:** Zero retained background bitmaps, crisp scaling across 90 Hz / 120 Hz high-DPI displays and foldables, and instant savings in APK ROM + native heap.
- **Trade-off:** Custom drawing math (piece-wise logarithmic arc scale, spring physics) must be maintained in Kotlin and validated with Compose UI tests.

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
