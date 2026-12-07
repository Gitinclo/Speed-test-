# RUNBOOK 05 TLS CERT EXPIRATION

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Android clients fail speed tests or cloud sync with `SSLHandshakeException` / `CertPathValidatorException`.

## 2. Rapid Triage Checklist
1. Inspect leaf & intermediate certificate chain (`openssl s_client -connect <host>:443 -servername <host>`).
2. Verify device wall-clock accuracy vs. TLS `notBefore`/`notAfter` validity window.
3. Confirm SPKI pin rotation window has not expired a backup pin.

## 3. Mitigation & Recovery Procedure
Trigger automated ACME/managed TLS renewal on Cloud Run / edge ingress immediately, validate chain with zero downtime, and confirm client recovery.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
