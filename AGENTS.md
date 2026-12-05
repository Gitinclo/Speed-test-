# AGENTS.md — PulseNet Contributor & AI Coding Agent Handbook

> **Last Updated:** `04/12/2026` (Full-Stack Audit Refresh: `2026-12-05`)  
> **Application ID:** `com.aistudio.pulsenet.kxwrmq` • **Namespace:** `com.example`  
> **Toolchain:** JDK `21.0.13.1` • Gradle `9.3.1` • AGP `9.1.1` • Kotlin `2.4.21` • KSP `2.3.5` • Room `2.7.0` • Compose BOM `2024.09.00` • OkHttp `4.10.0` • Play Billing `7.1.1` • Node.js `20` (Cloud Services)

This document is the authoritative operating contract for human contributors and AI coding agents working on **PulseNet** (`https://github.com/Gitinclo/Speed-test-`).

---

## 1. Repository Module & File Ownership Map

| Area | Directory / File | Ownership & Boundaries |
| --- | --- | --- |
| App Entry & DI | `app/src/main/java/com/example/MainActivity.kt`, `PulseNetApplication.kt` | Single-activity Compose host and manual `AppContainer` constructor-injected dependency graph. |
| Measurement Engine | `app/src/main/java/com/example/data/network/SpeedTestEngine.kt`, `LatencyTracker.kt`, `RotatingPayloadPool.kt`, `UncompressibleUploadBody.kt` | Multi-stream & isolated 1-stream HTTP/2 + HTTP/1.1 throughput engine, monotonic `System.nanoTime()` RTT/jitter/bufferbloat sampling, and zero-allocation upload slabs. |
| Diagnostics Engine | `app/src/main/java/com/example/data/network/NetworkDiagnosticsEngine.kt`, `ConnectivityMonitor.kt`, `domain/diagnostics/BottleneckAnalyzer.kt` | LAN gateway vs. WAN RTT isolation, dual-stack IPv4/IPv6 + CGNAT probing, and multi-region latency ranking. |
| Security & Privacy | `app/src/main/java/com/example/domain/security/CustomEndpointValidator.kt`, `PiiRedactor.kt`, `TelemetryIntegritySigner.kt` | Public-only IP/DNS/redirect validation, HTTPS-downgrade & cross-host redirect rejection, default-on SSID/IP/email redaction, and HMAC-SHA256 PDF & sync request signing. |
| Domain Errors & Config | `app/src/main/java/com/example/domain/model/DomainErrorsAndConfig.kt`, `SpeedTestModels.kt`, `domain/math/SpeedMath.kt` | Sealed `NetworkDiagnosticError` and `BillingEntitlementError`, centralized `MeasurementConfig`, and pure deterministic math functions. |
| Local Persistence (Room v6) | `app/src/main/java/com/example/data/local/PulseNetDatabase.kt`, `*Entity.kt`, `*Dao.kt`, `*Repository.kt`, `app/schemas/` | Room v6 database (`exportSchema = true`), forward-only migrations `MIGRATION_1_2`..`MIGRATION_5_6`, indexed history queries, and Preferences DataStore settings. |
| Subscriptions & Guardrails | `app/src/main/java/com/example/domain/subscription/SubscriptionModels.kt`, `data/subscription/SubscriptionRepository.kt`, `PlayBillingClientManager.kt`, `GuardrailQuotaRepository.kt` | 9-state `SubscriptionStateMachine`, Google Play Billing 7.1.1 purchase/acknowledge/restore flow, append-only `billing_audit_ledger`, and `BuildConfig.DEBUG`-only local preview isolation. |
| Exporters | `app/src/main/java/com/example/data/export/SpeedTestShareExporter.kt`, `IspEvidencePdfExporter.kt` | `FileProvider` PNG, JSON, RFC 4180 CSV, and native `PdfDocument` ISP SLA report generation with default-on PII redaction. |
| Background Workers | `app/src/main/java/com/example/worker/` (`BackgroundMonitorScheduler.kt`, `NetworkMonitorWorker.kt`, `ScheduledSpeedWorker.kt`, `SubscriptionExpirationWorker.kt`) | WorkManager periodic probes with unmetered Wi-Fi, battery-not-low, charging, and monthly byte-cap safeguards. |
| Compose UI | `app/src/main/java/com/example/ui/` (`PulseNetApp.kt`, `navigation/`, `screens/`, `components/`, `viewmodel/`, `theme/`) | Unidirectional Material 3 Compose UI (`StateFlow` + `collectAsStateWithLifecycle`), adaptive `NavigationBar`/`NavigationRail`, and `Modifier.testTag` coverage. |
| Cloud Control Plane (Android) | `app/src/main/java/com/example/domain/cloud/`, `data/cloud/`, `ui/components/CloudControlPlanePanel.kt`, `ui/viewmodel/CloudSyncViewModel.kt` | HTTPS-only HMAC-signed telemetry sync (`POST` & `GET`), 64-hex billing verification signature validator, DataStore egress/quota tracker, and 3-profile India GST / RBI ₹15,000 readiness UI. |
| GCP Control Plane | `cloud/control-plane/` (`server.mjs`, `lib/security.mjs`, `lib/store.mjs`, `Dockerfile`, `.env.example`) | Zero-dependency Node 20 `asia-south1` Cloud Run API enforcing strict registered-key HMAC auth, bearer-protected `/v1/devices/register`, signed telemetry sync, Play RTDN webhooks, receipt verify, and rate limits. |
| GCP Spend Kill-Switch | `cloud/spend-killswitch/` (`index.mjs`, `lib/killswitch.mjs`, `lib/firestoreStore.mjs`, `deploy-gcp-india.sh`) | Zero-dependency Node 20 Pub/Sub `stopBilling` kill-switch (hard cap + velocity avalanche) backed by Firestore REST cold-start velocity persistence and India provisioning script. |
| Automated Tests | `app/src/test/java/com/example/` (13 Android suites, 80 tests) + `cloud/*/test/` (2 Node suites, 8 tests) | Deterministic offline Android unit, Robolectric, Compose UI, SSRF/redirect, Room `v1→v6` migrations, and cloud control-plane/kill-switch verification suites. |
| Audit & CI | `AUDIT_REPORT.md`, `.github/workflows/android-ci.yml`, `docs/CLOUD_BILLING_INDIA_RUNBOOK.md` | Full-stack 7-domain engineering audit record, CI verification pipeline, and India billing/GST setup runbook. |

