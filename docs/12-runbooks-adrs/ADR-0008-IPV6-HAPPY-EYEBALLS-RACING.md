# ADR 0008 IPV6 HAPPY EYEBALLS RACING

| Field | Value |
| --- | --- |
| **Document Type** | Architecture Decision Record (ADR) |
| **Status** | Accepted & Implemented |
| **Domain** | Architecture Decision Records & SRE Incident Runbooks |
| **Owner** | Architecture Review Board & SRE On-Call Team |
| **Application ID** | `com.aistudio.pulsenet.kxwrmq` |

## 1. Context
Modern mobile networks (5G/4G) increasingly run IPv6-only with NAT64/464XLAT or dual-stack where one address family suffers silent blackholing or elevated RTT.

## 2. Decision
Support dual-stack IPv4/IPv6 probing in `NetworkDiagnosticsEngine` (with every resolved IP filtered through `CustomEndpointValidator.checkAddressRestriction`) and align fallback connection racing with RFC 8305 Happy Eyeballs.

## 3. Consequences & Trade-Offs
- **Positive:** Surfaces IPv6 reachability, CGNAT, and address-family latency skew clearly in Diagnostics while staying immune to DNS-rebinding SSRF.
- **Trade-off:** Dual-stack checks must handle missing IPv6 routes gracefully without marking healthy IPv4 networks as offline.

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
