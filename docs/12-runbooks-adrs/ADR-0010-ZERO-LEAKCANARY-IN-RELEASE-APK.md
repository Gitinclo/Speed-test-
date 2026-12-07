# ADR 0010 ZERO LEAKCANARY IN RELEASE APK

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
Bundling LeakCanary or heavy heap-dumping instrumentation bloats APK/DEX size, elevates memory usage on 4 GB test devices, and risks accidental release inclusion.

## 2. Decision
Exclude LeakCanary completely from all build variants and enforce memory/storage cleanliness through deterministic automated JVM/Robolectric tests (`PulseNetMemoryAndStorageOptimizationTest`), `StrictMode` hygiene, `ComponentCallbacks2` trim hooks, and narrowed R8 rules.

## 3. Consequences & Trade-Offs
- **Positive:** Zero diagnostic SDK bloat in debug or release APKs and deterministic CI gating on every PR.
- **Trade-off:** Deep native heap leak hunts on physical hardware rely on Android Studio Profiler and Perfetto rather than in-app LeakCanary notifications.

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
