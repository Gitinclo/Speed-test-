# RUNBOOK 13 PDF EXPORT OUT OF SPACE

| Field | Value |
| --- | --- |
| **Document Type** | SRE Operational Runbook |
| **Status** | Active |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Escalation Reference** | [INCIDENT_RESPONSE_RUNBOOK.md](../INCIDENT_RESPONSE_RUNBOOK.md) |

## 1. Symptoms & Detection Signals
ISP SLA PDF or PNG share card export fails with `IOException: ENOSPC` on low-storage devices.

## 2. Rapid Triage Checklist
1. Inspect `cacheDir/shared_reports` file count and total bytes against the `8 MB / 15 file` LRU ceiling.
2. Verify `MemoryAndStorageOptimizer.pruneShareCache()` runs before creating new export artifacts.
3. Confirm `IspEvidencePdfExporter` closes `PdfDocument` and deletes partial temp files in `finally` on failure.

## 3. Mitigation & Recovery Procedure
Prune stale exports automatically before write, surface a clear `NetworkDiagnosticError` / storage recovery message in UI, and never leave orphaned `.tmp`/`.pdf` files.

## 4. Guardrails & Non-Negotiable Safety Constraints
- Every architectural shift affecting transport, serialization, rendering, storage compaction, billing, or memory tooling requires an approved ADR.
- Every production-impacting telemetry, Play Vitals, billing, or edge-infrastructure failure mode maps to a deterministic triage and rollback runbook.
- No incident mitigation may bypass SSRF checks, weaken PII redaction, expose debug billing overrides in release builds, or disable R8 shrinking.

## 5. Post-Incident Verification
- Run Android automated verification: `gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain`
- Run Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Record root cause, affected app/control-plane revision, and regression test link in postmortem documentation.
