# Comprehensive 7-Domain Engineering Audit Report: `Gitinclo/Speed-test-` (PulseNet)

| Audit Metadata | Value |
| :--- | :--- |
| **Repository** | `https://github.com/Gitinclo/Speed-test-` |
| **Project / Codename** | PulseNet (`com.aistudio.pulsenet.kxwrmq`, `namespace = "com.example"`) + Google Cloud India (`asia-south1`) Control Plane & Spend Kill-Switch |
| **Audit Scope** | Full Stack: Android App (`app/`) + Cloud Control Plane (`cloud/control-plane/`) + GCP Spend Kill-Switch (`cloud/spend-killswitch/`) + CI/CD (`.github/`) + Documentation |
| **Audit Date** | `2026-12-05` (Specification Baseline: `04/12/2026`) |
| **Toolchain Verified** | JDK `21.0.13.1` • Gradle `9.3.1` • AGP `9.1.1` • Kotlin `2.4.21` • KSP `2.3.5` • Room `2.7.0` • Compose BOM `2024.09.00` • OkHttp `4.10.0` • Play Billing `7.1.1` • Node.js `v22.23.5` (CI target: Node `20`) |
| **Overall Baseline Score** | `6.5 / 10.0` (Prototype) \| `3.5 / 10.0` (Production Readiness) |
| **Post-Remediation Score** | **`9.5 / 10.0` (Full-Stack Codebase)** \| **`9.0 / 10.0` (Production Readiness — External Play/GCP Account Provisioning Pending)** |

---

## 1. Executive Summary & Readiness Scorecard

All `P0` build/security blockers and `P1` architectural, reliability, testing, CI, and documentation findings across both the Android client and the Google Cloud India (`asia-south1`) services have been resolved and verified via real command execution (`80` Android JVM/Robolectric tests + `8` Node.js cloud tests = **`88` passing tests**, `lintDebug`, `minifyReleaseWithR8`, and zero-warning Kotlin compilation).

| Domain | Baseline Score | Post-Fix Score | Status | Open `P0` | Open `P1` | Open `P2` | Primary Focus Areas & Key Delta |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **A. Architecture** | 6.5 / 10 | **9.4 / 10** | `PASS` | 0 | 0 | 0 | Resolved conflicting duplicate declarations in `PulseNetApp.kt` & duplicate imports in `PulseNetApplication.kt`; verified split-plane routing (Cloudflare Edge payloads + `asia-south1` Cloud Run control plane) and unidirectional `StateFlow` MVVM. |
| **B. Code Quality** | 6.0 / 10 | **9.5 / 10** | `PASS` | 0 | 0 | 0 | Sealed `NetworkDiagnosticError` / `BillingEntitlementError` & centralized `MeasurementConfig`; `0` Kotlin `!!` force-unwraps across `app/src/main/java` (now enforced in CI); `0` Kotlin compiler warnings in Debug & Release; clean Node 20 syntax across all `cloud/**/*.mjs`. |
| **C. Security** | 3.5 / 10 | **9.7 / 10** | `PASS` | 0 | 0 | 0 | Closed unauthenticated `GET /v1/sync/telemetry` reads (now requires full HMAC + replay + rate-limit checks); defaulted control plane to strict registered-key mode (`PULSENET_REQUIRE_REGISTERED_KEYS=true`) with bearer-protected `POST /v1/devices/register`; validated 64-hex billing verification signatures on Android; preserved SSRF, HTTPS-downgrade, cross-host redirect, raw-socket IP, PII redaction, and `BuildConfig.DEBUG` preview guards. |
| **D. Testing** | 3.0 / 10 | **9.4 / 10** | `PASS` | 0 | 0 | 1 | Expanded offline verification to **88 passing tests across 15 suites** (`80` Android across 13 suites + `8` Node.js across 2 suites), covering strict key registration, signed telemetry reads, malformed billing signature rejection, Firestore cold-start velocity persistence, and Room `v1→v6` migrations. |
| **E. Performance** | 6.0 / 10 | **9.4 / 10** | `PASS` | 0 | 0 | 1 | Added zero-dependency `FirestoreRestAlertHistoryStore` so spend-avalanche velocity detection (`ΔT <= 600s`) survives Cloud Run Function cold starts; retained Room `v6` indices, bounded `observeRecent(limit)`, monotonic `System.nanoTime()`, zero-alloc `RotatingPayloadPool`, and 10 Hz UI sampling. |
| **F. Deployment** | 3.5 / 10 | **9.2 / 10** | `PASS` | 0 | 0 | 1 | Added Node 20 syntax checks, cloud unit tests, and Kotlin `!!` static guard to `.github/workflows/android-ci.yml`; updated `deploy-gcp-india.sh` with `firestore.googleapis.com`, `FIRESTORE_COLLECTION`, and `PULSENET_REQUIRE_REGISTERED_KEYS=true`; verified `:app:minifyReleaseWithR8` exit `0`. |
| **G. Documentation** | 5.0 / 10 | **9.6 / 10** | `PASS` | 0 | 0 | 0 | Refreshed `AUDIT_REPORT.md`, `README.md`, and `AGENTS.md` with full-stack Android + Cloud Control Plane + Kill-Switch paths, exact env vars, verified commands, and 88-test counts. |

