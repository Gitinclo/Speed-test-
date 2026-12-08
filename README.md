# PulseNet — Android Internet Speed Test & Network Diagnostics

> **Last Updated:** `04/12/2026` (Verification & Audit Reconciliation: `2026-12-07` — see [AUDIT_REPORT.md](AUDIT_REPORT.md), [AGENTS.md](AGENTS.md), [CHANGELOG.md](CHANGELOG.md), and [docs/README.md](docs/README.md))  
> **Application ID:** `com.aistudio.pulsenet.kxwrmq` (`namespace = "com.example"` — preserved for AI Studio preview compatibility; see pre-Play-Console rename & Firebase separation checklist in [docs/INCIDENT_RESPONSE_RUNBOOK.md](docs/INCIDENT_RESPONSE_RUNBOOK.md))  
> **Build Toolchain:** JDK `21.0.13.1` • Gradle `9.3.1` • AGP `9.1.1` • Kotlin `2.4.21` • KSP `2.3.5` • Java Bytecode `11` • Android SDK `compileSdk 36.1` / `targetSdk 36` / `minSdk 26` • R8 Full Mode (`7.1 MB` single release `classes.dex`) • Node.js `20+` (Cloud Control Plane & Kill-Switch)  
> **Core Libraries:** Jetpack Compose BOM `2024.09.00` • Navigation Compose `2.8.9` • Room `2.7.0` (`v8`) • WorkManager `2.10.0` • DataStore `1.1.7` • OkHttp `4.10.0` • Kotlinx Serialization `1.8.0` (Moshi & `kotlin-reflect` removed) • Google Play Billing `7.1.1` (recurring subscriptions only) • Firebase AI Logic & Firestore (`Firebase BOM 35.1.0`) • Kotlinx Coroutines `1.10.2` • Robolectric `4.16.1`

PulseNet is a native Kotlin & Jetpack Compose Android network telemetry application paired with a deployable Google Cloud India (`asia-south1`) control plane, multi-adapter persistence (Firestore REST & PostgreSQL / Cloud SQL), declarative Terraform IaC, and a serverless spend kill-switch. It delivers multi-stream bandwidth measurement, idle/loaded latency (Bufferbloat A+–F), 1-stream vs. multi-stream comparison, deep LAN/WAN/Dual-Stack diagnostics, a Room-backed **Last Session** dashboard summary widget, a **Sort, Score & Decide** network rubric engine, live RAM & ROM Vitals monitoring, Firebase AI Copilot diagnostics, hash-chained integration audit logging, privacy-redacted exports, signed multi-device sync, India GST/RBI ₹15,000 cloud cost readiness, and recurring-only Play Billing subscription guardrails.

---

## Verification Status Matrix (Verified vs. External Prerequisites)

> **Status Legend:**
> - **Verified (Local Gate)** — Compiled, linted, and executed in this checkout (`143` Android JVM/Robolectric tests across `23` suites, `28` Node.js tests at `91.00%` line coverage with LCOV export, `lintDebug`, `minifyReleaseWithR8`, `assembleDebug`, plus automated `scripts/verify_repo_consistency.mjs`, Google Play Policy, and Terraform observability hygiene gates).
> - **Implemented (Offline-Tested)** — Code, rules, and IaC exist and pass offline/in-memory/mock tests; requires live cloud/Play environment to verify end-to-end.
> - **External Prerequisite** — Cannot execute inside an offline container; requires live GCP/Play Console provisioning, Cargo toolchain, or physical Android hardware.

