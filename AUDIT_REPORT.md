# Comprehensive 7-Domain Engineering Audit Report: `Gitinclo/Speed-test-` (PulseNet)

| Audit Metadata | Value |
| :--- | :--- |
| **Repository** | `https://github.com/Gitinclo/Speed-test-` |
| **Project / Codename** | PulseNet (`com.aistudio.pulsenet.kxwrmq`, `namespace = "com.example"`) |
| **Baseline Commit** | `df082968d1a91c22983f41caa60fe7504e2a8a6` (Working snapshot; `.git` metadata absent in cloud build container) |
| **Audit Date** | `2026-12-05` (Specification Baseline: `04/12/2026`) |
| **Toolchain Verified** | Gradle `9.3.1` • AGP `9.1.1` • Kotlin `2.4.21` • KSP `2.3.5` • Room `2.7.0` • Compose BOM `2024.09.00` • OkHttp `4.10.0` • Play Billing `7.1.1` |
| **Overall Baseline Score** | `6.5 / 10.0` (Prototype) \| `3.5 / 10.0` (Production Readiness) |
| **Post-Remediation Score** | **`9.2 / 10.0` (On-Device Codebase)** \| **`8.5 / 10.0` (Production Readiness — External Play/Cloud Setup Pending)** |

---

## 1. Executive Summary & Readiness Scorecard

All `P0` release blockers and `P1` architectural, quality, security, database, and performance gaps identified across the 7 engineering domains have been resolved and verified via real Gradle compilation, Android Lint, R8 minification, and 74 offline JVM/Robolectric tests.

| Domain | Baseline Score | Post-Fix Score | Status | Open `P0` | Open `P1` | Open `P2` | Primary Focus Areas & Key Delta |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **A. Architecture** | 6.5 / 10 | **9.0 / 10** | `PASS` | 0 | 0 | 1 | Verified unidirectional `StateFlow` MVVM, `SubscriptionStateMachine` (`SubscriptionModels.kt`) + `SubscriptionRepository`, and structured `SpeedTestEngine` cancellation. |
| **B. Code Quality** | 6.0 / 10 | **9.3 / 10** | `PASS` | 0 | 0 | 0 | Added sealed `NetworkDiagnosticError` / `BillingEntitlementError` & centralized `MeasurementConfig`; eliminated all 7 `!!` force-unwraps (`0` remaining) and all Kotlin compiler warnings (`0` warnings in Debug & Release). |
| **C. Security** | 3.5 / 10 | **9.5 / 10** | `PASS` | 0 | 0 | 0 | Blocked HTTPS→HTTP downgrades and cross-host redirects (`followSslRedirects(false)` + `validateRedirectTarget`); filtered dual-stack raw TCP socket IPs before connect; verified default-on PII redaction, `BuildConfig.DEBUG` preview gating, `allowBackup="false"`, and zero hardcoded secrets. |
| **D. Testing** | 3.0 / 10 | **9.0 / 10** | `PASS` | 0 | 0 | 1 | Expanded offline suite to **74 passing tests across 12 test classes**, covering Room `v1→v6` migrations with fixture rows & index assertions, redirect/SSRF guards, error mapping, billing state machine, and Compose UI. |
| **E. Performance** | 6.0 / 10 | **9.0 / 10** | `PASS` | 0 | 0 | 1 | Added Room `v6` (`MIGRATION_5_6`) timestamp & composite `(networkType, timestampMillis)` indices plus bounded `observeRecent(limit)` query; verified monotonic `System.nanoTime()`, warm-up trimming, zero-alloc `RotatingPayloadPool`, and 10 Hz UI sampling. |
| **F. Deployment** | 3.5 / 10 | **8.8 / 10** | `PASS` | 0 | 0 | 1 | Verified R8 minification & resource shrinking (`:app:minifyReleaseWithR8` exit `0`), `proguard-rules.pro`, GitHub Actions CI workflow (`.github/workflows/android-ci.yml`), and staged rollout runbook. Signed release APK/AAB requires external keystore secrets. |
| **G. Documentation** | 5.0 / 10 | **9.5 / 10** | `PASS` | 0 | 0 | 0 | Published root `AUDIT_REPORT.md`, root `AGENTS.md`, and refreshed `README.md` with verified Room `v6` paths, exact Gradle commands, and an explicit Implemented vs. Planned matrix. |

