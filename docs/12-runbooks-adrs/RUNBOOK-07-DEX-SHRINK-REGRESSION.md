# RUNBOOK 07 DEX SHRINK REGRESSION

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
CI `r8_dex_and_apk_size_gate.yml` fails because release `classes.dex` exceeds the `7.5 MB` warning / `10.0 MB` hard Play Vitals ceiling (baseline: `7.0 MB`).

## 2. Rapid Triage Checklist
1. Diff `app/build.gradle.kts` and `gradle/libs.versions.toml` for newly added reflection libraries (e.g. `kotlin-reflect`, Moshi, Gson, LeakCanary).
2. Audit `app/proguard-rules.pro` for overly broad `-keep class ** { *; }` rules.
3. Confirm `android.enableR8.fullMode=true` and `android.r8.optimizedResourceShrinking=true` remain set in `gradle.properties`.

## 3. Mitigation & Recovery Procedure
Remove or comment out unused dependencies, narrow keep rules to exact entry points (like `ProxyBillingActivity`), and re-verify with `gradle :app:minifyReleaseWithR8`.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
