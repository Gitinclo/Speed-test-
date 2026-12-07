# RUNBOOK 01 THROUGHPUT UNDERREPORTING

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
Steady-state download or upload throughput reports >10% lower than `iperf3` or Cloudflare Speed Test on the same link.

## 2. Rapid Triage Checklist
1. Verify `HardwareTuningProfile` stream count (4/6/8) and I/O slice size (32/64/128 KB) in `SpeedTestModels.kt`.
2. Confirm warm-up window trimming (`WARMUP_QUICK_MS` / `WARMUP_THOROUGH_MS`) is excluding TCP slow-start samples.
3. Check if `ConnectivityMonitor` detected an active VPN tunnel, metered cap, or thermal throttling.
4. Compare 1-stream vs. multi-stream download ratios to isolate ISP per-flow shaping vs. client CPU bottleneck.

## 3. Mitigation & Recovery Procedure
Switch to Balanced Auto or Flagship profile, verify `Accept-Encoding: identity` & `Cache-Control: no-store`, and benchmark against a controlled `tc netem` reference node.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