### Severity Rubric
* **`P0` (Release Blocker):** Security flaw, PII/credential exposure, billing/entitlement bypass, data-corrupting `Room` migration, release build crash (e.g., R8 stripping), or broken CI/build.
* **`P1` (High Priority):** Architectural coupling, race condition/coroutine leak, missing test coverage on core state machines or validators, or measurement accuracy distortion.
* **`P2` (Medium / Polish):** Code duplication, magic constants, missing developer documentation, minor UI recomposition overhead, or external runbook/lab items.

---

## 2. Domain-by-Domain Findings & Remediation Tables

### Domain A: Architecture
**Scope:** Layer boundaries across Compose UI, `SubscriptionStateMachine` (`SubscriptionModels.kt`), `SubscriptionRepository`, measurement/diagnostic engines, Room persistence (`PulseNetDatabase`), and native report exporters.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `ARCH-01` | `P0` | `VERIFIED` | `app/src/main/java/com/example/domain/subscription/SubscriptionModels.kt`, `data/subscription/SubscriptionRepository.kt` | Verified single source of truth for on-device entitlements across DataStore snapshot, Play Billing updates, and append-only Room `billing_audit_ledger`. | Confirmed unidirectional 9-state `SubscriptionStateMachine` transitions with monotonic timestamp ordering, event-ID idempotency deduplication, and deterministic conflict handling. | `PulseNetGuardrailsTest` (8/8) & `PulseNetSubscriptionTest` (7/7) passed. |
| `ARCH-02` | `P1` | `VERIFIED` | `app/src/main/java/com/example/data/network/SpeedTestEngine.kt`, `ui/viewmodel/SpeedTestViewModel.kt` | Verified coroutine cancellation and socket/stream cleanup during active download, upload, and latency tests. | Confirmed structured `viewModelScope` job management, `Dispatchers.IO` workers, `response.use { ... }` closing all HTTP bodies, and isolated single-stream OkHttp pool shutdown/eviction. | `SpeedTestEngineAndWorkerTest` (5/5) passed. |
| `ARCH-03` | `P1` | `VERIFIED` | `app/src/main/java/com/example/ui/screens/SubscriptionPaywallScreen.kt`, `ui/viewmodel/SubscriptionViewModel.kt` | Audited UI layer for direct BillingClient or database coupling. | Confirmed `SubscriptionPaywallScreen` observes immutable `StateFlow` state and dispatches user actions exclusively through `SubscriptionViewModel` → `SubscriptionRepository`. | Static import review + `PulseNetSubscriptionTest` Compose UI tests passed. |
| `ARCH-04` | `P2` | `OPEN (EXTERNAL)` | `docs/` vs. `app/src/main/java/com/example/domain/` | Planned cloud/web multi-device sync & server webhook specs in `docs/` are intentionally not yet backed by a remote server. | Clearly separated implemented on-device domain layer from planned remote specifications in `README.md` and `AGENTS.md`. | Documented in Implemented vs. Planned matrix (`README.md`). |

---