| Area | Verification Status | Evidence & Notes |
| --- | --- | --- |
| Multi-stream HTTP/2 & HTTP/1.1 speed engine (`SpeedTestEngine.kt`, `LatencyTracker.kt`) | **Verified (Local Gate)** | Decimal Mbps (`1,000,000` bps), TCP slow-start warm-up trimming, `Accept-Encoding: identity`, rotating non-compressible upload pool (`RotatingPayloadPool.kt`), isolated 1-stream OkHttp pool, centralized `MeasurementConfig`, and `HardwareTuningProfile` presets. |
| Loaded latency / Bufferbloat (A+–F), RFC 3550 jitter, MOS, Layer-7 readiness | **Verified (Local Gate)** | Measured concurrently during active download/upload phases and persisted in Room `v8`. |
| Last Session Dashboard Summary Widget (`LastSessionSummaryWidget.kt`) | **Verified (Local Gate)** | Live Room-backed dashboard card combining latest `speed_test_records` throughput/latency metrics with `network_health_logs` uptime percentage, continuous online streak, segmented probe timeline, and empty-state actions. |
| Sort, Score & Decide Engine (`CalibratedRubricEvaluator.kt`, `decisionEngine.mjs`) | **Verified (Local Gate)** | Deterministic `0–100` rubric score, `S`–`F` tier badge, Yes/No readiness verdicts (Gaming, Calls, 4K), SLA dispute triage, Room `v8` `test_decision_evaluations` persistence, and History sort/filter controls; optional Gemini structured scoring via Firebase AI Logic with explicit AI advisory disclosure. |
| RAM, ROM & Play Feb 2027 Vitals Engine (`MemoryAndStorageOptimizer.kt`) | **Verified (Local Gate)** | R8 Full Mode + optimized resource shrinking (`7.1 MB` single release `classes.dex`), 16 KB JNI packaging (`useLegacyPackaging = false`), deduplicated `PulseNetApplication.onTrimMemory`, `Mutex`-serialized Room WAL compaction, `8 MB / 15 file` share-cache LRU pruning, and `RGB_565` bitmap downscaling with `finally` `recycle()`. |
| Custom server SSRF, DNS rebinding, redirect & raw-socket protection | **Verified (Local Gate)** | `CustomEndpointValidator.kt` (`SafePublicEndpointDns`, `SafePublicEndpointInterceptor`) + `followSslRedirects(false)` block loopback, RFC 1918, CGNAT `100.64/10`, link-local/metadata `169.254/16`, IPv6 ULA/link-local, obfuscated numeric IPs, HTTPS→HTTP downgrades, and cross-host redirects. |
| Room local telemetry DB (`v1`–`v8`), migrations & schema snapshot | **Verified (Local Gate)** | Forward-only migrations `MIGRATION_1_2`..`MIGRATION_7_8` across 5 tables (`speed_test_records`, `network_health_logs`, `billing_audit_ledger`, `integration_audit_ledger`, `test_decision_evaluations`). Automated Robolectric migration tests cover `v1→v8`, `v2→v8`, `v3→v8`, `v4→v8`, `v5→v8`, direct `v6→v8` (`MIGRATION_6_7`), and `v7→v8`. Current exported snapshot on disk: `8.json` (historical `1.json`–`7.json` not archived); CI verifies `8.json` (and its JSON `database.version`) *after* Gradle/KSP runs. |
| Release Firebase Fail-Closed Gate & Debug-Only App Check Isolation | **Verified (Local Gate)** | `firebase-appcheck-debug` is scoped strictly to `debugImplementation` with variant-isolated `src/debug` vs `src/release` `VariantAppCheckInstaller.kt` (zero debug App Check classes in release builds). `verifyReleaseFirebaseConfig` (attached to `assembleRelease` & `bundleRelease` alongside `verifyReleaseSigningEnv`) blocks release packaging if real, non-placeholder, package-matched `google-services.json` is absent. |
| Play Store Launch Compliance, Privacy & In-App Data Deletion (`PrivacyAndDataSafetyPanel.kt`, `docs/PLAY_STORE_LAUNCH_GUIDE.md`) | **Verified (Local Gate)** | Expandable in-app Google Play Data Safety summary, two-step **Delete My Data** flow (wiping local Room/share cache, Firebase PDF Cloud Vault via `deleteAllUserReports`, and Cloud Control Plane via signed `DELETE /v1/devices/data`), **App Info & Legal** card, prominent pre-permission Location rationale dialog, recurring Google Play subscription terms + **Manage in Google Play** deep link, release-gated debug simulators (`BuildConfig.DEBUG`), and Generative AI advisory banners. |
| High-Security Integrations & Firebase AI Copilot | **Implemented (Offline-Tested)** | Signed webhook/automation integrations with hash-chained Room audit ledger; Firebase AI Logic (`Firebase.ai`) network copilot with default-on PII redaction and AI advisory disclosure. Live Gemini & App Check enforcement require a live Firebase project. |
| Typed domain errors & zero force-unwraps | **Verified (Local Gate)** | Sealed `NetworkDiagnosticError` and `BillingEntitlementError`; `0` Kotlin `!!` force-unwraps across `app/src/main/java` (enforced by CI). |
| Background WorkManager checks & privacy-redacted exports | **Verified (Local Gate)** | `ScheduledSpeedWorker.kt`, `NetworkMonitorWorker.kt`, `SubscriptionExpirationWorker.kt` with Wi-Fi-only, battery, and byte-cap guards; default-on `redactSensitiveExports = true` across PNG, JSON, CSV, and HMAC-signed ISP PDF exports. |
| Recurring-Only Subscriptions & Play Billing 7.1.1 | **Implemented (Offline-Tested)** | Strictly recurring subscriptions only (Lifetime Pass permanently removed), 9-state lifecycle machine, append-only Room `billing_audit_ledger`, `BuildConfig.DEBUG`-only local preview & guardrail simulator isolation, Google Play auto-renewal terms & management link, 64-hex server signature check, plus Cloud Run `/v1/billing/rtdn` (Google OIDC `RS256` JWT) & `/v1/billing/verify`. Live Play Console RTDN sandbox verification is external. |
| Cloud Control Plane (`asia-south1`), Firestore/PostgreSQL Adapters, Kill-Switch & Observability | **Implemented (Offline-Tested)** | Zero-dependency Node 20 Cloud Run API (`19` documented OpenAPI paths in `docs/openapi.yaml`, incl. HMAC-signed `DELETE /v1/devices/data` & strict security headers `X-Frame-Options: DENY` / `Referrer-Policy: no-referrer`), typed-array ring-slab rate limiting, fail-closed production startup (`PULSENET_DEVICE_PROVISION_TOKEN` `>= 16` chars, `PULSENET_BILLING_SIGNING_SECRET` `>= 32` chars), `FirestoreRestControlPlaneStore`, parameterized `PostgresControlPlaneStore`, Terraform IaC (`infra/terraform/observability.tf` Cloud Monitoring `/healthz` uptime + 5xx + p95 latency alerts + `backend.tf.example`), `docs/OBSERVABILITY_AND_SLO_BASELINE.md`, and Firestore-backed `stopBilling` kill-switch (`28/28` Node tests pass, `91.00%` line coverage, LCOV artifacts uploaded in CI). |
| Firestore Security Rules & Emulator Test Suite (`firestore.rules`, `firestore.test.js`) | **Implemented (CI-Wired)** | Default-deny rules permitting owner-only CRUD & bulk owner deletion on `users/{userId}/pdf_reports/{reportId}` (matching `FirestorePdfVaultRepository.kt` 1-to-1). Lockfile-pinned manifest (`tests/firestore-rules/package.json` + `package-lock.json`) wired into the `firestore-rules` emulator job in `.github/workflows/android-ci.yml` via `npm ci`. |
| CI Supply-Chain Hardening, Consistency Gate & Governance | **Verified (Local Gate)** | All `48/48` `uses:` references across all `11` GitHub Actions workflows pinned to immutable 40-char commit SHAs (`trivy-action@v0.35.0`), automated `scripts/verify_repo_consistency.mjs` (Room/OpenAPI/doc/secret/SHA/paste gate), **Google Play Policy Preflight Gate**, Terraform observability hygiene gate, `.github/CODEOWNERS`, `.github/dependabot.yml`, and `0` leftover files under `public/assets/aistudio/`. |
| Optional Rust Edge Prototype (`cloud/edge-rust/` — Non-Core) | **External / Isolated CI Job** | Optional single-core edge crate (`16-byte ConnSlot`, rotating payload slabs, IPv6 AnyIP) with **5 unit tests** in `cloud/edge-rust/src/lib.rs`, isolated from the Android/Cloud Run production path and executed in a dedicated `rust-edge-optional` job in `.github/workflows/cloud-cd.yml` (`cargo` is not installed in this offline container). |
| Live GCP deployment, Play Console linking, App Check & hardware calibration | **External Prerequisite** | Live `terraform apply`, Secret Manager population, per-variant Firebase `google-services.json`, Play Console Data Safety/RTDN/App Check enforcement, pre-Play package rename, physical `90/120 Hz` Compose profiling, `4 GB` RAM soak, and `iperf3`/`tc netem` accuracy benchmarks execute outside this container. |

