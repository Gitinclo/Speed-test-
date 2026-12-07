# PulseNet — Android Internet Speed Test & Network Diagnostics

> **Last Updated:** `04/12/2026` (RAM/ROM Play Vitals, Room v7 Integrations Engine & 525-File Docs Refresh: `2026-12-06` — see [AUDIT_REPORT.md](AUDIT_REPORT.md), [AGENTS.md](AGENTS.md), [CHANGELOG.md](CHANGELOG.md), and [docs/README.md](docs/README.md))  
> **Application ID:** `com.aistudio.pulsenet.kxwrmq` (`namespace = "com.example"` — see pre-Play-Console rename guide in [docs/INCIDENT_RESPONSE_RUNBOOK.md](docs/INCIDENT_RESPONSE_RUNBOOK.md))  
> **Build Toolchain:** JDK `21.0.13.1` • Gradle `9.3.1` • AGP `9.1.1` • Kotlin `2.4.21` • KSP `2.3.5` • Java Bytecode `11` • Android SDK `compileSdk 36.1` / `targetSdk 36` / `minSdk 26` • R8 Full Mode (`7.0 MB` single release `classes.dex`) • Node.js `20` (Cloud Control Plane & Kill-Switch)  
> **Core Libraries:** Jetpack Compose BOM `2024.09.00` • Navigation Compose `2.8.9` • Room `2.7.0` (`v7`) • WorkManager `2.10.0` • DataStore `1.1.7` • OkHttp `4.10.0` • Kotlinx Serialization `1.8.0` (Moshi & `kotlin-reflect` removed) • Google Play Billing `7.1.1` (recurring subscriptions only) • Firebase AI Logic (`Firebase BOM 35.1.0`) • Kotlinx Coroutines `1.10.2` • Robolectric `4.16.1`

PulseNet is a native Kotlin & Jetpack Compose Android network telemetry application paired with a deployable Google Cloud India (`asia-south1`) control plane, Firestore-backed multi-replica persistence, declarative Terraform IaC, and a serverless spend kill-switch. It delivers multi-stream bandwidth measurement, idle/loaded latency (Bufferbloat A+–F), 1-stream vs. multi-stream comparison, deep LAN/WAN/Dual-Stack diagnostics, live RAM & ROM Android Vitals monitoring, Firebase AI Copilot diagnostics, High-Security Integrations with hash-chained audit logging, privacy-redacted exports, signed multi-device sync, India GST/RBI ₹15,000 cloud cost readiness, and recurring-only Play Billing subscription guardrails.

---

## Implemented vs. Planned Specifications

