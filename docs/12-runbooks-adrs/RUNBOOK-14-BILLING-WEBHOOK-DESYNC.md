# RUNBOOK 14 BILLING WEBHOOK DESYNC

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Users who renewed or refunded a recurring Play subscription see stale entitlements or rejected `/v1/billing/verify` responses.

## 2. Rapid Triage Checklist
1. Verify Cloud Run `POST /v1/billing/rtdn` logs for OIDC `RS256` JWT validation errors, wrong `PLAY_RTDN_OIDC_AUDIENCE`, or `packageName` mismatches.
2. Check Firestore `pulsenet_cp` collections for deduplicated `messageId` entries and verify `PULSENET_BILLING_SIGNING_SECRET` matches.
3. Confirm Android `CloudControlPlaneClient` validates 64-hex `serverSignatureHex` and `SubscriptionRepository` processes transitions via `SubscriptionStateMachine`.

## 3. Mitigation & Recovery Procedure
Trigger Play Billing `restorePurchases()` on device, replay missed Play RTDN events via `/v1/billing/verify`, and confirm append-only `billing_audit_ledger` convergence.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
