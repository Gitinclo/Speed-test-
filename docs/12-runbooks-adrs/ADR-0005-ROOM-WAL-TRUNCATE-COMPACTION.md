# ADR 0005 ROOM WAL TRUNCATE COMPACTION

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
Continuous 15-minute `NetworkMonitorWorker` probes and frequent speed tests grow SQLite Write-Ahead Log (`-wal`) files on disk (ROM) and expand SQLite page-cache RAM.

## 2. Decision
Implement `MemoryAndStorageOptimizer.compactRoomDatabase()` serialized behind a Kotlin `Mutex` (`maintenanceMutex`), pruning stale `network_health_logs` beyond 500 rows, running `PRAGMA wal_checkpoint(TRUNCATE)` and `PRAGMA optimize`, and hooking cleanup into `PulseNetApplication.onTrimMemory`.

## 3. Consequences & Trade-Offs
- **Positive:** Bounds on-device ROM growth automatically and prevents concurrent WAL checkpoint contention across UI and background workers.
- **Trade-off:** Compaction runs strictly on `Dispatchers.IO` so main-thread UI rendering never blocks.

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
