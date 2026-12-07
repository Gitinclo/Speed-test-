# RUNBOOK 15 DDOS FLOOD ON TEST NODES

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Abnormal spike in `/v1/sync/telemetry`, `/download`, or `/upload` requests from botnets threatening GCP INR budget or node availability.

## 2. Rapid Triage Checklist
1. Inspect `slabRingLimiter.mjs` 429 rate-limit counters and `/v1/runtime/footprint` memory metrics.
2. Verify `PULSENET_REQUIRE_REGISTERED_KEYS=true` is blocking unsigned requests at the edge.
3. Check GCP Billing budget Pub/Sub alerts and `cloud/spend-killswitch/` velocity thresholds.

## 3. Mitigation & Recovery Procedure
Tighten Cloud Armor / per-IP slab rate limits, revoke abused device keys in Firestore, keep Cloud Run `max-instances` bounded, and follow `docs/INCIDENT_RESPONSE_RUNBOOK.md`.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