### Severity Rubric
* **`P0` (Release Blocker):** Build failure, security/authentication bypass, PII/credential exposure, billing/entitlement bypass, data-corrupting `Room` migration, release build crash (e.g., R8 stripping), or broken CI/build.
* **`P1` (High Priority):** Architectural coupling, cold-start state loss, race condition/coroutine leak, missing test coverage on core state machines or security guards, or measurement accuracy distortion.
* **`P2` (Medium / Polish):** Code duplication, magic constants, missing developer documentation, minor UI recomposition overhead, or external runbook/lab items.

---

## 2. Domain-by-Domain Findings & Remediation Tables

### Domain A: Architecture
**Scope:** Layer boundaries across Compose UI, `AppContainer`, `SubscriptionStateMachine`, measurement/diagnostic engines, Room `v6` persistence, Android Cloud Sync client, GCP Cloud Run control plane, and GCP Spend Kill-Switch.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `ARCH-01` | `P0` | `RESOLVED` | `app/src/main/java/com/example/ui/PulseNetApp.kt`, `app/src/main/java/com/example/PulseNetApplication.kt` | Conflicting duplicate declarations (`cloudSyncViewModel`, `cloudSyncState`) and duplicate cloud imports from external edits broke Kotlin compilation. | Deduplicated imports in `PulseNetApplication.kt` and removed duplicate `CloudSyncViewModel` import, instantiation, and state collector in `PulseNetApp.kt`. | `gradle :app:compileDebugKotlin :app:compileReleaseKotlin` & `compile_applet` exited `0`. |
| `ARCH-02` | `P0` | `VERIFIED` | `app/src/main/java/com/example/domain/subscription/SubscriptionModels.kt`, `data/subscription/SubscriptionRepository.kt` | Verified single source of truth for on-device entitlements across DataStore snapshot, Play Billing updates, and append-only Room `billing_audit_ledger`. | Confirmed unidirectional 9-state `SubscriptionStateMachine` transitions with monotonic timestamp ordering, event-ID idempotency deduplication, and deterministic conflict handling. | `PulseNetGuardrailsTest` (8/8) & `PulseNetSubscriptionTest` (7/7) passed. |
| `ARCH-03` | `P1` | `VERIFIED` | `app/src/main/java/com/example/data/network/SpeedTestEngine.kt`, `ui/viewmodel/SpeedTestViewModel.kt` | Verified coroutine cancellation and socket/stream cleanup during active download, upload, and latency tests. | Confirmed structured `viewModelScope` job management, `Dispatchers.IO` workers, `response.use { ... }`, and isolated single-stream OkHttp pool shutdown/eviction. | `SpeedTestEngineAndWorkerTest` (5/5) passed. |
| `ARCH-04` | `P1` | `VERIFIED` | `cloud/control-plane/server.mjs`, `cloud/spend-killswitch/index.mjs`, `app/src/main/java/com/example/data/cloud/CloudControlPlaneClient.kt` | Verified split-plane boundary keeping heavy speed-test payload traffic on Cloudflare Edge while routing only compact signed JSON telemetry and billing verification to GCP `asia-south1`. | Confirmed zero third-party npm dependencies in both Node.js cloud services and clean modular separation across `lib/security.mjs`, `lib/store.mjs`, `lib/killswitch.mjs`, and `lib/firestoreStore.mjs`. | `node --test` (8/8) & `CloudControlPlaneAndIndiaBillingTest` (6/6) passed. |