---

## 2. Non-Negotiable Engineering Invariants

1. **Measurement Accuracy & Units:**
   - Throughput MUST use decimal megabits (`1 Mbps = 1,000,000 bits/sec`); `MB/s = Mbps / 8.0`; `Gbps = Mbps / 1000.0`.
   - Timing MUST use monotonic `System.nanoTime()` (never wall-clock `System.currentTimeMillis()` for elapsed durations or RTT).
   - Every download/upload request MUST send `Cache-Control: no-store, no-cache` and `Accept-Encoding: identity`.
   - Exclude initial TCP slow-start warm-up windows (`MeasurementConfig.WARMUP_QUICK_MS` / `WARMUP_THOROUGH_MS`) from steady-state averages, sample UI updates at 10 Hz (`100 ms`), and reuse `RotatingPayloadPool` slabs for uploads.
   - Keep `measureSingleStreamDownload` on an isolated single-connection OkHttp client (`ConnectionPool(1, 30s)`, `maxRequestsPerHost = 1`).

2. **Network & Custom Server Security:**
   - Custom speed-test and control-plane endpoints MUST pass `CustomEndpointValidator`, `SafePublicEndpointDns`, and `SafePublicEndpointInterceptor`.
   - OkHttp clients MUST keep `.followSslRedirects(false)`. Redirects MUST pass `CustomEndpointValidator.validateRedirectTarget`, blocking HTTPS→HTTP scheme downgrades, cross-host redirects, malformed `Location` headers, and non-public IP addresses.
   - Any raw `Socket` / `InetAddress.getAllByName` diagnostic probe (e.g., `NetworkDiagnosticsEngine`) MUST filter resolved addresses with `CustomEndpointValidator.checkAddressRestriction(addr) == null` prior to calling `socket.connect(...)`.