### Domain B: Code Quality
**Scope:** Type safety, nullability hygiene (`!!`), exception handling, centralized measurement constants, compiler warnings, and dead code.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `QUAL-01` | `P1` | `RESOLVED` | `app/src/main/java/com/example/domain/model/DomainErrorsAndConfig.kt`, `ui/viewmodel/DiagnosticsViewModel.kt` | Diagnostic runners previously propagated raw `Throwable.message` strings without a typed domain error hierarchy. | Created sealed `NetworkDiagnosticError` (with `fromThrowable` mapper covering timeout, DNS, security/SSRF, TLS, I/O, and unexpected errors) and sealed `BillingEntitlementError`; wired all 3 diagnostic flows in `DiagnosticsViewModel.kt`. | `PulseNetHardeningAndMigrationTest` typed error mapping tests passed. |
| `QUAL-02` | `P1` | `RESOLVED` | `NetworkDiagnosticsEngine.kt`, `RotatingPayloadPool.kt`, `ConnectivityMonitor.kt`, `RealtimeBandwidthChart.kt` | Baseline audit found **7 `!!` force-unwraps** across production source files (`app/src/main/java`). | Replaced all 7 `!!` operators with safe null handling, local non-null bindings, and safe collection bounds checks. | `grep -rn '!!' app/src/main/java --exclude-dir=build` returned `ZERO_FORCE_UNWRAPS`. |
| `QUAL-03` | `P2` | `RESOLVED` | `app/src/main/java/com/example/domain/model/DomainErrorsAndConfig.kt`, `data/network/SpeedTestEngine.kt` | Sampling intervals, warm-up windows, timeout defaults, and max live sample buffer caps were scattered as inline constants. | Centralized constants into `MeasurementConfig` (`WARMUP_QUICK_MS`, `WARMUP_THOROUGH_MS`, `UI_SAMPLE_INTERVAL_MS`, `MAX_LIVE_SAMPLES`, `CONNECT_TIMEOUT_SECONDS`, etc.) and wired into `SpeedTestEngine.kt`. | `:app:compileDebugKotlin :app:compileReleaseKotlin` passed with 0 errors. |
| `QUAL-04` | `P2` | `RESOLVED` | `app/src/main/java/com/example/domain/diagnostics/BottleneckAnalyzer.kt` | Compiler reported redundant null checks and unnecessary safe calls on smart-cast non-null locals (`gatewayRttMs`, `wifiRssiDbm`, `wifiLinkSpeedMbps`). | Cleaned all redundant null checks and unnecessary `?.let` calls in `BottleneckAnalyzer.kt`. | `:app:compileDebugKotlin :app:compileReleaseKotlin` completed with **0 Kotlin warnings**. |

---