---

### Domain B: Code Quality
**Scope:** Type safety, nullability hygiene (`!!`), exception handling, centralized measurement constants, compiler warnings, and Node.js module hygiene.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `QUAL-01` | `P1` | `RESOLVED` | `app/src/main/java/com/example/domain/model/DomainErrorsAndConfig.kt`, `ui/viewmodel/DiagnosticsViewModel.kt` | Diagnostic runners previously propagated raw `Throwable.message` strings without a typed domain error hierarchy. | Created sealed `NetworkDiagnosticError` and `BillingEntitlementError`; wired across diagnostics and cloud client error handling. | `PulseNetHardeningAndMigrationTest` & `CloudControlPlaneAndIndiaBillingTest` passed. |
| `QUAL-02` | `P1` | `RESOLVED` | `app/src/main/java/**`, `.github/workflows/android-ci.yml` | Prior baseline had 7 `!!` force-unwraps with no CI guard to prevent regression. | Removed all `!!` operators (`0` remaining) and added a mandatory static CI gate failing builds if any `!!` appears in `app/src/main/java`. | `grep -rn '!!' app/src/main/java --exclude-dir=build` returned `ZERO_FORCE_UNWRAPS`. |
| `QUAL-03` | `P2` | `RESOLVED` | `app/src/main/java/com/example/domain/diagnostics/BottleneckAnalyzer.kt`, `data/network/SpeedTestEngine.kt` | Centralized measurement constants in `MeasurementConfig` and eliminated redundant null checks/safe calls. | Verified 0 Kotlin compiler warnings in Debug & Release and clean `node --check` syntax across all `.mjs` cloud modules. | `:app:compileDebugKotlin :app:compileReleaseKotlin` & `node --check` exited `0`. |

---

### Domain C: Security
**Scope:** Cloud control-plane authentication & authorization, device key provisioning, client signature validation, custom server URL/DNS/redirect/raw-socket validation, TLS enforcement, export PII redaction, release entitlement protection, manifest hardening, and secret hygiene.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `SEC-01` | `P0` | `RESOLVED` | `cloud/control-plane/server.mjs`, `cloud/control-plane/lib/security.mjs`, `cloud/control-plane/.env.example` | `GET /v1/sync/telemetry` previously validated only `X-PulseNet-Key-Id` length without checking an HMAC signature or replay window, allowing unauthorized reads if a key ID was known or guessed. In addition, `verifySignedDeviceHeaders` allowed unregistered devices when no server-side key was present. | Enforced full `verifySignedDeviceHeaders` (HMAC-SHA256 + 5-min replay window + nonce deduplication) and per-device rate limiting on `GET /v1/sync/telemetry`; enabled strict registered-key mode by default (`PULSENET_REQUIRE_REGISTERED_KEYS=true`, rejecting unregistered keys with HTTP `401`); added bearer-token-protected `POST /v1/devices/register` using constant-time comparison and 32-byte base64 key validation. | `control-plane.test.mjs` (4/4) verified `401` on unsigned/forged GETs & unregistered POSTs and `201`/`200` on registered signed flows. |
| `SEC-02` | `P0` | `RESOLVED` | `app/src/main/java/com/example/data/cloud/CloudControlPlaneClient.kt`, `ui/viewmodel/CloudSyncViewModel.kt` | Android billing verification client previously accepted `verified = true` responses without validating that `serverSignatureHex` was a valid 64-character SHA-256 hex digest, and lacked a signed `GET /v1/sync/telemetry` client helper. | Added `isValidServerSignatureHex` (`^[a-f0-9]{64}$`) check in both `CloudControlPlaneClient.verifyBillingEntitlement` and `CloudSyncViewModel.verifyEntitlementNow` (defense in depth), plus added signed `fetchSyncedTelemetry` sending full HMAC headers. | `CloudControlPlaneAndIndiaBillingTest` (6/6) verified malformed signature rejection & signed GET headers. |
| `SEC-03` | `P0` | `RESOLVED` | `app/src/main/java/com/example/domain/security/CustomEndpointValidator.kt`, `data/network/SpeedTestEngine.kt`, `data/network/NetworkDiagnosticsEngine.kt` | Verified SSRF, HTTPS-downgrade, cross-host redirect, and raw-socket public-IP filtering across all speed-test and diagnostic network entry points. | Confirmed `followSslRedirects(false)`, `validateRedirectTarget`, `SafePublicEndpointDns`, `SafePublicEndpointInterceptor`, and pre-connect IP filtering in `NetworkDiagnosticsEngine`. | `PulseNetHardeningAndMigrationTest` (15/15) & `SpeedMathTest` (6/6) passed. |
| `SEC-04` | `P0` | `VERIFIED` | `app/src/main/java/com/example/domain/security/PiiRedactor.kt`, `data/subscription/SubscriptionRepository.kt`, `app/src/main/AndroidManifest.xml` | Verified default-on PII redaction, release-build local preview lockout, and manifest backup/transport hardening. | Confirmed `redactSensitiveExports = true` default, `allowLocalPreview = BuildConfig.DEBUG`, `android:allowBackup="false"`, `cleartextTrafficPermitted="false"`, non-exported `FileProvider`, least-privilege permissions, and zero hardcoded secrets across `app/src`, `cloud/`, `docs/`, and `.github/`. | `:app:lintDebug`, secret regex scan (`ZERO_HARDCODED_SECRETS`), and unit tests passed. |

