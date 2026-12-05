# PulseNet — Android Internet Speed Test & Network Diagnostics

> **Last Updated:** `04/12/2026` (Full-Stack 7-Domain Audit Pass: `2026-12-05` — see [AUDIT_REPORT.md](AUDIT_REPORT.md) & [AGENTS.md](AGENTS.md))  
> **Application ID:** `com.aistudio.pulsenet.kxwrmq` (`namespace = "com.example"`)  
> **Build Toolchain:** JDK `21.0.13.1` • Gradle `9.3.1` • AGP `9.1.1` • Kotlin `2.4.21` • KSP `2.3.5` • Java Bytecode `11` • Android SDK `compileSdk 36.1` / `targetSdk 36` / `minSdk 26` • Node.js `20` (Cloud Control Plane & Kill-Switch; verified on `v22.23.5`)  
> **Core Libraries:** Jetpack Compose BOM `2024.09.00` • Navigation Compose `2.8.9` • Room `2.7.0` • WorkManager `2.10.0` • DataStore `1.1.7` • OkHttp `4.10.0` • Moshi `1.15.2` • Google Play Billing `7.1.1` • Kotlinx Coroutines `1.10.2` • Kotlinx Serialization `1.8.0` • Robolectric `4.16.1`

PulseNet is a native Kotlin & Jetpack Compose Android network telemetry application paired with a deployable Google Cloud India (`asia-south1`) control plane and serverless spend kill-switch. It delivers multi-stream bandwidth measurement, idle/loaded latency (Bufferbloat A+–F), 1-stream vs. multi-stream comparison, deep LAN/WAN/Dual-Stack diagnostics, background Wi-Fi health monitoring, privacy-redacted exports, signed multi-device sync, India GST/RBI ₹15,000 cloud cost readiness, and Play Billing subscription guardrails.

---

## Implemented vs. Planned Specifications

| Area | Status | Notes |
| --- | --- | --- |
| Multi-stream HTTP/2 & HTTP/1.1 speed engine (`SpeedTestEngine.kt`, `LatencyTracker.kt`) | **Implemented** | Decimal Mbps (`1,000,000` bps), TCP slow-start warm-up trimming, `Accept-Encoding: identity`, rotating non-compressible upload pool (`RotatingPayloadPool.kt`), isolated 1-stream OkHttp pool, centralized `MeasurementConfig`, and `HardwareTuningProfile` presets. |
| Loaded latency / Bufferbloat (A+–F), RFC 3550 jitter, MOS, Layer-7 readiness | **Implemented** | Measured concurrently during active download/upload phases and persisted in Room. |
| Custom server SSRF, DNS rebinding, redirect & raw-socket protection | **Implemented** | `CustomEndpointValidator.kt` (`SafePublicEndpointDns`, `SafePublicEndpointInterceptor`) + `followSslRedirects(false)` block loopback, RFC 1918, CGNAT `100.64/10`, link-local/metadata `169.254/16`, IPv6 ULA/link-local, obfuscated numeric IPs, HTTPS→HTTP downgrades, and cross-host redirects. `NetworkDiagnosticsEngine.kt` also filters dual-stack raw TCP socket IPs before connecting. |
| Room local telemetry DB (`v1`–`v6`), indices & schema export | **Implemented** | Forward-only migrations `MIGRATION_1_2`..`MIGRATION_5_6`, timestamp & composite `(networkType, timestampMillis)` indices, bounded `observeRecent(limit)` query, `exportSchema = true` (`app/schemas/`), verified by Robolectric migration tests. |
| Typed domain errors & zero force-unwraps | **Implemented** | Sealed `NetworkDiagnosticError` and `BillingEntitlementError` in `DomainErrorsAndConfig.kt`; `0` `!!` force-unwraps across `app/src/main/java` (enforced by CI). |
| Background WorkManager checks & safeguards | **Implemented** | `ScheduledSpeedWorker.kt`, `NetworkMonitorWorker.kt`, `SubscriptionExpirationWorker.kt` with Wi-Fi-only, battery-not-low, charging, and monthly data-cap guards. |
| Privacy redaction & native exports (PNG, JSON, CSV, Signed ISP PDF) | **Implemented** | Default-on SSID hashing (`SSID#...`) & IP/email scrubbing via `PiiRedactor.kt` across all `FileProvider` exports; HMAC-SHA256 digest in ISP PDF via `TelemetryIntegritySigner.kt`. |
| Subscription guardrails & Play Billing 7.1.1 | **Implemented (On-Device + Control Plane)** | 9-state lifecycle machine (`SubscriptionModels.kt`), monotonic ordering, idempotency deduplication, minor-unit integer pricing, append-only Room `billing_audit_ledger`, `BuildConfig.DEBUG`-only local preview isolation, 64-hex server signature validation on Android, plus Cloud Run `/v1/billing/rtdn` & `/v1/billing/verify`. |
| Cloud Control Plane (`asia-south1`), GCP Spend Kill-Switch & India GST/RBI readiness | **Implemented (Client + Deployable GCP Kit)** | Hardened HTTPS-only Android sync/verification client (`CloudControlPlaneClient.kt`), Settings UI with egress/quota meters & 3-profile India GST/RBI ₹15,000 estimator (`CloudControlPlanePanel.kt`), zero-dependency Cloud Run API (`cloud/control-plane/`) with strict registered-key HMAC auth on both `GET` & `POST` sync + bearer-protected `/v1/devices/register`, Pub/Sub `stopBilling` kill-switch (`cloud/spend-killswitch/`) with Firestore REST cold-start velocity persistence (`firestoreStore.mjs`), and India runbook (`docs/CLOUD_BILLING_INDIA_RUNBOOK.md`). |
| Live remote GCP deployment & physical lab calibration harness | **External Deployment (`docs/`)** | Ready-to-deploy Cloud Run & kill-switch scripts are in `cloud/`; live GCP billing account provisioning, Play Console RTDN linking, and `iperf3` physical lab testing occur outside the repo. |

