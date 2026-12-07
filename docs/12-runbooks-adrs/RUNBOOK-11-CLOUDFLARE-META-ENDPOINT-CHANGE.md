# RUNBOOK 11 CLOUDFLARE META ENDPOINT CHANGE

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Server metadata card displays empty ISP/ASN/colo fields or JSON parse failures in `SpeedTestEngine.kt`.

## 2. Rapid Triage Checklist
1. Inspect raw `/meta` response schema against `@Serializable data class CloudflareMetaDto`.
2. Verify `Json { ignoreUnknownKeys = true; isLenient = true }` is configured so additive upstream fields never break deserialization.
3. Check `BackendEndpoints.kt` fallback behavior when `/meta` returns HTTP 404/429.

## 3. Mitigation & Recovery Procedure
Keep all non-critical metadata fields nullable with safe defaults in `CloudflareMetaDto` and degrade gracefully without aborting speed measurements.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
