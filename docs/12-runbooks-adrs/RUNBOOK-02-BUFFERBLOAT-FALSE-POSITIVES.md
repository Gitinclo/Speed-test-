# RUNBOOK 02 BUFFERBLOAT FALSE POSITIVES

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Healthy fiber/FQ-CoDel links unexpectedly receive `D` or `F` bufferbloat grades during speed tests.

## 2. Rapid Triage Checklist
1. Inspect idle RTT sample count and check whether a transient Wi-Fi background scan or power-save poll skewed baseline RTT.
2. Check `LatencyTracker` loaded-probe timeouts and verify `System.nanoTime()` deltas exclude coroutine thread-starvation delays.
3. Compare LAN gateway ping vs. WAN RTT in Diagnostics to rule out local Wi-Fi contention.

## 3. Mitigation & Recovery Procedure
Confirm `Dispatchers.IO` pool headroom during saturation, discard single-probe outliers >3× IQR, and re-run on 5 GHz/6 GHz Wi-Fi or wired Ethernet.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