---

## Project Architecture Map

```text
.
├── .github/
│   └── workflows/
│       └── android-ci.yml                          # GitHub Actions CI: Node 20 cloud syntax/tests, Kotlin !! gate, Room v1->v6 tests, lintDebug, assembleDebug, R8 release check
├── AUDIT_REPORT.md                                 # Full-stack 7-domain engineering audit report, scores, and verified command logs
├── AGENTS.md                                       # Contributor & AI coding agent invariants, module map, and CLI gates
├── cloud/
│   ├── control-plane/                              # Zero-dependency Node 20 GCP Cloud Run (asia-south1) control plane
│   │   ├── Dockerfile                              # Non-root node:20-alpine container image
│   │   ├── .env.example                            # Control-plane env var template (Secret Manager placeholders only)
│   │   ├── server.mjs                              # HTTP routes: /healthz, /v1/quota/status, /v1/devices/register, signed GET/POST /v1/sync/telemetry, /v1/billing/verify, /v1/billing/rtdn
│   │   ├── lib/
│   │   │   ├── security.mjs                        # Strict registered-key HMAC verification, replay protection, sliding-window rate limiter, SSRF URL check, PII redaction
│   │   │   └── store.mjs                           # Pluggable telemetry & Play RTDN entitlement store
│   │   └── test/control-plane.test.mjs             # Node unit tests (HMAC, strict registration, signed GET auth, RTDN, SSRF)
│   └── spend-killswitch/                           # Zero-dependency GCP Pub/Sub stopBilling kill-switch
│       ├── index.mjs                               # Cloud Run Function (2nd gen) entrypoint with GCP Metadata OAuth token provider
│       ├── deploy-gcp-india.sh                     # End-to-end asia-south1 Cloud Run + Kill-Switch + Firestore + INR budget provisioning script
│       ├── lib/
│       │   ├── killswitch.mjs                      # Hard budget cap & spend-avalanche velocity evaluator (dry-run by default)
│       │   └── firestoreStore.mjs                  # Zero-dependency Firestore REST v1 persistence adapter surviving cold starts
│       └── test/killswitch.test.mjs                # Node unit tests (dry-run, armed unlink, velocity trigger, Firestore cold-start persistence)
├── app/
│   ├── build.gradle.kts                            # Android config, R8 release shrinking, KSP room.schemaLocation, Robolectric setup
│   ├── proguard-rules.pro                          # R8 keep rules for Serialization, Moshi, Room, WorkManager, Play Billing, OkHttp
│   ├── schemas/
│   │   └── com.example.data.local.PulseNetDatabase/
│   │       ├── 5.json                              # Exported Room v5 schema snapshot
│   │       └── 6.json                              # Exported Room v6 schema snapshot (indexed history tables)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml                 # allowBackup="false", networkSecurityConfig, FileProvider, least-privilege perms
│       │   ├── res/xml/
│       │   │   ├── network_security_config.xml     # HTTPS-by-default (cleartextTrafficPermitted="false")
│       │   │   ├── backup_rules.xml                # Excludes telemetry DB, DataStore prefs, and integrity keystore
│       │   │   └── data_extraction_rules.xml       # Android 12+ cloud/device-transfer exclusions
│       │   └── java/com/example/
│       │       ├── MainActivity.kt                 # Single-activity Compose entry point
│       │       ├── PulseNetApplication.kt          # AppContainer dependency graph & worker bootstrap
│       │       ├── data/
│       │       │   ├── cloud/
│       │       │   │   ├── CloudControlPlaneClient.kt      # HTTPS-only HMAC-signed sync (POST/GET) & 64-hex billing signature validating OkHttp client
│       │       │   │   └── CloudSyncPreferencesRepository.kt # DataStore sync cursor, egress bytes, daily API quota & India tax profile
│       │       │   ├── export/
│       │       │   │   ├── SpeedTestShareExporter.kt       # Redacted PNG, JSON, RFC 4180 CSV FileProvider exporter
│       │       │   │   └── IspEvidencePdfExporter.kt       # Signed native PdfDocument ISP SLA evidence report
│       │       │   ├── local/
│       │       │   │   ├── PulseNetDatabase.kt             # Room v6 DB (exportSchema=true) & MIGRATION_1_2..5_6
│       │       │   │   ├── SpeedTestRecordEntity.kt        # speed_test_records table (v1/v3/v4 columns + v6 indices)
│       │       │   │   ├── SpeedTestDao.kt                 # Indexed telemetry CRUD, bounded observeRecent & watermark sync queries
│       │       │   │   ├── NetworkHealthLogEntity.kt       # network_health_logs table (v2 + v6 timestamp index)
│       │       │   │   ├── NetworkHealthDao.kt             # Wi-Fi health log DAO
│       │       │   │   ├── BillingAuditLedgerEntity.kt     # Append-only billing_audit_ledger table (v5)
│       │       │   │   ├── BillingAuditLedgerDao.kt        # Immutable audit ledger DAO
│       │       │   │   ├── HistoryRepository.kt            # Speed test record persistence wrapper
│       │       │   │   ├── NetworkHealthRepository.kt      # Wi-Fi health persistence wrapper
│       │       │   │   └── SettingsRepository.kt           # Preferences DataStore settings & hardware profiles
│       │       │   ├── network/
│       │       │   │   ├── SpeedTestEngine.kt              # Multi-stream & isolated 1-stream download/upload engine
│       │       │   │   ├── LatencyTracker.kt               # Idle ping, RFC 3550 jitter, packet loss, loaded latency
│       │       │   │   ├── RotatingPayloadPool.kt          # Zero-allocation 4-slab high-entropy upload pool
│       │       │   │   ├── UncompressibleUploadBody.kt     # Streaming RequestBody backed by RotatingPayloadPool
│       │       │   │   ├── BackendEndpoints.kt             # Cloudflare edge & custom server URL resolution
│       │       │   │   ├── ConnectivityMonitor.kt          # ConnectivityManager / Wi-Fi / metered / VPN state observer
│       │       │   │   └── NetworkDiagnosticsEngine.kt     # LAN vs WAN, IPv4/IPv6 Dual-Stack/CGNAT (IP-filtered), multi-region probes
│       │       │   └── subscription/
│       │       │       ├── SubscriptionRepository.kt       # Durable entitlement store, audit logging & DEBUG-only preview guard
│       │       │       ├── PlayBillingClientManager.kt     # Google Play Billing 7.1.1 purchase, ack & restore flow
│       │       │       └── GuardrailQuotaRepository.kt     # Daily test & export rate-limit quota tracking
│       │       ├── domain/
│       │       │   ├── cloud/                              # CloudControlPlaneModels (3 India tax profiles, GST/RBI estimator, sync DTOs)
│       │       │   ├── diagnostics/                        # Diagnostics result models & BottleneckAnalyzer
│       │       │   ├── math/                               # SpeedMath (decimal Mbps, warm-up trimming, bufferbloat, percentiles)
│       │       │   ├── model/
│       │       │   │   ├── SpeedTestModels.kt              # HardwareTuningProfile, UserSettings, SpeedTestRecord
│       │       │   │   └── DomainErrorsAndConfig.kt        # Sealed NetworkDiagnosticError, BillingEntitlementError & MeasurementConfig
│       │       │   ├── security/
│       │       │   │   ├── CustomEndpointValidator.kt      # Public-only SSRF URL validator, redirect guard, SafePublicEndpointDns & Interceptor
│       │       │   │   ├── PiiRedactor.kt                  # SSID hashing & IP/email/token scrubbing
│       │       │   │   └── TelemetryIntegritySigner.kt     # HMAC-SHA256 report & sync request signing
│       │       │   └── subscription/                       # SubscriptionModels.kt (9-state machine), minor-unit pricing, proration & SLA analyzer
│       │       ├── ui/
│       │       │   ├── PulseNetApp.kt                      # Adaptive NavigationBar / NavigationRail + NavHost
│       │       │   ├── components/                         # SpeedometerGauge, RealtimeBandwidthChart, GuardrailStatusPanel, CloudControlPlanePanel
│       │       │   ├── navigation/                         # @Serializable PulseNetRoute definitions
│       │       │   ├── screens/                            # TestDashboardScreen, DiagnosticsScreen, HistoryScreen, SettingsScreen, SubscriptionPaywallScreen
│       │       │   ├── theme/                              # Material 3 dark telemetry theme
│       │       │   └── viewmodel/                          # StateFlow ViewModels for all feature domains (incl. CloudSyncViewModel)
│       │       └── worker/
│       │           ├── BackgroundMonitorScheduler.kt       # WorkManager scheduling with constraint safeguards
│       │           ├── NetworkMonitorWorker.kt             # Periodic 15m Wi-Fi health probes
│       │           ├── ScheduledSpeedWorker.kt             # Periodic Pro speed checks with monthly byte cap
│       │           └── SubscriptionExpirationWorker.kt     # Periodic entitlement expiration & offline-grace sweeper
│       └── test/java/com/example/                          # 13 JVM & Robolectric test suites (80 tests: math, engine, UI, guardrails, cloud sync/GST, Room v1->v6)
├── docs/
│   └── CLOUD_BILLING_INDIA_RUNBOOK.md                      # Step-by-step GCP India (asia-south1), 3-profile GST & RBI 2026 e-mandate setup guide
├── gradle/libs.versions.toml                               # Centralized Gradle Version Catalog
├── build.gradle.kts                                        # Root Gradle build script
├── settings.gradle.kts                                     # Gradle module & repository config
├── gradle.properties                                       # JVM heap & AndroidX properties
├── .env.example                                            # Secrets plugin template (no live secrets)
└── LICENSE                                                 # MIT License
```

