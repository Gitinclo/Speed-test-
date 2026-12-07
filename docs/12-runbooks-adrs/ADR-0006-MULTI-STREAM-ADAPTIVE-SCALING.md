# ADR 0006 MULTI STREAM ADAPTIVE SCALING

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
A single TCP connection rarely saturates high-BDP gigabit fiber or 5G links due to TCP slow-start, per-flow ISP shaping, and kernel RWIN limits, whereas excessive streams on low-end devices cause CPU/GC contention.

## 2. Decision
Use adaptive multi-stream HTTP/2 + HTTP/1.1 scaling governed by `HardwareTuningProfile` (4 streams / 32 KB Eco, 6 streams / 64 KB Balanced Auto, 8 streams / 128 KB Flagship) paired with a separate isolated 1-stream truth check.

## 3. Consequences & Trade-Offs
- **Positive:** Accurately saturates 10 Mbps–1 Gbps+ links while revealing single-flow ISP throttling via the 1-stream vs. multi-stream ratio.
- **Trade-off:** Requires strict atomic byte aggregation and warm-up window trimming across concurrent coroutines.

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