---

### Domain D: Testing
**Scope:** Offline Android JVM/Robolectric tests, Room `v1→v6` migration tests, Compose UI tests, and Node.js cloud control-plane and spend kill-switch tests.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `TEST-01` | `P0` | `RESOLVED` | `cloud/control-plane/test/control-plane.test.mjs`, `cloud/spend-killswitch/test/killswitch.test.mjs` | Cloud tests did not yet cover strict unregistered-key rejection, bearer-protected device registration, signed vs. unsigned `GET /v1/sync/telemetry`, or Firestore REST velocity persistence across cold starts. | Added end-to-end tests covering all 4 hardened cloud behaviors (8 Node.js tests total across 2 suites, zero external network dependencies). | `node --test cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs` passed (**8/8**). |
| `TEST-02` | `P1` | `RESOLVED` | `app/src/test/java/com/example/CloudControlPlaneAndIndiaBillingTest.kt`, `PulseNetHardeningAndMigrationTest.kt` | Added malformed `serverSignatureHex` rejection and signed `fetchSyncedTelemetry` tests alongside Room `v1→v6` schema & index migration tests. | Verified **80 passing Android unit/Robolectric tests across 13 suites** (`0` failures, `0` errors, `0` skipped) offline. | `gradle :app:testDebugUnitTest --console=plain` passed (**80/80**). |
| `TEST-03` | `P2` | `OPEN (DEVICE)` | Physical device / emulator profiling | 90 Hz / 120 Hz `gfxinfo` frame-pacing and `iperf3` lab calibration require physical Android hardware outside the cloud container. | Documented exact `adb shell dumpsys gfxinfo` and `iperf3` / `tc netem` calibration procedures in `README.md`. | Deferred to physical device QA. |

---