---

## Tech Stack & Engineering Guardrails

### Measurement Engine Constraints
- **Deterministic Units:** Throughput uses decimal megabits (`1 Mbps = 1,000,000 bits/sec`); `MB/s = Mbps / 8.0`; `Gbps = Mbps / 1000.0`. Latency is tracked via monotonic `System.nanoTime()`.
- **Anti-Compression & Anti-Cache:** Every download/upload request includes `Cache-Control: no-store, no-cache`, `Accept-Encoding: identity`, and unique query cache-busters. Uploads stream from `RotatingPayloadPool` (4 pre-allocated high-entropy slabs with prime-stepped offset rotation) to avoid per-iteration allocations and defeat transparent middlebox deduplication.
- **Warm-Up Trimming & Sampling:** Initial TCP slow-start warm-up (`1.0s` Quick / `2.0s` Thorough via `MeasurementConfig`) is excluded from steady-state averages. Live UI sampling runs at 10 Hz (`100 ms` intervals) with bounded sample buffers (`MAX_LIVE_SAMPLES = 240`).
- **Isolated 1-Stream Truth Check:** `measureSingleStreamDownload` runs on a dedicated OkHttp `ConnectionPool(1, 30s)` and `Dispatcher(maxRequestsPerHost = 1)` so warm multi-stream sockets cannot skew single-flow measurements.
- **Device Hardware Tuning Profiles (`HardwareTuningProfile`):**
  - **Mid-Range / 90 Hz Eco:** 4 streams, 32 KB scratch/write slices, 4 MB upload chunks.
  - **Balanced Auto (default):** 6 streams, 64 KB I/O, 8 MB upload chunks.
  - **Flagship / Wi-Fi 7 120 Hz:** 8 streams, 128 KB I/O, 16 MB upload chunks.

