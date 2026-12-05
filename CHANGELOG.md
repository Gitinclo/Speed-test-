# Changelog

All notable changes to **PulseNet** (`Gitinclo/Speed-test-`) are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

### Planned / External Operations
- Live GCP Secret Manager population and Play Console RTDN push subscription onboarding.
- Final Play Store `applicationId` / `namespace` rename prior to public Google Play launch (see `docs/INCIDENT_RESPONSE_RUNBOOK.md`).
- Physical Android device `iperf3` / `tc netem` accuracy calibration and `adb shell dumpsys gfxinfo` 90 Hz / 120 Hz profiling.

## [0.4.0] - 2026-12-05 — Production-Hardening Pass (P0/P1 Audit Remediation)

### Added
- **Multi-Replica Firestore REST Control-Plane Store** (`cloud/control-plane/lib/firestoreStore.mjs`): Persists registered device keys, atomic replay nonces (create-if-absent preconditions), redacted telemetry records, RTDN deduplication IDs, and authoritative entitlements across Cloud Run replicas and scale-to-zero restarts with zero npm dependencies.
- **Google Pub/Sub OIDC RS256 Verifier** (`cloud/control-plane/lib/oidc.mjs`): Pure Node.js `crypto` JWT verification against Google JWKS (`iss`, `aud`, `exp`, optional service-account email).
- **Structured Cloud Logging** (`cloud/control-plane/lib/logger.mjs`): PII-scrubbed and secret-redacting JSON logs with per-request `X-Request-Id` correlation.
- **Infrastructure-as-Code & Cloud CD**: Declarative Terraform configuration (`infra/terraform/{main,variables,outputs}.tf`), hardened container build (`cloud/control-plane/Dockerfile` + `.dockerignore`), and GitHub Actions Cloud CD workflow (`.github/workflows/cloud-cd.yml`) with Docker `/healthz` smoke test, Trivy scan, and manual-approval staging-to-prod promotion.
- **API Contract & Governance Docs**: OpenAPI 3.1 specification (`docs/openapi.yaml`), `SECURITY.md`, `CHANGELOG.md`, and `docs/INCIDENT_RESPONSE_RUNBOOK.md`.
- **Android Build Preflight**: Portable `user.home` Robolectric offline fallback and `verifyReleaseSigningEnv` preflight task in `app/build.gradle.kts` (preserving protected `signingConfigs`).

### Changed
- **Fail-Closed Control-Plane Startup**: Production startup (`NODE_ENV=production`) now aborts immediately if `PULSENET_BILLING_SIGNING_SECRET`, `PULSENET_DEVICE_PROVISION_TOKEN`, or RTDN auth configuration is missing instead of generating ephemeral per-process secrets.
- **RTDN Claim Validation**: `POST /v1/billing/rtdn` now validates `packageName` (`PULSENET_ALLOWED_PACKAGE_NAME`) and `subscriptionId` against the allowed SKU set before mutating entitlements.
- **Stream & Complexity Hardening**: Hardened `readBodyWithLimit` stream teardown and enforced a 2,048-byte per-record complexity cap alongside the 50-record batch and 65,536-byte payload limits.
- **Strict IAM Separation**: Updated `cloud/spend-killswitch/deploy-gcp-india.sh` to create isolated `pulsenet-control-plane-sa` (zero billing roles) and `pulsenet-killswitch-sa` service accounts.

## [0.3.0] - 2026-12-05 — Full-Stack Audit & Kill-Switch Persistence Pass

### Fixed
- Resolved duplicate imports and ViewModel/state declarations in `PulseNetApplication.kt` and `PulseNetApp.kt`.
- Authenticated `GET /v1/sync/telemetry` with full HMAC-SHA256 headers, replay protection, and per-device rate limiting.
- Enabled `PULSENET_REQUIRE_REGISTERED_KEYS=true` by default and added bearer-protected `POST /v1/devices/register`.
- Validated 64-character hex `serverSignatureHex` on Android (`CloudControlPlaneClient.kt`, `CloudSyncViewModel.kt`).
- Added zero-dependency `FirestoreRestAlertHistoryStore` (`cloud/spend-killswitch/lib/firestoreStore.mjs`) for cold-start-resilient spend-avalanche velocity detection.
- Upgraded `.github/workflows/android-ci.yml` with Node 20 syntax/test checks and a Kotlin `!!` static gate.

## [0.2.0] - 2026-12-04 — Google Cloud India Control Plane & Billing Readiness

### Added
- Android `CloudControlPlaneClient`, `CloudSyncPreferencesRepository`, `CloudSyncViewModel`, and `CloudControlPlanePanel` with 3-profile India GST & RBI ₹15,000 e-mandate cost estimator.
- Deployable Node 20 `cloud/control-plane/` API, `cloud/spend-killswitch/` Pub/Sub function, and `docs/CLOUD_BILLING_INDIA_RUNBOOK.md`.

## [0.1.0] - 2026-12-04 — Android Core Engine & Room v6 Baseline

### Added
- Multi-stream & isolated 1-stream HTTP/2 + HTTP/1.1 speed-test engine, Bufferbloat A+–F, LAN/WAN/Dual-Stack diagnostics, Room `v1`–`v6` indexed migrations, WorkManager background checks, default-on PII redaction, Play Billing 7.1.1 guardrails, and SSRF/redirect/raw-socket validators.
