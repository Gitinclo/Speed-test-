# RUNBOOK 03 SERVER NODE SATURATION

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Multiple clients routed to the same test node report flat ceiling throughput and elevated HTTP 503 or loaded RTT spikes.

## 2. Rapid Triage Checklist
1. Query control plane `/healthz` and `/v1/runtime/footprint` (active slots, RSS MB, rate-limiter saturation).
2. Inspect node NIC utilization (`ethtool -S`), softIRQ CPU balance, and active `ConnSlot` count on Rust edge nodes.
3. Verify circuit-breaker health heartbeats and shedding thresholds.

## 3. Mitigation & Recovery Procedure
Mark the saturated PoP degraded in the server directory, shift clients to the next lowest-RTT healthy node, and scale Cloud Run max instances or edge PoP capacity.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
