# RUNBOOK 06 PLAY VITALS RAM SPIKE

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Play Console Vitals or Diagnostics Module 8 reports foreground PSS >90 MB, background PSS >45 MB, or rising LMKD kills on 4 GB devices.

## 2. Rapid Triage Checklist
1. Verify `PulseNetApplication.onTrimMemory` is registered once (no duplicate `MainActivity` hook) and triggers `MemoryAndStorageOptimizer`.
2. Audit recent bitmap additions—confirm `BitmapDownscaler` uses `RGB_565` and calls `recycle()` in `finally`.
3. Inspect `SpeedTestEngine.trimIdleConnections()` and ensure no Compose screen caches unbounded sample lists beyond `MAX_LIVE_SAMPLES = 240`.

## 3. Mitigation & Recovery Procedure
Run `PulseNetMemoryAndStorageOptimizationTest`, capture Perfetto heap profile, prune offending retention references, and validate background PSS <45 MB before hotfix rollout.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