| Area | Status | Notes |
| --- | --- | --- |
| Multi-stream HTTP/2 & HTTP/1.1 speed engine (`SpeedTestEngine.kt`, `LatencyTracker.kt`) | **Implemented** | Decimal Mbps (`1,000,000` bps), TCP slow-start warm-up trimming, `Accept-Encoding: identity`, rotating non-compressible upload pool (`RotatingPayloadPool.kt`), isolated 1-stream OkHttp pool, centralized `MeasurementConfig`, and `HardwareTuningProfile` presets. |
| Loaded latency / Bufferbloat (A+–F), RFC 3550 jitter, MOS, Layer-7 readiness | **Implemented** | Measured concurrently during active download/upload phases and persisted in Room. |
| RAM, ROM & Play Feb 2027 Vitals Optimization Engine (`MemoryAndStorageOptimizer.kt`) | **Implemented** | R8 Full Mode + optimized resource shrinking + Moshi/`kotlin-reflect` removal + narrowed Play Billing ProGuard keep rules (`7.0 MB` single release `classes.dex`), 16 KB page alignment (`useLegacyPackaging = false`), deduplicated `PulseNetApplication.onTrimMemory`, `Mutex`-serialized Room WAL `TRUNCATE` compaction, `8 MB / 15 file` share-cache LRU pruning, zero-bitmap Compose Canvas empty state, `RGB_565` bitmap downscaling with `finally` `recycle()`, live Diagnostics Module 8 Vitals card, and automated RAM/ROM tests (zero LeakCanary bloat). |
| Custom server SSRF, DNS rebinding, redirect & raw-socket protection | **Implemented** | `CustomEndpointValidator.kt` (`SafePublicEndpointDns`, `SafePublicEndpointInterceptor`) + `followSslRedirects(false)` block loopback, RFC 1918, CGNAT `100.64/10`, link-local/metadata `169.254/16`, IPv6 ULA/link-local, obfuscated numeric IPs, HTTPS→HTTP downgrades, and cross-host redirects. `NetworkDiagnosticsEngine.kt` filters dual-stack raw TCP socket IPs before connecting. |
| Room local telemetry DB (`v1`–`v7`), indices, ledgers & schema export | **Implemented** | Forward-only migrations `MIGRATION_1_2`..`MIGRATION_6_7`, `speed_test_records`, `network_health_logs`, append-only `billing_audit_ledger`, and hash-chained `integration_audit_ledger`, `exportSchema = true` (`app/schemas/` `6.json`, `7.json`), verified by Robolectric migration tests. |
| High-Security Software Integrations & Firebase AI Copilot | **Implemented** | Signed webhook/automation integrations with hash-chained audit logging, plus Firebase AI Logic (`Firebase.ai`) network copilot and vision diagnostics with default-on PII redaction. |
| Typed domain errors & zero force-unwraps | **Implemented** | Sealed `NetworkDiagnosticError` and `BillingEntitlementError` in `DomainErrorsAndConfig.kt`; `0` `!!` force-unwraps across `app/src/main/java` (enforced by CI). |
| Background WorkManager checks & safeguards | **Implemented** | `ScheduledSpeedWorker.kt`, `NetworkMonitorWorker.kt`, `SubscriptionExpirationWorker.kt` with Wi-Fi-only, battery-not-low, charging, and monthly data-cap guards. |
| Privacy redaction & native exports (PNG, JSON, CSV, Signed ISP PDF) | **Implemented** | Default-on SSID hashing (`SSID#...`) & IP/email scrubbing via `PiiRedactor.kt` across all `FileProvider` exports; HMAC-SHA256 digest in ISP PDF via `TelemetryIntegritySigner.kt`. |
| Recurring-Only Subscriptions & Play Billing 7.1.1 | **Implemented (On-Device + Control Plane)** | Strictly recurring subscriptions only (Lifetime Pass permanently removed), 9-state lifecycle machine (`SubscriptionModels.kt`), monotonic ordering, idempotency deduplication, append-only Room `billing_audit_ledger`, `BuildConfig.DEBUG`-only local preview isolation, 64-hex server signature validation on Android, plus Cloud Run `/v1/billing/rtdn` (Google OIDC `RS256` JWT) & `/v1/billing/verify`. |
| Cloud Control Plane (`asia-south1`), Firestore Persistence, IaC, CD & Spend Kill-Switch | **Implemented (Client + Deployable GCP Kit)** | Hardened HTTPS-only Android sync client (`CloudControlPlaneClient.kt`), zero-dependency Cloud Run API (`cloud/control-plane/`) with typed-array ring-slab rate limiting (`slabRingLimiter.mjs`), `/v1/runtime/footprint`, fail-closed production startup, `FirestoreRestControlPlaneStore`, Google Pub/Sub OIDC verification (`oidc.mjs`), OpenAPI 3.1 contract (`docs/openapi.yaml`), Terraform IaC (`infra/terraform/`), `.github/workflows/cloud-cd.yml`, and Firestore-backed `stopBilling` kill-switch (`cloud/spend-killswitch/`). |
| High-Density Single-Core Edge Lab & Rust `IPv6 AnyIP` / `AF_XDP` Module | **Implemented (Android Lab + Optional Rust Crate)** | Interactive **Kernel vs. Userspace Socket Lab** (10K–16M endpoints) and live **Multi-Connection Concurrency Sweep** (1–32 streams) inside Android Diagnostics; optional zero-dependency Rust edge server (`cloud/edge-rust/`); India Cloud Run vs. bare-metal cost blueprint (`docs/HIGH_DENSITY_EDGE_AND_COST_BLUEPRINT.md`). |
| Complete Engineering Documentation Suite, Templates & CI Gates | **Implemented** | 509 tailored Markdown specs across 12 PulseNet domains (`docs/01-measurement-physics/`–`docs/12-runbooks-adrs/`), preserved 25-domain reference library (`docs/01_core_and_architecture/`–`docs/25_product_strategy_and_monetization/`), 5 Issue + 2 PR templates, 11 GitHub Actions workflows, `pulsenet_speedtest_docs_manifest.md`, and `scripts/organize_speedtest_docs.sh`. |
| Live remote GCP deployment, Play Console linking & physical lab calibration | **External Ops (`docs/`)** | Ready-to-deploy Terraform IaC, CD workflows, Rust bare-metal setup scripts, and runbooks are in-repo; live GCP billing/Secret Manager population, Play Console RTDN onboarding, pre-Play package rename, `cargo test`, and physical `iperf3`/`tc netem` tests execute outside the repo. |