3. **Cloud Control Plane & Kill-Switch Invariants:**
   - Keep `PULSENET_REQUIRE_REGISTERED_KEYS=true` as the default in `cloud/control-plane/`. Never allow unauthenticated reads on `GET /v1/sync/telemetry`; both `GET` and `POST` telemetry routes and `/v1/billing/verify` MUST pass `verifySignedDeviceHeaders` and `SlidingWindowRateLimiter`.
   - Gate `POST /v1/devices/register` and `POST /v1/billing/rtdn` behind constant-time bearer token comparisons (`PULSENET_DEVICE_PROVISION_TOKEN`, `PLAY_RTDN_WEBHOOK_TOKEN`).
   - Validate `BillingVerifyResponse.serverSignatureHex` (`^[a-f0-9]{64}$`) on Android (`CloudControlPlaneClient` & `CloudSyncViewModel`) before applying verified entitlements.
   - Keep `cloud/spend-killswitch/` defaulting to dry-run (`KILL_SWITCH_ARMED=false`), preserve zero third-party npm dependencies, and persist velocity alerts via `FirestoreRestAlertHistoryStore` when `FIRESTORE_COLLECTION` is configured.

4. **Privacy & Export Redaction:**
   - `UserSettings.redactSensitiveExports` MUST default to `true`.
   - All PNG, JSON, CSV, PDF exports, and cloud telemetry batches MUST pass SSIDs, IPs, emails, and tokens through `PiiRedactor` whenever redaction is enabled.

5. **Billing & Entitlement Safety:**
   - Local entitlement simulation (`applyLocalPreviewTier`, test override UI in `SubscriptionPaywallScreen.kt`) MUST remain strictly gated behind `BuildConfig.DEBUG`. Never expose local tier-override toggles in `release` builds.
   - All entitlement transitions MUST route through `SubscriptionStateMachine` inside `SubscriptionRepository`, enforcing idempotency deduplication, monotonic clock ordering, and append-only `billing_audit_ledger` logging.

6. **Room Database Migrations (`v1`–`v6`):**
   - Never edit an already-applied migration (`MIGRATION_1_2` through `MIGRATION_5_6`).
   - Any schema change MUST increment `@Database(version = ...)`, add a forward-only `Migration`, keep `exportSchema = true`, commit the generated JSON snapshot under `app/schemas/com.example.data.local.PulseNetDatabase/`, and add a verification test in `PulseNetHardeningAndMigrationTest.kt`.

7. **Code Quality & Null Safety:**
   - Keep **zero `!!` force-unwraps** in `app/src/main/java` (enforced by CI).
   - Map network, diagnostic, and billing failures through typed sealed errors (`NetworkDiagnosticError`, `BillingEntitlementError`) rather than raw `Throwable.message` strings.

8. **Protected Build & Signing Files:**
   - Never delete or modify `signingConfigs` (`release` / `debugConfig`) or `buildTypes.*.signingConfig` in `app/build.gradle.kts`, nor `debug.keystore` / `debug.keystore.base64`.
   - Never create or commit `local.properties`, real keystores, or live API secrets. Keep `isMinifyEnabled = true` and `isShrinkResources = true` on `release`.

---

## 3. Mandatory Pre-Commit Verification Commands

Run these commands from the repository root before opening a PR or finalizing any change:

| Verification Gate | Local / GitHub CI | AI Studio Container |
| --- | --- | --- |
| Zero force-unwrap check | `grep -rn '!!' app/src/main/java --exclude-dir=build \|\| echo "ZERO_FORCE_UNWRAPS"` | Same |
| Cloud Control Plane & Kill-Switch syntax | `node --check cloud/control-plane/server.mjs cloud/control-plane/lib/*.mjs cloud/spend-killswitch/index.mjs cloud/spend-killswitch/lib/*.mjs` | Same |
| Cloud Control Plane & Kill-Switch tests (8 tests) | `node --test cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs` | Same |
| Android unit, Robolectric & Room `v1→v6` tests (80 tests) | `./gradlew :app:testDebugUnitTest --console=plain` | `gradle :app:testDebugUnitTest --console=plain` |
| Android Lint (Debug) | `./gradlew :app:lintDebug --console=plain` | `gradle :app:lintDebug --console=plain` |
| Debug & Release Kotlin Compilation | `./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin --console=plain` | `gradle :app:compileDebugKotlin :app:compileReleaseKotlin --console=plain` |
| Release R8 Minification & Keep Rules | `./gradlew :app:minifyReleaseWithR8 --console=plain` | `gradle :app:minifyReleaseWithR8 --console=plain` |
| Debug APK Assembly | `./gradlew :app:assembleDebug --console=plain` | `gradle :app:assembleDebug --console=plain` |
| Signed Release APK/AAB (CI w/ secrets) | `./gradlew :app:assembleRelease :app:bundleRelease --console=plain` | Requires `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` |
