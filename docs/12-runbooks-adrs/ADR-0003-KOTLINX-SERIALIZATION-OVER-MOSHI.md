# ADR 0003 Kotlinx SERIALIZATION OVER MOSHI

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
Shipping `moshi-kotlin` pulls in `kotlin-reflect` (~2.6 MB bytecode + runtime reflection metadata), inflating release DEX size, cold-start classloading time, and anonymous RSS RAM.

## 2. Decision
Migrate all JSON DTOs (including `CloudflareMetaDto`, Cloud Control Plane payloads, and exports) to compile-time **`kotlinx.serialization` 1.8.0** and comment out/remove Moshi & `kotlin-reflect` dependencies from `app/build.gradle.kts`.

## 3. Consequences & Trade-Offs
- **Positive:** Eliminated `kotlin-reflect` completely, contributing directly to shrinking release `classes.dex` down to **7.0 MB** under R8 Full Mode.
- **Positive:** Zero reflection overhead during high-frequency telemetry parsing and safer R8 tree-shaking.
- **Trade-off:** All wire DTOs must be explicitly annotated with `@Serializable` and covered by R8 serialization unit tests.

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