---

## Project Architecture Map

```text
.
├── .github/
│   ├── CODEOWNERS                                  # Domain review routing (Security, Android, Room schemas, Cloud, Terraform, CI)
│   ├── dependabot.yml                              # Grouped weekly updates (Gradle minor/patch w/ pinned toolchain ignores, Actions SHAs, Node 20 Docker, npm)
│   ├── ISSUE_TEMPLATE/                             # 5 telemetry-structured issue forms
│   ├── PULL_REQUEST_TEMPLATE/                      # 2 mandatory PR checklists (protocol/math, memory/DEX)
│   └── workflows/                                  # 11 SHA-pinned CI/CD workflows (48/48 SHA-pinned, LCOV artifacts, isolated Rust job, Play Policy & consistency gates)
├── tests/
│   └── firestore-rules/                            # Isolated package.json + package-lock.json for running root firestore.test.js under Firebase Emulator
├── pulsenet_speedtest_docs_manifest.md             # Canonical pruning audit & 525-file documentation/automation manifest
├── scripts/
│   ├── verify_repo_consistency.mjs                 # Automated CI gate verifying Room schemas, OpenAPI parity, doc accuracy, SHA pins, paste hygiene & secrets
│   └── organize_speedtest_docs.sh                  # Idempotent Bash cleanup & scaffolding script (--dry-run supported)
├── AUDIT_REPORT.md                                 # Live-verified 7-domain engineering audit report, command logs & external prerequisites
├── AGENTS.md                                       # Contributor & AI coding agent invariants, module map, and CLI gates
├── CHANGELOG.md                                    # Release history & hardening changelog
├── SECURITY.md                                     # Vulnerability disclosure policy & implemented security controls
├── firestore.rules                                 # Default-deny Firestore rules scoped to users/{userId}/pdf_reports/{reportId}
├── firestore.test.js                               # Firebase Firestore Emulator rules test suite (run via tests/firestore-rules)
├── firebase.json                                   # Firebase emulator config (Firestore port 8085) & dev database binding
├── infra/
│   └── terraform/                                  # Declarative GCP asia-south1 IaC + observability.tf (Cloud Monitoring uptime/5xx/p95 alerts) + backend.tf.example
├── cloud/
│   ├── control-plane/                              # Zero-dependency Node 20 Cloud Run API (19 OpenAPI paths incl. DELETE /v1/devices/data, Firestore & Postgres adapters, 20 tests)
│   ├── edge-rust/                                  # Optional non-core single-core Rust speed-test edge prototype (5 unit tests in src/lib.rs, isolated CI job)
│   └── spend-killswitch/                           # Zero-dependency GCP Pub/Sub stopBilling kill-switch + Firestore cold-start store (8 tests)
├── app/
│   ├── build.gradle.kts                            # Android config, R8 Full Mode, 16 KB JNI packaging, debugImplementation App Check, verifyReleaseSigningEnv & verifyReleaseFirebaseConfig
│   ├── proguard-rules.pro                          # Tightened R8 keep rules (Serialization, Room, WorkManager, ProxyBillingActivity only, OkHttp)
│   ├── schemas/
│   │   └── com.example.data.local.PulseNetDatabase/
│   │       └── 8.json                              # Exported Room v8 schema snapshot (5 tables incl. test_decision_evaluations)
│   └── src/
│       ├── debug/java/com/example/data/ai/         # Debug-only VariantAppCheckInstaller.kt (DebugAppCheckProviderFactory)
│       ├── release/java/com/example/data/ai/       # Release-only VariantAppCheckInstaller.kt (RecaptchaAppCheckProviderFactory only; zero debug SDK)
│       ├── main/
│       │   ├── AndroidManifest.xml                 # allowBackup="false", networkSecurityConfig, non-exported FileProvider, least-privilege perms
│       │   ├── res/xml/                            # network_security_config.xml, backup_rules.xml, data_extraction_rules.xml
│       │   └── java/com/example/
│       │       ├── MainActivity.kt                 # Single-activity Compose host
│       │       ├── PulseNetApplication.kt          # AppContainer DI graph, worker bootstrap & process-wide onTrimMemory hook
│       │       ├── data/
│       │       │   ├── ai/                         # Firebase AI Logic (PulseNetGeminiRepository.kt), FirebaseAppCheckConfig.kt & RGB_565 BitmapDownscaler.kt
│       │       │   ├── cloud/                      # HTTPS-only HMAC-signed CloudControlPlaneClient.kt (incl. deleteDeviceData) & CloudSyncPreferencesRepository.kt
│       │       │   ├── export/                     # SpeedTestShareExporter.kt (PNG/JSON/CSV) & IspEvidencePdfExporter.kt
│       │       │   ├── firebase/                   # FirestorePdfVaultRepository.kt (users/{userId}/pdf_reports/{reportId}, incl. deleteAllUserReports)
│       │       │   ├── local/                      # PulseNetDatabase.kt (v8, MIGRATION_1_2..7_8), entities, DAOs & DataStore SettingsRepository
│       │       │   ├── network/                    # SpeedTestEngine.kt, LatencyTracker.kt, RotatingPayloadPool.kt, ConnectivityMonitor.kt, NetworkDiagnosticsEngine.kt
│       │       │   ├── subscription/               # Recurring-only SubscriptionRepository.kt, PlayBillingClientManager.kt, GuardrailQuotaRepository.kt
│       │       │   └── system/                     # MemoryAndStorageOptimizer.kt (Mutex WAL compaction, LRU cache prune, PSS/ROM Vitals)
│       │       ├── domain/                         # ai/, cloud/, diagnostics/, integrations/, math/, model/ (incl. LastSessionSummary.kt), security/, subscription/
│       │       ├── ui/                             # PulseNetApp.kt, components/ (incl. PrivacyAndDataSafetyPanel.kt, LastSessionSummaryWidget.kt, DecisionVerdictCard.kt), navigation/, screens/, theme/, viewmodel/
│       │       └── worker/                         # BackgroundMonitorScheduler.kt, NetworkMonitorWorker.kt, ScheduledSpeedWorker.kt, SubscriptionExpirationWorker.kt
│       └── test/java/com/example/                  # 23 JVM & Robolectric test suites (143 passing tests: math, engine, UI, Play Store Launch, App Check, Last Session, Decision Engine, RAM/ROM Vitals, Room v1->v8)
├── docs/
│   ├── README.md                                   # Master Documentation Index separating Implemented Core vs. Architectural Reference/Roadmap specs
│   ├── 01-measurement-physics/ ... 12-runbooks-adrs/ # Architectural reference & roadmap specs across 12 domains (509 files)
│   ├── 01_core_and_architecture/ ... 25_product_strategy_and_monetization/ # Multi-platform architectural reference library (500 files)
│   ├── reference/                                  # Diagnostic runbooks & Android API 26–36 platform notes
│   ├── openapi.yaml                                # OpenAPI 3.1.0 contract for Cloud Control Plane API (19 documented paths, v1.4.0)
│   ├── PLAY_STORE_LAUNCH_GUIDE.md                  # Ready-to-paste Play Console Data Safety, Permissions, Play Billing, AI Disclosure, Data Deletion & Staged Rollout guide
│   ├── OBSERVABILITY_AND_SLO_BASELINE.md           # Production SLIs/SLOs, structured logging, tracing, alert escalation & branch protection baseline
│   ├── DEPENDABOT_PR_TRIAGE_GUIDE.md               # Dependabot PR triage, 4-stage safe merge order, toolchain pinning & gh CLI cleanup guide
│   ├── CLOUD_BILLING_INDIA_RUNBOOK.md              # GCP India (asia-south1), 3-profile GST & RBI e-mandate setup guide
│   ├── HIGH_DENSITY_EDGE_AND_COST_BLUEPRINT.md     # India Cloud Run vs. bare-metal Rust IPv6 AnyIP / AF_XDP scaling & INR cost blueprint
│   ├── INCIDENT_RESPONSE_RUNBOOK.md                # Cloud Run rollback, secret rotation, kill-switch recovery, RTDN recovery & pre-Play rename + Firebase separation checklist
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
- **Anti-Compression & Anti-Cache:** Every download/upload request includes `Cache-Control: no-store, no-cache`, `Accept-Encoding: identity`, and unique query cache-busters. Uploads stream from `RotatingPayloadPool` (4 pre-allocated high-entropy slabs with prime-stepped offset rotation) to avoid per-iteration allocations and defeat middlebox deduplication.
- **Warm-Up Trimming & Sampling:** Initial TCP slow-start warm-up (`1.0s` Quick / `2.0s` Thorough via `MeasurementConfig`) is excluded from steady-state averages. Live UI sampling runs at 10 Hz (`100 ms` intervals) with bounded sample buffers (`MAX_LIVE_SAMPLES = 240`).
- **Isolated 1-Stream Truth Check:** `measureSingleStreamDownload` runs on a dedicated OkHttp `ConnectionPool(1, 30s)` and `Dispatcher(maxRequestsPerHost = 1)` so warm multi-stream sockets cannot skew single-flow measurements.

### RAM, ROM & Play Vitals Guardrails
- **R8 Full Mode & DEX Budget:** `android.enableR8.fullMode=true`, `android.r8.optimizedResourceShrinking=true`, `resourceConfigurations += listOf("en")`, zero Moshi / `kotlin-reflect` (migrated to `kotlinx.serialization 1.8.0`), and narrowed Play Billing ProGuard keep rules (`ProxyBillingActivity`, `ProxyBillingActivityV2`) produce a verified **7.1 MB** single release `classes.dex`.
- **16 KB Alignment & Zero-Bitmap UI:** `packaging.jniLibs.useLegacyPackaging = false` ensures 16 KB page-size Play compliance; gauges, charts, and empty states render via Compose `Canvas`, while vision bitmaps downscale to `RGB_565` and invoke `recycle()` in `finally`.
- **Automated RAM Trim & ROM Compaction:** `PulseNetApplication.onTrimMemory` evicts idle OkHttp pools and delegates Room WAL `PRAGMA wal_checkpoint(TRUNCATE)` + `PRAGMA optimize` + 500-row health log retention + `8 MB / 15 file` share-cache LRU pruning to `MemoryAndStorageOptimizer` serialized by `maintenanceMutex`.

### Security, Privacy, Cloud & Billing Guardrails
- **Custom Server SSRF, Redirect & Raw-Socket Protection:** `CustomEndpointValidator` + `SafePublicEndpointDns` + `SafePublicEndpointInterceptor` + `followSslRedirects(false)` reject non-HTTP(S) schemes, embedded credentials, loopback, RFC 1918 private LANs, CGNAT (`100.64.0.0/10`), link-local/cloud metadata (`169.254.0.0/16`), IPv6 ULA/link-local, IPv4-mapped IPv6, obfuscated numeric/hex IPs, `.local`/`.internal` suffixes, DNS rebinding to private IPs, HTTPS→HTTP scheme downgrades, and cross-host 3xx redirects.
- **Fail-Closed Control Plane & Multi-Adapter Persistence:** `cloud/control-plane/` fails closed at startup in `NODE_ENV=production` unless `PULSENET_BILLING_SIGNING_SECRET` (`>= 32` chars), `PULSENET_DEVICE_PROVISION_TOKEN` (`>= 16` chars), and RTDN auth (`PLAY_RTDN_OIDC_AUDIENCE` or `PLAY_RTDN_WEBHOOK_TOKEN`) are configured. Supports `FirestoreRestControlPlaneStore` and parameterized `PostgresControlPlaneStore`.
- **Google Pub/Sub Push OIDC & Recurring-Only Play Billing:** `POST /v1/billing/rtdn` verifies Google-signed `RS256` OIDC JWTs (`lib/oidc.mjs`), Play `packageName`, recurring-only SKU allowlists (Lifetime Pass permanently blocked), and `messageId` deduplication. Android validates `BillingVerifyResponse.serverSignatureHex` (`^[a-f0-9]{64}$`).
- **Backup, Privacy & Debug-Only Preview:** `android:allowBackup="false"`, `network_security_config.xml` (`cleartextTrafficPermitted="false"`), default-on `redactSensitiveExports = true`, and `BuildConfig.DEBUG`-only local entitlement preview isolation.
- **Room Forward-Only Migrations (`v1`–`v8`):** Never modify applied migrations (`MIGRATION_1_2` through `MIGRATION_7_8`). Always bump the DB version, add a new forward migration, commit the exported JSON schema in `app/schemas/`, and extend `PulseNetHardeningAndMigrationTest.kt`.
- **Protected Build Configs:** Never commit release keystores, real passwords, or `local.properties`. Preserve `signingConfigs` in `app/build.gradle.kts` and keep `isMinifyEnabled = true` / `isShrinkResources = true` on `release`.

---

## Zero-Friction Setup & CLI Commands

> **Prerequisites:** JDK 21, Android SDK with API 36 (`compileSdk 36.1`), and Node.js 20+ (for `cloud/` and Firestore rules tests). Do not commit `local.properties`.

| Task | Command (Local / GitHub CI) | Command (AI Studio Container) |
| --- | --- | --- |
| Run automated repository consistency, schema, doc & secret gate | `node scripts/verify_repo_consistency.mjs` | Same |
| Dry-run documentation manifest & RPG pruning audit | `bash scripts/organize_speedtest_docs.sh --dry-run` | Same |
| Check zero Kotlin `!!` force-unwraps | `grep -rn '!!' app/src/main/java --exclude-dir=build \|\| echo "ZERO_FORCE_UNWRAPS"` | Same |
| Syntax-check Cloud Control Plane & Kill-Switch | `node --check cloud/control-plane/server.mjs cloud/control-plane/lib/*.mjs cloud/spend-killswitch/index.mjs cloud/spend-killswitch/lib/*.mjs` | Same |
| Run all 28 Cloud Control Plane & Kill-Switch tests with LCOV coverage | `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs` | Same |
| Run Firestore Security Rules tests (requires Firebase Emulator + JDK) | `npm --prefix tests/firestore-rules ci --no-audit --no-fund && ./tests/firestore-rules/node_modules/.bin/firebase emulators:exec --project demo-pulsenet-firestore-test --only firestore "NODE_PATH=./tests/firestore-rules/node_modules node --test firestore.test.js"` | Executed in GitHub CI (`firestore-rules` job) |
| Run all 143 Android JVM & Robolectric tests (`23` suites incl. Play Store Launch, App Check isolation, Room `v1→v8`) | `./gradlew :app:testDebugUnitTest --console=plain` | `gradle :app:testDebugUnitTest --console=plain` |
| Run Android Lint (Debug) | `./gradlew :app:lintDebug --console=plain` | `gradle :app:lintDebug --console=plain` |
| Compile Debug & Release Kotlin | `./gradlew :app:compileDebugKotlin :app:compileReleaseKotlin --console=plain` | `gradle :app:compileDebugKotlin :app:compileReleaseKotlin --console=plain` |
| Verify R8 Full Mode Release Shrinking & DEX Size (`7.1 MB`) | `./gradlew :app:minifyReleaseWithR8 --console=plain && du -ch app/build/intermediates/dex/release/minifyReleaseWithR8/*.dex` | `gradle :app:minifyReleaseWithR8 --console=plain && du -ch app/build/intermediates/dex/release/minifyReleaseWithR8/*.dex` |
| Preflight-check Release Signing & Firebase Config Gates | `./gradlew :app:verifyReleaseSigningEnv :app:verifyReleaseFirebaseConfig --console=plain` | `gradle :app:verifyReleaseSigningEnv :app:verifyReleaseFirebaseConfig --console=plain` |
| Build Debug APK | `./gradlew :app:assembleDebug --console=plain` | `gradle :app:assembleDebug --console=plain` |
| Build Signed Release APK / AAB (requires signing env vars + release `google-services.json`) | `./gradlew :app:assembleRelease :app:bundleRelease --console=plain` | `gradle :app:assembleRelease :app:bundleRelease --console=plain` |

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
| `PULSENET_CONTROL_PLANE_STORAGE` | Cloud deployment | Storage adapter selector (`postgres`, `firestore`, `memory`, or `auto`). | `firestore` |
| `DATABASE_URL` | Cloud SQL only | PostgreSQL connection string when `PULSENET_CONTROL_PLANE_STORAGE=postgres`. | `postgres://pulsenet:change-me@127.0.0.1:5432/pulsenet` |
| `FIRESTORE_COLLECTION_PREFIX` | Cloud deployment | Firestore collection prefix for control-plane device keys, replay nonces, telemetry, RTDN dedup, and entitlements. | `pulsenet_cp` |
| `PULSENET_BILLING_SIGNING_SECRET` | Cloud deployment | 256-bit (`>= 32` char) Secret Manager key used by `/v1/billing/verify` to sign authoritative verification replies. | `replace-with-256bit-secret-from-secret-manager` |
| `PULSENET_DEVICE_PROVISION_TOKEN` | Cloud deployment | Bearer token (`>= 16` chars enforced in `server.mjs`; `>= 32` chars recommended in Secret Manager) authorizing `POST /v1/devices/register`. | `replace-with-device-provisioning-bearer-token` |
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
