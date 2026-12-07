# RUNBOOK 09 5G TELEPHONY PERMISSION CRASH

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
`SecurityException` crashes on Android 12–16 devices when querying 5G NR SA/NSA radio state or Wi-Fi SSID without runtime permission.

## 2. Rapid Triage Checklist
1. Audit `ConnectivityMonitor.kt` for unguarded `TelephonyManager` / `WifiManager` calls.
2. Confirm graceful fallback when `READ_PHONE_STATE` or `ACCESS_FINE_LOCATION` is denied or revoked mid-session.
3. Verify `AndroidManifest.xml` declares least-privilege permissions only.

## 3. Mitigation & Recovery Procedure
Wrap privileged radio queries in explicit `ContextCompat.checkSelfPermission` + `SecurityException` guards returning safe `null`/unknown telemetry fields.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
