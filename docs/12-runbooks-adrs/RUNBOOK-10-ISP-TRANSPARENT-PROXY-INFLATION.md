# RUNBOOK 10 ISP TRANSPARENT PROXY INFLATION

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Measured download or upload speed exceeds physical Wi-Fi/cellular PHY link rate (e.g., 900 Mbps reported on a 100 Mbps link).

## 2. Rapid Triage Checklist
1. Verify `Cache-Control: no-store, no-cache`, `Accept-Encoding: identity`, and unique per-request query nonces are intact.
2. Confirm `RotatingPayloadPool` generates incompressible high-entropy bytes rather than zero-filled buffers.
3. Check response headers (`Via`, `X-Cache`, `Content-Encoding`) for transparent ISP caching or WAN optimization proxies.

## 3. Mitigation & Recovery Procedure
Enforce HTTPS-only endpoints (blocking cleartext HTTP proxies), rotate upload payload offsets with prime stepping, and flag anomalous speeds exceeding link-layer capacity.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