---

## Project Architecture Map

```text
.
├── .github/
│   ├── ISSUE_TEMPLATE/                             # 5 telemetry-structured issue forms (accuracy, bufferbloat, outage, RAM/ROM Vitals, ISP throttling)
│   ├── PULL_REQUEST_TEMPLATE/                      # 2 mandatory PR checklists (protocol/math change, memory/DEX optimization)
│   └── workflows/                                  # 11 CI/CD workflows (android-ci, cloud-cd, r8_dex_and_apk_size_gate, 16kb_page_alignment_check, netem, unit/robolectric, play_internal, schema_lint, markdown_link, sbom, nightly_soak)
├── pulsenet_speedtest_docs_manifest.md             # Canonical pruning audit (47 RPG files) & 525-file documentation/automation manifest
├── scripts/
│   └── organize_speedtest_docs.sh                  # Idempotent Bash cleanup & scaffolding script (--dry-run supported)
├── AUDIT_REPORT.md                                 # Full-stack 7-domain engineering audit report, scores, and verified command logs
├── AGENTS.md                                       # Contributor & AI coding agent invariants, module map, and CLI gates
├── CHANGELOG.md                                    # Release history & hardening changelog
├── SECURITY.md                                     # Vulnerability disclosure policy & implemented security controls
├── infra/
│   └── terraform/                                  # Declarative GCP asia-south1 IaC (isolated SAs, Secret Manager, Firestore index, Cloud Run v2, Pub/Sub, INR budget)
├── cloud/
│   ├── control-plane/                              # Zero-dependency Node 20 GCP Cloud Run (asia-south1) control plane + tests
│   ├── edge-rust/                                  # Optional standalone single-core Rust speed-test edge server & IPv6 AnyIP / AF_XDP blueprint
│   └── spend-killswitch/                           # Zero-dependency GCP Pub/Sub stopBilling kill-switch + Firestore cold-start velocity store + tests
├── app/
│   ├── build.gradle.kts                            # Android config, R8 Full Mode shrinking, 16 KB JNI packaging, KSP room.schemaLocation, verifyReleaseSigningEnv
│   ├── proguard-rules.pro                          # Tightened R8 keep rules (Serialization, Room, WorkManager, ProxyBillingActivity only, OkHttp)
│   ├── schemas/
│   │   └── com.example.data.local.PulseNetDatabase/
│   │       ├── 6.json                              # Exported Room v6 schema snapshot
│   │       └── 7.json                              # Exported Room v7 schema snapshot (+ integration_audit_ledger)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml                 # allowBackup="false", networkSecurityConfig, FileProvider, least-privilege perms
│       │   ├── res/xml/                            # network_security_config.xml, backup_rules.xml, data_extraction_rules.xml
│       │   └── java/com/example/
│       │       ├── MainActivity.kt                 # Single-activity Compose entry point (trim callbacks centralized in PulseNetApplication)
│       │       ├── PulseNetApplication.kt          # AppContainer DI graph, worker bootstrap & process-wide onTrimMemory hook
│       │       ├── data/
│       │       │   ├── ai/                         # Firebase AI Logic (PulseNetGeminiRepository.kt) & RGB_565 BitmapDownscaler.kt
│       │       │   ├── cloud/                      # HTTPS-only HMAC-signed CloudControlPlaneClient.kt & CloudSyncPreferencesRepository.kt
│       │       │   ├── export/                     # SpeedTestShareExporter.kt (PNG/JSON/CSV) & IspEvidencePdfExporter.kt
│       │       │   ├── local/                      # PulseNetDatabase.kt (v7, MIGRATION_1_2..6_7), entities, DAOs & DataStore SettingsRepository
│       │       │   ├── network/                    # SpeedTestEngine.kt, LatencyTracker.kt, RotatingPayloadPool.kt, ConnectivityMonitor.kt, NetworkDiagnosticsEngine.kt
│       │       │   ├── subscription/               # Recurring-only SubscriptionRepository.kt, PlayBillingClientManager.kt, GuardrailQuotaRepository.kt
│       │       │   └── system/                     # MemoryAndStorageOptimizer.kt (Mutex WAL compaction, LRU cache prune, PSS/ROM Vitals)
│       │       ├── domain/                         # cloud/, diagnostics/ (incl. MemoryAndStorageModels.kt), math/, model/, security/, subscription/
│       │       ├── ui/                             # PulseNetApp.kt, components/ (incl. MemoryAndStorageVitalsCard.kt), navigation/, screens/, theme/, viewmodel/
│       │       └── worker/                         # BackgroundMonitorScheduler.kt, NetworkMonitorWorker.kt, ScheduledSpeedWorker.kt, SubscriptionExpirationWorker.kt
│       └── test/java/com/example/                  # 19 JVM & Robolectric test suites (121 tests: math, engine, UI, cold-start, RAM/ROM Vitals, integrations, Room v1->v7)
├── docs/
│   ├── README.md                                   # Master Documentation Index unifying both the 12-domain PulseNet suite and 25-domain reference library
│   ├── 01-measurement-physics/                     # 50 tailored specs (decimal Mbps, BDP, warm-up trimming, payload entropy, ITU-T Y.1540)
│   ├── 02-latency-jitter-bufferbloat/              # 45 tailored specs (idle/loaded RTT, Bufferbloat A+–F, RFC 3550 jitter, MOS, AQM)
│   ├── 03-network-protocols/                       # 45 tailored specs (HTTP/2, QUIC, dual-stack IPv4/IPv6, Happy Eyeballs, TLS 1.3, OkHttp)
│   ├── 04-server-infrastructure/                   # 45 tailored specs (Anycast, BGP/ASN, slab rate limiter, Linux sysctl/XDP, asia-south1 PoPs)
│   ├── 05-android-client-architecture/             # 45 tailored specs (Compose MVI, Canvas gauges, Room v7, WorkManager, Play Billing ledgers)
│   ├── 06-ram-rom-vitals/                          # 45 tailored specs (Play Feb 2027 memory policy, R8 7.0 MB DEX, 16 KB alignment, WAL compaction)
│   ├── 07-radio-isp-diagnostics/                   # 45 tailored specs (ISP throttling, FCC/TRAI, Wi-Fi 7, 5G NR SA/NSA, AI Copilot, ISP PDF)
│   ├── 08-telemetry-open-data/                     # 40 tailored specs (canonical schemas, PII redaction, signed sync, webhooks/Prometheus/MQTT)
│   ├── 09-ui-ux-visualization/                     # 40 tailored specs (Obsidian M3 theme, WCAG AAA, logarithmic Canvas gauge, TalkBack, foldables)
│   ├── 10-calibration-qa-lab/                      # 45 tailored specs (tc netem, iperf3 parity, Room v1–v7 tests, 4 GB RAM soak, R8 QA)
│   ├── 11-security-play-compliance/                # 40 tailored specs (Play Data Safety, SDK 36, SSRF, HMAC/nonce, DPDP 2023, GDPR)
│   ├── 12-runbooks-adrs/                           # 24 tailored specs (ADR-0002..0010 & RUNBOOK-01..15)
│   ├── 01_core_and_architecture/ ... 25_product_strategy_and_monetization/ # Preserved 25-domain reference library (500 specs)
│   ├── reference/                                  # Preserved diagnostic runbooks & Android API 26–36 platform notes
│   ├── openapi.yaml                                # OpenAPI 3.1.0 contract for Cloud Control Plane API
│   ├── CLOUD_BILLING_INDIA_RUNBOOK.md              # Step-by-step GCP India (asia-south1), 3-profile GST & RBI 2026 e-mandate setup guide
│   ├── HIGH_DENSITY_EDGE_AND_COST_BLUEPRINT.md     # India Cloud Run vs. bare-metal Rust IPv6 AnyIP / AF_XDP scaling & INR cost blueprint
│   ├── INCIDENT_RESPONSE_RUNBOOK.md                # Cloud Run rollback, secret rotation, kill-switch recovery, RTDN recovery & pre-Play rename checklist
│   ├── POST_QUANTUM_ENCRYPTION_AUDIT_AND_MIGRATION.md # Post-quantum cryptography audit & migration strategy
│   ├── PROTOCOL_DIAGNOSTICS_POWER_AND_CLOUD_CACHING.md # Protocol diagnostics, power budgets & cloud caching reference
│   └── PULSENET_SPECIFICATION.md                   # Standalone PulseNet master technical specification
├── gradle/libs.versions.toml                       # Centralized Gradle Version Catalog
├── build.gradle.kts                                # Root Gradle build script
├── settings.gradle.kts                             # Gradle module & repository config
├── gradle.properties                               # JVM heap, R8 Full Mode & optimized resource shrinking flags
├── .env.example                                    # Secrets plugin template (no live secrets)
└── LICENSE                                         # MIT License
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

### RAM, ROM & Play Vitals Guardrails
- **R8 Full Mode & DEX Budget:** `android.enableR8.fullMode=true`, `android.r8.optimizedResourceShrinking=true`, `resourceConfigurations += listOf("en")`, zero Moshi / `kotlin-reflect` (migrated to `kotlinx.serialization 1.8.0`), and narrowed Play Billing ProGuard keep rules (`ProxyBillingActivity`, `ProxyBillingActivityV2`) produce a verified **7.0 MB** single release `classes.dex`.
- **16 KB Alignment & Zero-Bitmap UI:** `packaging.jniLibs.useLegacyPackaging = false` ensures 16 KB page-size Play compliance; gauges, charts, and empty states render via Compose `Canvas`, while vision bitmaps downscale to `RGB_565` and invoke `recycle()` in `finally`.
- **Automated RAM Trim & ROM Compaction:** `PulseNetApplication.onTrimMemory` (deduplicated from `MainActivity`) evicts idle OkHttp pools and delegates Room WAL `PRAGMA wal_checkpoint(TRUNCATE)` + `PRAGMA optimize` + 500-row health log retention + `8 MB / 15 file` share-cache LRU pruning to `MemoryAndStorageOptimizer` serialized by `maintenanceMutex`.

### Security, Privacy, Cloud & Billing Guardrails
- **Custom Server SSRF, Redirect & Raw-Socket Protection:** `CustomEndpointValidator` + `SafePublicEndpointDns` + `SafePublicEndpointInterceptor` + `followSslRedirects(false)` reject non-HTTP(S) schemes, embedded credentials, loopback, RFC 1918 private LANs, CGNAT (`100.64.0.0/10`), link-local/cloud metadata (`169.254.0.0/16`), IPv6 ULA/link-local, IPv4-mapped IPv6, obfuscated numeric/hex IPs, `.local`/`.internal` suffixes, DNS rebinding to private IPs, HTTPS→HTTP scheme downgrades, and cross-host 3xx redirects.
- **Fail-Closed Control Plane & Multi-Replica Firestore Persistence:** `cloud/control-plane/` fails closed at startup in `NODE_ENV=production` if required secrets are missing and uses `FirestoreRestControlPlaneStore` across Cloud Run replicas.
- **Google Pub/Sub Push OIDC & Recurring-Only Play Billing:** `POST /v1/billing/rtdn` verifies Google-signed `RS256` OIDC JWTs (`lib/oidc.mjs`), Play `packageName`, recurring-only SKU allowlists (Lifetime Pass permanently blocked), and `messageId` deduplication. Android validates `BillingVerifyResponse.serverSignatureHex` (`^[a-f0-9]{64}$`).
- **Backup, Privacy & Debug-Only Preview:** `android:allowBackup="false"`, `network_security_config.xml` (`cleartextTrafficPermitted="false"`), default-on `redactSensitiveExports = true`, and `BuildConfig.DEBUG`-only local entitlement preview isolation.
- **Room Forward-Only Migrations (`v1`–`v7`):** Never modify applied migrations (`MIGRATION_1_2` through `MIGRATION_6_7`). Always bump the DB version, add a new forward migration, commit the exported JSON schema in `app/schemas/`, and extend `PulseNetHardeningAndMigrationTest.kt`.
- **Protected Build Configs:** Never commit keystores, real passwords, or `local.properties`. Preserve `signingConfigs` in `app/build.gradle.kts` and keep `isMinifyEnabled = true` / `isShrinkResources = true` on `release`.

---

## Zero-Friction Setup & CLI Commands

> **Prerequisites:** JDK 21, Android SDK with API 36 (`compileSdk 36.1`), and Node.js 20+ (for `cloud/` tests). Do not commit `local.properties`.

| Task | Command (Local / GitHub CI) | Command (AI Studio Container) |
| --- | --- | --- |
| Dry-run documentation manifest & RPG pruning audit | `bash scripts/organize_speedtest_docs.sh --dry-run` | Same |
| Check zero Kotlin `!!` force-unwraps | `grep -rn '!!' app/src/main/java --exclude-dir=build \|\| echo "ZERO_FORCE_UNWRAPS"` | Same |
| Syntax-check Cloud Control Plane & Kill-Switch | `node --check cloud/control-plane/server.mjs cloud/control-plane/lib/*.mjs cloud/spend-killswitch/index.mjs cloud/spend-killswitch/lib/*.mjs` | Same |
| Run all Cloud Control Plane & Kill-Switch tests with coverage | `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs` | Same |
| Run all 121 Android JVM & Robolectric tests (Room `v1→v7`, RAM/ROM Vitals, Cold-Start) | `./gradlew :app:testDebugUnitTest --console=plain` | `gradle :app:testDebugUnitTest --console=plain` |
| Run Android Lint (Debug) | `./gradlew :app:lintDebug --console=plain` | `gradle :app:lintDebug --console=plain` |
| Compile Debug & Release Kotlin | `./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin --console=plain` | `gradle :app:compileDebugKotlin :app:compileReleaseKotlin --console=plain` |
| Verify R8 Full Mode Release Shrinking & DEX Size (`7.0 MB`) | `./gradlew :app:minifyReleaseWithR8 --console=plain && du -ch app/build/intermediates/dex/release/minifyReleaseWithR8/*.dex` | `gradle :app:minifyReleaseWithR8 --console=plain && du -ch app/build/intermediates/dex/release/minifyReleaseWithR8/*.dex` |
| Preflight-check Release Signing Env Vars | `./gradlew :app:verifyReleaseSigningEnv --console=plain` | `gradle :app:verifyReleaseSigningEnv --console=plain` |
| Build Debug APK | `./gradlew :app:assembleDebug --console=plain` | `gradle :app:assembleDebug --console=plain` |
| Build Signed Release APK / AAB (requires signing env vars) | `./gradlew :app:assembleRelease :app:bundleRelease --console=plain` | `gradle :app:assembleRelease :app:bundleRelease --console=plain` |

---

## Environment & Build Variables

| Variable | Required | Description | Example / Dummy Format |
| --- | --- | --- | --- |
| `KEYSTORE_PATH` | Release signing only | Path to the Android upload keystore (`.jks`) used by `signingConfigs.release` and `verifyReleaseSigningEnv`. Defaults to `${rootDir}/my-upload-key.jks`. | `/path/to/upload-keystore.jks` |
| `STORE_PASSWORD` | Release signing only | Keystore password for the release upload keystore. | `change-me-store-password` |
| `KEY_PASSWORD` | Release signing only | Key password for the `upload` key alias inside the release keystore. | `change-me-key-password` |
| `ROBOLECTRIC_OFFLINE_DIR` | Optional | Directory containing pre-cached Robolectric `android-all-instrumented` jars for offline/air-gapped JVM test execution. | `/opt/robolectric-cache/16-robolectric-13921718-i7` |
| `NODE_ENV` | Cloud deployment | Runtime mode (`production` enforces fail-closed secret validation at startup). | `production` |
| `GCP_PROJECT_ID` | Cloud deployment | Target Google Cloud project ID for Cloud Run control plane, Firestore REST persistence, and kill-switch. | `pulsenet-india-prod` |
| `GCP_REGION` | Cloud deployment | Google Cloud deployment region (default `asia-south1`, Mumbai). | `asia-south1` |
| `PULSENET_CONTROL_PLANE_STORAGE` | Cloud deployment | Storage adapter selector (`firestore`, `memory`, or `auto` — defaults to `firestore` when `GCP_PROJECT_ID` is set in production). | `firestore` |
| `FIRESTORE_COLLECTION_PREFIX` | Cloud deployment | Firestore collection prefix for control-plane device keys, replay nonces, telemetry, RTDN dedup, and entitlements. | `pulsenet_cp` |
| `PULSENET_BILLING_SIGNING_SECRET` | Cloud deployment | 256-bit (≥32 char) Secret Manager key used by `/v1/billing/verify` to sign authoritative verification replies. | `replace-with-256bit-secret-from-secret-manager` |
| `PULSENET_DEVICE_PROVISION_TOKEN` | Cloud deployment | Bearer token (≥24 chars) authorizing `POST /v1/devices/register` to register 256-bit per-device HMAC keys. | `replace-with-device-provisioning-bearer-token` |
| `PULSENET_REQUIRE_REGISTERED_KEYS` | Cloud deployment | Enforces server-side registered device keys on all signed sync/verify routes (defaults to `true`). | `true` |
| `PLAY_RTDN_OIDC_AUDIENCE` | Cloud deployment | Expected Google Pub/Sub Push OIDC JWT audience (`aud`) URL for `POST /v1/billing/rtdn`. | `https://pulsenet-control-plane-xyz.a.run.app/v1/billing/rtdn` |
| `PLAY_RTDN_OIDC_EMAIL` | Optional (Recommended) | Expected Pub/Sub push service account email inside verified Google OIDC JWTs. | `pubsub-rtdn-invoker@pulsenet-india-prod.iam.gserviceaccount.com` |
| `PLAY_RTDN_WEBHOOK_TOKEN` | Fallback / Dev | Optional fallback bearer token for `POST /v1/billing/rtdn` when not using Google OIDC Push auth. | `replace-with-pubsub-push-bearer-token` |
| `PULSENET_ALLOWED_PACKAGE_NAME` | Cloud deployment | Expected Android `packageName` enforced on incoming Play RTDN notifications. | `com.aistudio.pulsenet.kxwrmq` |
| `PULSENET_ALLOW_DEV_EPHEMERAL_SECRETS` | Local dev only | Must remain unset/`false` in production; allows local ephemeral startup without secrets during local smoke tests. | `false` |
| `FIRESTORE_COLLECTION` | Kill-switch persistence | Firestore collection storing kill-switch velocity alert state across cold starts. | `pulsenet_killswitch_state` |
| `KILL_SWITCH_ARMED` | Kill-switch optional | Set to `true` **only** on sandbox/non-critical projects to allow automated billing unlink; defaults to `false` (dry-run). | `false` |

---

## License

Released under the [MIT License](LICENSE).