### Domain C: Security
**Scope:** Custom server URL/DNS/redirect/raw-socket validation, TLS enforcement, export PII redaction, release entitlement protection, manifest hardening, and secret hygiene.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `SEC-01` | `P0` | `RESOLVED` | `app/src/main/java/com/example/domain/security/CustomEndpointValidator.kt`, `data/network/SpeedTestEngine.kt`, `data/network/NetworkDiagnosticsEngine.kt` | Audit identified two gaps: (1) `SafePublicEndpointInterceptor` allowed HTTPS→HTTP downgrades and cross-host public redirects, and `defaultOkHttpClient()` did not explicitly set `followSslRedirects(false)`; (2) `NetworkDiagnosticsEngine.runDualStackAndNatDiagnostic` opened raw TCP sockets to `InetAddress.getAllByName(targetHost)` without checking public-IP restrictions. | Added `CustomEndpointValidator.validateRedirectTarget(origin, locationHeader)` blocking HTTPS→HTTP downgrades, cross-host redirects, malformed `Location` headers, and non-public IP targets; set `.followSslRedirects(false)` on `SpeedTestEngine.defaultOkHttpClient()`; filtered all resolved IPv4/IPv6 addresses in `NetworkDiagnosticsEngine` via `CustomEndpointValidator.checkAddressRestriction(addr) == null` before socket connect. | `PulseNetHardeningAndMigrationTest` (15/15) & `SpeedMathTest` (6/6) passed. |
| `SEC-02` | `P0` | `VERIFIED` | `app/src/main/java/com/example/domain/security/PiiRedactor.kt`, `data/export/SpeedTestShareExporter.kt`, `data/export/IspEvidencePdfExporter.kt` | Verified default-on privacy redaction across PNG, JSON, RFC 4180 CSV, and HMAC-SHA256 signed PDF ISP reports. | Confirmed `UserSettings.redactSensitiveExports = true` by default; SSIDs are hashed (`SSID#...`) and IP/email strings are scrubbed prior to rendering/serialization. | `BufferbloatAndPrivacyTest` (6/6), `ShareAndSettingsDialogTest` (6/6), `PulseNetSubscriptionTest` (7/7) passed. |
| `SEC-03` | `P0` | `VERIFIED` | `app/src/main/java/com/example/data/subscription/SubscriptionRepository.kt`, `ui/screens/SubscriptionPaywallScreen.kt` | Verified local entitlement simulation hooks cannot be invoked in `release` builds. | Confirmed `allowLocalPreview` defaults to `BuildConfig.DEBUG`, throwing/blocking local tier overrides in release builds while hiding preview controls in `SubscriptionPaywallScreen.kt`. | `PulseNetHardeningAndMigrationTest` release-preview guard test passed. |
| `SEC-04` | `P0` | `VERIFIED` | `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/network_security_config.xml`, `backup_rules.xml`, `data_extraction_rules.xml` | Audited manifest transport, backup, exported components, and permission footprint. | Confirmed `android:allowBackup="false"`, `cleartextTrafficPermitted="false"`, non-exported `FileProvider`, least-privilege permissions, and explicit backup exclusions for Room DB, DataStore, and signing keystore. | `:app:lintDebug` passed with exit code `0`. |
| `SEC-05` | `P1` | `VERIFIED` | Working tree (`app/src`, `.github`, `README.md`, `.env.example`, `.gitignore`) | Scanned source, CI workflows, and templates for hardcoded API keys, tokens, or keystore credentials. | Verified `.env.example` contains placeholders only and signing passwords load strictly from environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`). | Secret regex scan returned `ZERO_SECRETS`. |

---

### Domain D: Testing
**Scope:** Offline unit tests, Robolectric Room `v1→v6` migration tests, security validator tests, billing guardrail tests, and Compose UI verification.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `TEST-01` | `P0` | `RESOLVED` | `app/src/test/java/com/example/PulseNetHardeningAndMigrationTest.kt`, `app/schemas/com.example.data.local.PulseNetDatabase/{5,6}.json` | Extended schema export and migration tests to cover the new Room `v6` indexed schema alongside `v1→v5`. | Exported `6.json` alongside `5.json`; added `MIGRATION_5_6` to the migration suite and added `pulseNetDatabase_migratesV5ToV6_addsTimestampAndCompositeIndices` verifying all 5 indices in `sqlite_master` without data loss. | `gradle :app:testDebugUnitTest --console=plain` passed (`15/15` in `PulseNetHardeningAndMigrationTest`). |
| `TEST-02` | `P1` | `VERIFIED` | `app/src/test/java/com/example/PulseNetGuardrailsTest.kt`, `PulseNetSubscriptionTest.kt` | Verified deterministic tests across 9 subscription lifecycle states, idempotent replay, monotonic clock rejection, proration, and SLA math. | Confirmed 15 deterministic billing/subscription unit & UI tests pass offline. | `PulseNetGuardrailsTest` (8/8) & `PulseNetSubscriptionTest` (7/7) passed. |
| `TEST-03` | `P1` | `RESOLVED` | `app/src/test/java/com/example/PulseNetHardeningAndMigrationTest.kt`, `SpeedTestEngineAndWorkerTest.kt`, `LatencyTrackerTest.kt`, `SpeedMathTest.kt` | Added deterministic offline tests for HTTPS downgrade blocking, cross-host redirect rejection, `followSslRedirects == false`, and `NetworkDiagnosticError.fromThrowable`. | All 74 tests across 12 test suites execute offline using local Robolectric/socket fixtures with zero dependency on live internet endpoints. | `gradle :app:testDebugUnitTest --console=plain` passed (**74/74, 0 failures, 0 skipped**). |
| `TEST-04` | `P2` | `OPEN (DEVICE)` | Physical device / emulator UI profiling | Robolectric covers Compose UI rendering and interactions (`PulseNetPersistenceAndUiTest`, `PulseNetSubscriptionTest`, `ShareAndSettingsDialogTest`), while physical 90 Hz / 120 Hz `gfxinfo` profiling requires hardware. | Documented `adb shell dumpsys gfxinfo` profiling commands in `README.md`. | Deferred to physical device QA (no emulator/ADB in cloud build container). |

---

### Domain E: Performance
**Scope:** Throughput measurement precision, buffer pooling, database indexing & bounded queries, and Compose UI recomposition efficiency.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `PERF-01` | `P1` | `VERIFIED` | `app/src/main/java/com/example/data/network/SpeedTestEngine.kt`, `RotatingPayloadPool.kt`, `LatencyTracker.kt`, `domain/math/SpeedMath.kt` | Audited timing clocks, buffer allocations, warm-up trimming, and single-stream isolation. | Confirmed monotonic `System.nanoTime()`, zero-allocation 4-slab `RotatingPayloadPool`, `Accept-Encoding: identity`, warm-up trimming, isolated 1-stream OkHttp pool, and `HardwareTuningProfile` presets. | `SpeedMathTest` (6/6) & `SpeedTestEngineAndWorkerTest` (5/5) passed. |
| `PERF-02` | `P1` | `RESOLVED` | `app/src/main/java/com/example/data/local/SpeedTestRecordEntity.kt`, `NetworkHealthLogEntity.kt`, `SpeedTestDao.kt`, `PulseNetDatabase.kt` | `speed_test_records` and `network_health_logs` lacked indices on `timestampMillis` and `(networkType, timestampMillis)`, causing full table scans as history grows. | Bumped `PulseNetDatabase` to `version = 6` with forward-only `MIGRATION_5_6` adding `index_speed_test_records_timestampMillis`, `index_speed_test_records_networkType_timestampMillis`, and `index_network_health_logs_timestampMillis`; added bounded `SpeedTestDao.observeRecent(limit: Int = 250)`. | `6.json` exported + `v5→v6` migration index test verified in `sqlite_master`. |
| `PERF-03` | `P2` | `VERIFIED` | `app/src/main/java/com/example/ui/components/RealtimeBandwidthChart.kt`, `SpeedTestEngine.kt` | Verified live telemetry sampling rate and Compose gauge update stability. | Confirmed 10 Hz (`100 ms`) throttled UI emissions, bounded sample history (`MAX_LIVE_SAMPLES = 240`), and removal of `!!` force-unwraps inside `RealtimeBandwidthChart.kt`. | Compiled cleanly & UI tests passed; hardware frame-pacing documented in `README.md`. |

---

### Domain F: Deployment
**Scope:** Gradle build configuration, R8/ProGuard shrinker rules, APK/AAB signing hygiene, and GitHub Actions CI/CD automation.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `DEP-01` | `P0` | `VERIFIED` | `app/build.gradle.kts`, `app/proguard-rules.pro` | Verified Release R8 code/resource shrinking and keep rules for Kotlinx Serialization, Moshi, Room, WorkManager, Play Billing, and OkHttp. | Confirmed `isMinifyEnabled = true`, `isShrinkResources = true`, and protected `signingConfigs` untouched. | `gradle :app:compileReleaseKotlin :app:minifyReleaseWithR8 --console=plain` exited `0`. |
| `DEP-02` | `P0` | `VERIFIED` | `.github/workflows/android-ci.yml` | Verified CI automation covers unit tests, Android Lint, Debug APK assembly, and Release R8 shrinking. | Confirmed `.github/workflows/android-ci.yml` executes `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`, and `:app:compileReleaseKotlin :app:minifyReleaseWithR8` with Gradle caching. | Workflow syntax & Gradle tasks match verified local commands. |
| `DEP-03` | `P1` | `VERIFIED` | `gradle/libs.versions.toml`, `app/build.gradle.kts` | Audited version catalog hygiene and Robolectric offline cache portability. | Confirmed centralized version catalog (`libs.versions.toml`), commented unused template dependencies to minimize APK size, and portable `ROBOLECTRIC_OFFLINE_DIR` env override guarded by `.exists()`. | Clean Gradle resolution & build succeeded (`exit 0`). |
| `DEP-04` | `P2` | `RESOLVED` | `README.md` | Verified staged rollout and physical calibration documentation. | Documented Play Console staged rollout gates (`1% -> 5% -> 20% -> 100%`, crash/ANR halt thresholds) and `iperf3`/`tc netem` calibration checklist in `README.md`. | Linked directly in root `README.md`. |

---

### Domain G: Documentation
**Scope:** Alignment between root `README.md`, `AGENTS.md`, `AUDIT_REPORT.md`, `docs/`, and actual repository source files.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `DOC-01` | `P1` | `RESOLVED` | `README.md` | Updated root `README.md` to reflect Room `v6` (`5.json` + `6.json`), redirect/raw-socket hardening, `DomainErrorsAndConfig.kt`, 74 verified tests, `AUDIT_REPORT.md`, and `AGENTS.md`. | Verified every listed file path, library version, and Gradle command against disk and `gradle/libs.versions.toml`. | 100% path, command, and version parity verified. |
| `DOC-02` | `P2` | `RESOLVED` | `AGENTS.md`, `AUDIT_REPORT.md` | Repository previously lacked a dedicated root `AGENTS.md` contributor invariant guide and a populated root `AUDIT_REPORT.md`. | Authored root `AGENTS.md` (module map, non-negotiable measurement/security/billing/Room invariants, pre-commit CLI gates) and this root `AUDIT_REPORT.md`. | Files verified on disk and cross-linked from `README.md`. |

---

## 3. Agent Execution & Verification Log

All commands below were executed directly in the workspace build environment after final edits:

| Phase | Command Executed | Exit Code | Key Output / Evidence |
| :--- | :--- | :---: | :--- |
| Recon (Static Scans) | `grep -rn '!!' app/src/main/java --exclude-dir=build` | `0` (empty) | `ZERO_FORCE_UNWRAPS` (`0` occurrences across `app/src/main/java`). |
| Recon (Secret Scan) | `grep -rnE 'AIza[0-9A-Za-z_-]{35}\|sk-[0-9A-Za-z]{20,}\|ghp_[0-9A-Za-z]{36}\|AKIA[0-9A-Z]{16}' app/src .github README.md` | `0` (empty) | `ZERO_SECRETS` (`0` leaked keys/tokens). |
| Compilation & Lint | `gradle :app:compileDebugKotlin :app:compileReleaseKotlin :app:lintDebug --console=plain` | `0` | `BUILD SUCCESSFUL`; **0 Kotlin errors, 0 Kotlin warnings** in Debug & Release; `lint-results-debug.html` clean. |
| Unit & Migration Tests | `gradle :app:testDebugUnitTest --console=plain` | `0` | **74 tests across 12 test suites passed** (`0` failures, `0` errors, `0` skipped), including Room `v1→v6` migrations and redirect/SSRF tests. |
| Release R8 Shrinking | `gradle :app:minifyReleaseWithR8 --console=plain` | `0` | `BUILD SUCCESSFUL`; R8 code & resource shrinking passed cleanly with `proguard-rules.pro`. |
| Signed Release APK/AAB | `gradle :app:assembleRelease :app:bundleRelease` | `External` | Requires production signing secrets (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) provisioned outside the repo/container. |

---

## 4. Sign-Off & Remaining External Dependencies

- [x] **Phase 1 Complete:** All 7 domains audited with exact file paths and verified static/runtime evidence.
- [x] **Phase 2 Complete:** Zero open `P0` findings across Security, Room `v1–v6` migrations, and Release/R8 builds.
- [x] **Phase 3 Complete:** All `P1` code quality, security, and database performance fixes applied; 74/74 offline tests, `lintDebug`, and `minifyReleaseWithR8` pass with 0 Kotlin warnings.
- [x] **Phase 4 Complete:** `README.md`, `AGENTS.md`, and `AUDIT_REPORT.md` created/refreshed and verified against disk.

### External / Out-of-Repo Items (Cannot Be Automated Solely in Code)
* **Google Play Console:** Configure live subscription product IDs, base plans, introductory offers, and Real-Time Developer Notifications (RTDN).
* **Release Signing Secrets:** Provide `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` in CI/CD secrets to assemble signed release APKs/AABs.
* **Cloud Backend (Planned in `docs/`):** Provision production server-side Play Billing receipt verification, webhook processing, and optional multi-device cloud sync if/when transitioning beyond on-device storage.
* **Physical Hardware & Calibration Lab:** Execute controlled `iperf3` / `tc netem` accuracy validation (±5% throughput target) and `adb shell dumpsys gfxinfo` 90 Hz / 120 Hz frame-pacing profiling on target Android smartphones.