### Security, Privacy, Cloud & Billing Guardrails
- **Custom Server SSRF, Redirect & Raw-Socket Protection:** `CustomEndpointValidator` + `SafePublicEndpointDns` + `SafePublicEndpointInterceptor` + `followSslRedirects(false)` reject non-HTTP(S) schemes, embedded credentials, loopback, RFC 1918 private LANs, CGNAT (`100.64.0.0/10`), link-local/cloud metadata (`169.254.0.0/16`), IPv6 ULA/link-local, IPv4-mapped IPv6, obfuscated numeric/hex IPs, `.local`/`.internal` suffixes, DNS rebinding to private IPs, HTTPS→HTTP scheme downgrades, and cross-host 3xx redirects. `NetworkDiagnosticsEngine` filters all DNS-resolved IPv4/IPv6 addresses before opening raw TCP sockets.
- **Control-Plane Strict HMAC Auth & Device Provisioning:** `cloud/control-plane/` enforces `PULSENET_REQUIRE_REGISTERED_KEYS=true` by default, rejecting unregistered `X-PulseNet-Key-Id` requests with HTTP `401`. Both `POST /v1/sync/telemetry`, `GET /v1/sync/telemetry`, and `POST /v1/billing/verify` require valid HMAC-SHA256 signatures within a 5-minute replay window, unique nonces, and per-device sliding-window rate limits. Device keys are provisioned via bearer-authenticated `POST /v1/devices/register`.
- **Android Billing Verification Integrity:** `CloudControlPlaneClient` and `CloudSyncViewModel` verify that `BillingVerifyResponse.serverSignatureHex` matches a 64-character lowercase hex SHA-256 HMAC before accepting `verified = true`.
- **Cold-Start-Resilient Spend Kill-Switch:** `cloud/spend-killswitch/` defaults to `DRY_RUN` (`KILL_SWITCH_ARMED=false`) and persists velocity alert timestamps via `FirestoreRestAlertHistoryStore` when `FIRESTORE_COLLECTION` is configured so spend-avalanche detection (`ΔT <= 600s`) survives Cloud Run Function cold starts.
- **Backup, Privacy & Debug-Only Preview:** `android:allowBackup="false"`, `network_security_config.xml` (`cleartextTrafficPermitted="false"`), default-on `redactSensitiveExports = true`, and `BuildConfig.DEBUG`-only local entitlement preview isolation.
- **Room Forward-Only Migrations (`v1`–`v6`):** Never modify applied migrations (`MIGRATION_1_2` through `MIGRATION_5_6`). Always bump the DB version, add a new forward migration, commit the exported JSON schema in `app/schemas/`, and extend `PulseNetHardeningAndMigrationTest.kt`.
- **Protected Build Configs:** Never commit keystores, real passwords, or `local.properties`. Preserve `signingConfigs` in `app/build.gradle.kts` and keep `isMinifyEnabled = true` / `isShrinkResources = true` on `release`.

