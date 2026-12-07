# ADR 0007 BUFFERBLOAT LOADED PING METHOD

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
Idle ping alone misses severe router/ISP queue bloat that degrades VoIP, video calls, and competitive gaming whenever downloads or uploads saturate the link.

## 2. Decision
Measure baseline idle RTT first, then run concurrent lightweight HTTP probes on a dedicated rolling window during both active download and active upload phases, grading `max(downloadDeltaMs, uploadDeltaMs)` from `A+` to `F`.

## 3. Consequences & Trade-Offs
- **Positive:** Captures realistic uplink and downlink bufferbloat without requiring privileged raw ICMP sockets on Android.
- **Trade-off:** Loaded probes consume a tiny fraction (<0.1%) of link bandwidth and require monotonic `System.nanoTime()` filtering to ignore OS scheduling pauses.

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