### Domain E: Performance & Reliability
**Scope:** Serverless cold-start state durability, throughput measurement precision, buffer pooling, database indexing & bounded queries, and Compose UI recomposition efficiency.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `PERF-01` | `P1` | `RESOLVED` | `cloud/spend-killswitch/lib/firestoreStore.mjs`, `cloud/spend-killswitch/index.mjs` | `InMemoryAlertHistoryStore` lost previous budget alert timestamps across Cloud Run Function cold starts or multi-instance scaling, risking missed spend-avalanche triggers (`ΔT <= 600s`). | Built zero-dependency `FirestoreRestAlertHistoryStore` calling Firestore REST v1 authenticated via GCP Metadata Server OAuth token; wired `createAlertHistoryStore` to enable Firestore automatically when `FIRESTORE_COLLECTION` is configured (with clean in-memory fallback for local tests). | `killswitch.test.mjs` cold-start velocity test across separate store instances passed. |
| `PERF-02` | `P1` | `VERIFIED` | `app/src/main/java/com/example/data/local/PulseNetDatabase.kt`, `SpeedTestRecordEntity.kt`, `NetworkHealthLogEntity.kt`, `SpeedTestDao.kt` | Verified Room `v6` (`MIGRATION_5_6`) timestamp & composite `(networkType, timestampMillis)` indices and bounded `observeRecent(limit = 250)` query. | Confirmed `5.json` and `6.json` exported schemas and all 5 indices verified in `sqlite_master`. | `PulseNetHardeningAndMigrationTest` (15/15) passed. |
| `PERF-03` | `P2` | `VERIFIED` | `app/src/main/java/com/example/data/network/SpeedTestEngine.kt`, `RotatingPayloadPool.kt`, `ui/components/RealtimeBandwidthChart.kt` | Verified monotonic `System.nanoTime()`, warm-up trimming, zero-allocation 4-slab upload pool, isolated 1-stream OkHttp pool, and 10 Hz (`100 ms`) bounded sample updates. | Confirmed `SpeedMathTest` (6/6) & `SpeedTestEngineAndWorkerTest` (5/5) pass cleanly. | Hardware `gfxinfo` profiling documented in `README.md`. |

---

### Domain F: Deployment
**Scope:** GitHub Actions CI/CD, Google Cloud India deployment automation, R8/ProGuard shrinking, and Play Policy compliance.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `DEP-01` | `P1` | `RESOLVED` | `.github/workflows/android-ci.yml` | CI workflow lacked Node.js 20 syntax checks, cloud unit tests, and a static Kotlin `!!` gate, and had a stale `Room v1->v5` step label. | Added `actions/setup-node@v4` (Node 20), `node --check` across all `cloud/**/*.mjs`, `node --test` for both cloud suites, static `!!` gate on `app/src/main/java`, and updated Room label to `v1->v6`. | All CI commands verified locally with exit code `0`. |
| `DEP-02` | `P1` | `RESOLVED` | `cloud/spend-killswitch/deploy-gcp-india.sh` | India provisioning script did not enable `firestore.googleapis.com` or configure `FIRESTORE_COLLECTION` and `PULSENET_REQUIRE_REGISTERED_KEYS=true`. | Enabled `firestore.googleapis.com`, passed `PULSENET_REQUIRE_REGISTERED_KEYS=true` to Cloud Run and `FIRESTORE_COLLECTION=pulsenet_killswitch_state` to `pulsenet-stop-billing`, and updated Secret Manager & IAM (`roles/datastore.user`) reminders. | Script audited line-by-line against `server.mjs` and `index.mjs` env vars. |
| `DEP-03` | `P0` | `VERIFIED` | `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml` | Verified R8 minification & resource shrinking, Play Policy compliance (zero broad storage permissions, no DCL, valid title), and protected signing configs. | Confirmed `isMinifyEnabled = true`, `isShrinkResources = true`, and protected `signingConfigs` untouched. | `gradle :app:compileReleaseKotlin :app:minifyReleaseWithR8 --console=plain` exited `0`. |
| `DEP-04` | `P2` | `OPEN (EXTERNAL)` | Live GCP / Play Console / Release Keystore | Live release signing and GCP resource creation require external account credentials outside the repo. | Documented full provisioning steps in `docs/CLOUD_BILLING_INDIA_RUNBOOK.md` and `README.md`. | External ops action. |

---

### Domain G: Documentation
**Scope:** Synchronization across root `AUDIT_REPORT.md`, `README.md`, `AGENTS.md`, and `docs/CLOUD_BILLING_INDIA_RUNBOOK.md`.

