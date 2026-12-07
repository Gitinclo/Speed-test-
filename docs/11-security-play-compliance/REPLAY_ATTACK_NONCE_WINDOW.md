# REPLAY ATTACK NONCE WINDOW

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Security, Anti-Abuse & Play Store Compliance |
| **Component** | CustomEndpointValidator, PiiRedactor, Play Billing Guardrails & Cloud Auth |
| **Owner** | Application Security, Privacy & Play Policy Team |
| **Implementation Alignment** | Implemented & Audited (See SECURITY.md & AUDIT_REPORT.md) |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **REPLAY ATTACK NONCE WINDOW** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Uses `RotatingPayloadPool` (4 pre-allocated high-entropy slabs with prime-stepped offset rotation) plus `Cache-Control: no-store, no-cache` and `Accept-Encoding: identity`.
- Signed telemetry and ISP PDFs use `TelemetryIntegritySigner` (HMAC-SHA256); Cloud Control Plane enforces registered 256-bit device keys and atomic Firestore replay nonces; integrations log to hash-chained `integration_audit_ledger`.

## 3. Domain Invariants & Engineering Guardrails
- Zero cleartext traffic (`cleartextTrafficPermitted="false"`), `android:allowBackup="false"`, and explicit Android 12+ `data_extraction_rules.xml` excluding telemetry DBs and keystore artifacts.
- Custom endpoint SSRF protection blocks loopback, RFC 1918, CGNAT `100.64/10`, link-local/cloud metadata `169.254/16`, IPv6 ULA, numeric/hex IP obfuscation, DNS rebinding, HTTPS→HTTP downgrades, and cross-host redirects.
- Zero broad storage permissions (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`)—uses Android Photo Picker (`PickVisualMedia`) and scoped `FileProvider` URIs.
- Google Play Billing **7.1.1** enforces recurring-only plans, 64-hex server signature validation on `/v1/billing/verify`, Google Pub/Sub `RS256` OIDC JWT verification on `/v1/billing/rtdn`, and `BuildConfig.DEBUG`-only local preview isolation.
- Targets **Android SDK 36** with **16 KB native page alignment**, Play Memory Vitals readiness, and default-on PII redaction aligned with India DPDP Act 2023 & GDPR.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/domain/security/CustomEndpointValidator.kt`
- `app/src/main/java/com/example/domain/security/PiiRedactor.kt`
- `app/src/main/java/com/example/domain/security/TelemetryIntegritySigner.kt`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/res/xml/network_security_config.xml`
- `cloud/control-plane/lib/security.mjs`
- `cloud/control-plane/lib/oidc.mjs`

## 5. Verification, Calibration & Telemetry Gates
- SSRF, redirect, billing signature, and PII redaction unit tests: `gradle :app:testDebugUnitTest --console=plain`
- Cloud OIDC RS256, fail-closed startup, and HMAC tests: `node --test cloud/control-plane/test/control-plane.test.mjs`
- Zero hardcoded secrets or API keys verified across Android and Cloud source trees.