### Field Calibration & Staged Release Runbook
1. **Throughput Ground Truth:** Compare PulseNet against `iperf3 -s` / Cloudflare Speed Test over a controlled link (or Linux `tc qdisc add dev eth0 root netem rate 250mbit delay 20ms 3ms`) and verify steady-state error stays within ±5%.
2. **Frame Pacing & Allocation Profiling:** Run `adb shell dumpsys gfxinfo com.aistudio.pulsenet.kxwrmq framestats` during a 15-second Thorough download/upload pass and inspect Android Studio Profiler (CPU + Memory) to confirm zero per-chunk upload allocations and <1% janky frames on 90 Hz and 120 Hz displays.
3. **Play Console Staged Rollout Gates:** Roll out `1% -> 5% -> 20% -> 100%`; halt immediately if crash-free sessions drop below `99.5%`, ANR rate exceeds `0.47%`, or Play Billing acknowledgement failures spike.

---

## Zero-Friction Setup & CLI Commands

> **Prerequisites:** JDK 21, Android SDK with API 36 (`compileSdk 36.1`), and Node.js 20+ (for `cloud/` tests). Do not commit `local.properties`.

| Task | Command (Local / GitHub CI) | Command (AI Studio Container) |
| --- | --- | --- |
| Check zero Kotlin `!!` force-unwraps | `grep -rn '!!' app/src/main/java --exclude-dir=build \|\| echo "ZERO_FORCE_UNWRAPS"` | Same |
| Syntax-check Cloud Control Plane & Kill-Switch | `node --check cloud/control-plane/server.mjs cloud/control-plane/lib/*.mjs cloud/spend-killswitch/index.mjs cloud/spend-killswitch/lib/*.mjs` | Same |
| Run all 8 Cloud Control Plane & Kill-Switch tests | `node --test cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs` | Same |
| Run all 80 Android JVM & Robolectric tests (incl. Room `v1→v6` migrations) | `./gradlew :app:testDebugUnitTest` | `gradle :app:testDebugUnitTest` |
| Run Android Lint (Debug) | `./gradlew :app:lintDebug` | `gradle :app:lintDebug` |
| Compile Debug & Release Kotlin | `./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin` | `gradle :app:compileDebugKotlin :app:compileReleaseKotlin` |
| Verify R8 Release Shrinking & ProGuard rules | `./gradlew :app:minifyReleaseWithR8` | `gradle :app:minifyReleaseWithR8` |
| Build Debug APK | `./gradlew :app:assembleDebug` | `gradle :app:assembleDebug` |
| Build Signed Release APK / AAB (requires signing env vars) | `./gradlew :app:assembleRelease :app:bundleRelease` | `gradle :app:assembleRelease` |

