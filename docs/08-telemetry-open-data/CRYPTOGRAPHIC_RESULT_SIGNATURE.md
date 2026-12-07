# CRYPTOGRAPHIC RESULT SIGNATURE

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Telemetry Schema, Analytics & Open Data |
| **Component** | Room Telemetry Schema, High-Security Integrations Engine & Cloud Sync API |
| **Owner** | Telemetry Data Engineering & Integrations Team |
| **Implementation Alignment** | Implemented (Room v7 + Signed Sync + Webhooks/Prometheus/MQTT Integrations Engine) |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **CRYPTOGRAPHIC RESULT SIGNATURE** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Signed telemetry and ISP PDFs use `TelemetryIntegritySigner` (HMAC-SHA256); Cloud Control Plane enforces registered 256-bit device keys and atomic Firestore replay nonces; integrations log to hash-chained `integration_audit_ledger`.

## 3. Domain Invariants & Engineering Guardrails
- Canonical local records persist in Room v7 `speed_test_records` with indexed timestamps and composite `(networkType, timestampMillis)` lookup.
- All telemetry exports (JSON, RFC 4180 CSV, PNG share cards, ISP PDFs) and cloud sync batches apply `PiiRedactor` by default (`redactSensitiveExports = true`), hashing SSIDs (`SSID#...`) and scrubbing IPs, emails, and bearer tokens.
- Cloud telemetry sync (`POST`/`GET /v1/sync/telemetry`) requires registered per-device 256-bit HMAC keys (`PULSENET_REQUIRE_REGISTERED_KEYS=true`), anti-replay nonces, and `<= 2048` byte per-record payload caps.
- External integrations (webhooks, Prometheus/Grafana, Home Assistant/MQTT, Zapier/Make) log immutable hash-chained entries in Room `integration_audit_ledger`.
- Loopback, RFC 1918, and malformed outlier submissions are filtered before aggregation.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/data/local/SpeedTestRecordEntity.kt`
- `app/src/main/java/com/example/data/cloud/CloudControlPlaneClient.kt`
- `app/src/main/java/com/example/data/export/SpeedTestShareExporter.kt`
- `app/src/main/java/com/example/domain/security/PiiRedactor.kt`
- `docs/openapi.yaml`

## 5. Verification, Calibration & Telemetry Gates
- Serialization, export, and integration ledger verification: `gradle :app:testDebugUnitTest --console=plain`
- Cloud sync HMAC & replay-nonce verification: `node --test cloud/control-plane/test/control-plane.test.mjs`
- Schema contract parity against `docs/openapi.yaml` and `app/schemas/com.example.data.local.PulseNetDatabase/7.json`.