| ID | Severity | Status | Component / File Path | Finding & Root Cause | Remediation Applied | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `DOC-01` | `P1` | `RESOLVED` | `AUDIT_REPORT.md`, `README.md`, `AGENTS.md` | Root docs needed post-hardening updates for the Cloud Control Plane strict key registration, signed telemetry reads, Firestore REST kill-switch store, CI Node 20 checks, and updated 88-test totals. | Refreshed all three root docs and verified every file path, environment variable, library version, and CLI command against disk. | 100% path, command, and version parity verified. |

---

## 3. Agent Execution & Verification Log

All commands below were executed directly in the workspace build environment after final edits:

| Phase | Command Executed | Exit Code | Key Output / Evidence |
| :--- | :--- | :---: | :--- |
| Static Null-Safety Gate | `grep -rn '!!' app/src/main/java --exclude-dir=build \|\| echo "ZERO_FORCE_UNWRAPS"` | `0` | `ZERO_FORCE_UNWRAPS` (`0` occurrences across `app/src/main/java`). |
| Secret Scan | `grep -rnE '(AIza...\|sk-...\|ghp_...\|AKIA...\|PRIVATE KEY)' app/src cloud docs .github \|\| echo "ZERO_HARDCODED_SECRETS"` | `0` | `ZERO_HARDCODED_SECRETS` (`0` leaked keys/tokens). |
| Node Cloud Syntax & Unit Tests | `node --check cloud/control-plane/server.mjs cloud/control-plane/lib/*.mjs cloud/spend-killswitch/index.mjs cloud/spend-killswitch/lib/*.mjs && node --test cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs` | `0` | **8 tests passed** (`0` failures, `0` skipped) in 372 ms (`control-plane.test.mjs` + `killswitch.test.mjs`). |
| Android Compile, Test, Lint & R8 | `gradle :app:compileDebugKotlin :app:compileReleaseKotlin :app:testDebugUnitTest :app:lintDebug :app:minifyReleaseWithR8 --console=plain` | `0` | `BUILD SUCCESSFUL`; **80 tests across 13 suites passed** (`0` failures, `0` errors, `0` skipped); **0 Kotlin warnings**; `lintDebug` clean; R8 release shrinking passed. |
| Applet Verification | `compile_applet` | `0` | `Build succeeded - the applet is compiled`. |
| Signed Release APK/AAB | `gradle :app:assembleRelease :app:bundleRelease` | `External` | Requires production signing secrets (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) provisioned outside the repo/container. |

---

## 4. Sign-Off & Remaining External Dependencies

- [x] **Full-Stack Audit Complete:** All 7 domains audited across Android (`app/`), Cloud Control Plane (`cloud/control-plane/`), Spend Kill-Switch (`cloud/spend-killswitch/`), CI (`.github/`), and docs.
- [x] **Zero Open `P0` / `P1` Findings:** Build blocker fixed, `GET /v1/sync/telemetry` authenticated, strict registered-key mode enabled by default, Android billing signature validation enforced, Firestore REST velocity store added, and CI upgraded.
- [x] **88/88 Automated Tests Passing:** `80/80` Android JVM/Robolectric tests + `8/8` Node.js cloud tests pass offline with zero errors and zero warnings.
- [x] **Documentation Refreshed:** `AUDIT_REPORT.md`, `README.md`, and `AGENTS.md` match the verified workspace.

### External / Out-of-Repo Items (Cannot Be Automated Solely in Code)
* **Google Cloud India Account & Secrets:** Execute `cloud/spend-killswitch/deploy-gcp-india.sh` with a live GCP project/billing account and bind `PULSENET_BILLING_SIGNING_SECRET`, `PLAY_RTDN_WEBHOOK_TOKEN`, and `PULSENET_DEVICE_PROVISION_TOKEN` via GCP Secret Manager.
* **Google Play Console:** Configure live subscription product IDs, base plans, introductory offers, and Pub/Sub Real-Time Developer Notifications (RTDN).
* **Release Signing Secrets:** Provide `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` in CI/CD secrets to assemble signed release APKs/AABs.
* **Physical Hardware & Calibration Lab:** Execute controlled `iperf3` / `tc netem` accuracy validation (±5% throughput target) and `adb shell dumpsys gfxinfo` 90 Hz / 120 Hz frame-pacing profiling on target Android smartphones.
