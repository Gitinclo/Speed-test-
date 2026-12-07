# ADR 0009 APPEND ONLY BILLING LEDGER

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
Subscription entitlement disputes, Play Billing RTDN race conditions, and refund revocations require verifiable, tamper-evident audit history on-device and in the control plane.

## 2. Decision
Persist every entitlement transition from the 9-state `SubscriptionStateMachine` into an append-only Room table (`billing_audit_ledger`, introduced in v5) with idempotency deduplication, monotonic clock checks, redacted token hashes, and recurring-only SKUs (Lifetime Pass permanently disallowed).

## 3. Consequences & Trade-Offs
- **Positive:** Complete forensic traceability for billing support and automated tamper/state-machine testing.
- **Trade-off:** Ledger records are never mutated in place; corrections append compensating transition rows.

## 4. PulseNet Codebase Alignment
- `AGENTS.md`
- `AUDIT_REPORT.md`
- `docs/INCIDENT_RESPONSE_RUNBOOK.md`
- `docs/CLOUD_BILLING_INDIA_RUNBOOK.md`
- `app/build.gradle.kts`
- `app/proguard-rules.pro`

## 5. Verification & Compliance Gates
- Validate Android build, unit tests (121 tests), and release R8 shrinking:
  `gradle :app:compileDebugKotlin :app:compileReleaseKotlin :app:minifyReleaseWithR8 :app:testDebugUnitTest --console=plain`
- Confirm zero `!!` force-unwraps across `app/src/main/java`.