---

## Environment & Build Variables

| Variable | Required | Description | Example / Dummy Format |
| --- | --- | --- | --- |
| `KEYSTORE_PATH` | Release signing only | Path to the Android upload keystore (`.jks`) used by `signingConfigs.release`. Defaults to `${rootDir}/my-upload-key.jks`. | `/path/to/upload-keystore.jks` |
| `STORE_PASSWORD` | Release signing only | Keystore password for the release upload keystore. | `change-me-store-password` |
| `KEY_PASSWORD` | Release signing only | Key password for the `upload` key alias inside the release keystore. | `change-me-key-password` |
| `ROBOLECTRIC_OFFLINE_DIR` | Optional | Directory containing pre-cached Robolectric `android-all-instrumented` jars for offline/air-gapped JVM test execution. | `/opt/robolectric-cache/16-robolectric-13921718-i7` |
| `GCP_PROJECT_ID` | Cloud deployment | Target Google Cloud project ID for Cloud Run control plane and kill-switch. | `pulsenet-india-prod` |
| `GCP_REGION` | Cloud deployment | Google Cloud deployment region (default `asia-south1`, Mumbai). | `asia-south1` |
| `PULSENET_BILLING_SIGNING_SECRET` | Cloud deployment | 256-bit Secret Manager key used by `/v1/billing/verify` to sign authoritative verification replies. | `replace-with-256bit-secret-from-secret-manager` |
| `PLAY_RTDN_WEBHOOK_TOKEN` | Cloud deployment | Bearer token verifying Google Play Pub/Sub push requests to `/v1/billing/rtdn`. | `replace-with-pubsub-push-bearer-token` |
| `PULSENET_DEVICE_PROVISION_TOKEN` | Cloud deployment | Bearer token authorizing `POST /v1/devices/register` to register 256-bit per-device HMAC keys. | `replace-with-device-provisioning-bearer-token` |
| `PULSENET_REQUIRE_REGISTERED_KEYS` | Cloud deployment | Enforces server-side registered device keys on all signed sync/verify routes (defaults to `true`). | `true` |
| `FIRESTORE_COLLECTION` | Kill-switch persistence | Firestore collection storing kill-switch velocity alert state across cold starts. | `pulsenet_killswitch_state` |
| `KILL_SWITCH_ARMED` | Kill-switch optional | Set to `true` **only** on sandbox/non-critical projects to allow automated billing unlink; defaults to `false` (dry-run). | `false` |

---

## License

Released under the [MIT License](LICENSE).
