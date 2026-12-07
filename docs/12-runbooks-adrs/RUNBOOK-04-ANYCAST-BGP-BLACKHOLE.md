# RUNBOOK 04 ANYCAST BGP BLACKHOLE

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Regional users experience TCP SYN timeouts or sudden 80–200 ms RTT jumps indicating suboptimal Anycast tromboning or blackholed prefixes.

## 2. Rapid Triage Checklist
1. Run multi-region latency probes in Diagnostics and compare ASN peering paths.
2. Check BGP route announcements, RPKI ROA validity, and Cloudflare/edge PoP status pages.
3. Test unicast fallback node reachability on both IPv4 and IPv6.

## 3. Mitigation & Recovery Procedure
Withdraw unhealthy Anycast BGP advertisement or temporarily pin affected regional clients to nearest unicast PoP via server-list delta sync.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
