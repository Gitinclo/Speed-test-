# Comprehensive 7-Domain Engineering Audit Report: `Gitinclo/Speed-test-` (PulseNet)


| Audit Metadata | Value |
| :--- | :--- |
| **Repository** | `https://github.com/Gitinclo/Speed-test-` |
| **Project / Codename** | PulseNet (Network Measurement & Diagnostics Platform) |
| **Baseline Commit** | `df082968d1a91c22983f41caa60fe7504e2a8a6` (Update to target HEAD SHA) |
| **Audit Date** | 2026-12-05 |
| **Auditor / Agent** | AI Vibe Coding Agent / Engineering Review |
| **Overall Baseline Score** | `6.5 / 10.0` (Prototype) \| `3.5 / 10.0` (Production Readiness) |
| **Post-Remediation Score** | `[PENDING — Update after Phase 4 verification]` |


---


## 1. Executive Summary & Readiness Scorecard


> **Agent Instructions:** Populate the **Post-Fix Score**, **Status**, and **Key Delta** columns only after running real build, lint, unit, and migration verification gates. Do not mark any domain `PASS` with open `P0` blockers.


| Domain | Baseline Score | Post-Fix Score | Status | Open `P0` | Open `P1` | Open `P2` | Primary Focus Areas |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **A. Architecture** | 6.5 / 10 | — / 10 | `IN_PROGRESS` | 0 | 0 | 0 | Layer boundaries, `SubscriptionStateMachine`, `SubscriptionRepository`, measurement runner lifecycle |
| **B. Code Quality** | 6.0 / 10 | — / 10 | `IN_PROGRESS` | 0 | 0 | 0 | Typed error models, null safety (`!!` / unsafe `as`), dead code cleanup, structured logging |
| **C. Security** | 3.5 / 10 | — / 10 | `IN_PROGRESS` | 0 | 0 | 0 | `OkHttp` redirect/DNS/TLS hardening, `IspEvidenceReportExporter` PII redaction, release entitlement guards |
| **D. Testing** | 3.0 / 10 | — / 10 | `IN_PROGRESS` | 0 | 0 | 0 | `PulseNetDatabase` `Room` v1–v5 `MigrationTestHelper`, state machine unit tests, deterministic mock HTTP tests |
| **E. Performance** | 6.0 / 10 | — / 10 | `IN_PROGRESS` | 0 | 0 | 0 | Throughput buffer/dispatcher tuning, main-thread I/O removal, Compose recomposition stability |
| **F. Deployment** | 3.5 / 10 | — / 10 | `IN_PROGRESS` | 0 | 0 | 0 | Release manifest hardening, `minifyEnabled`/R8 keep rules, signing hygiene, GitHub Actions CI gates |
| **G. Documentation** | 5.0 / 10 | — / 10 | `IN_PROGRESS` | 0 | 0 | 0 | Root `README.md` truth alignment (implemented vs. planned), build/calibration runbooks |


### Severity Rubric
* **`P0` (Release Blocker):** Security vulnerability, PII/credential leak, billing/entitlement bypass, data-corrupting `Room` migration, release build crash (e.g., R8 stripping), or broken CI/build.
* **`P1` (High Priority):** Architectural coupling, race condition/coroutine leak, missing test coverage on core state machines or validators, or measurement accuracy distortion.
* **`P2` (Medium / Polish):** Code duplication, magic constants, missing developer documentation, minor UI recomposition overhead, or non-critical lint warnings.


---


## 2. Domain-by-Domain Findings & Remediation Tables


### Domain A: Architecture
**Scope:** Separation of concerns across UI (`SubscriptionPaywallScreen`, measurement views), state machines (`SubscriptionStateMachine`), repositories (`SubscriptionRepository`), measurement engines, local persistence (`PulseNetDatabase`), and report exporters (`IspEvidenceReportExporter`).


| ID | Severity | Status | Component / File Path | Finding & Root Cause | Required Remediation | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `ARCH-01` | `P0` | `OPEN` | `SubscriptionStateMachine.kt` / `SubscriptionRepository.kt` | `[Inspect: Verify single source of truth between local Room cache, Google Play Billing, and Firebase cloud sync; check for split-brain entitlement states]` | Enforce unidirectional state transitions in `SubscriptionStateMachine` backed by `SubscriptionRepository` with deterministic conflict resolution. | Unit tests covering all state transitions & offline/online sync edges. |
| `ARCH-02` | `P1` | `OPEN` | Measurement Runner / Coroutine Scopes | `[Inspect: Check lifecycle scoping of active download/upload/ping jobs during Activity/Fragment recreation or cancellation]` | Bind measurement jobs to structured `CoroutineScope` with explicit socket/stream `Closeable` cleanup in `finally` blocks. | Cancellation & leak test verifying zero dangling sockets/threads. |
| `ARCH-03` | `P1` | `OPEN` | `SubscriptionPaywallScreen.kt` | `[Inspect: Ensure UI layer only observes immutable UI state and emits intents rather than invoking BillingClient or DB directly]` | Route all purchase, restore, and entitlement queries strictly through ViewModel -> `SubscriptionRepository`. | Static import review + Compose UI state test. |
| `ARCH-04` | `P2` | `OPEN` | Shared Domain / Web-First Parity | `[Inspect: Compare Android measurement/entitlement contracts against web-first specs in docs/]` | Extract platform-agnostic models and validation contracts cleanly from Android framework dependencies. | Clean module dependency graph check. |


---


### Domain B: Code Quality
**Scope:** Type safety, nullability hygiene, exception handling, magic numbers, dead/stub code, and observability.


| ID | Severity | Status | Component / File Path | Finding & Root Cause | Required Remediation | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `QUAL-01` | `P1` | `OPEN` | Network & Billing Error Handlers | `[Inspect: Locate generic catch (e: Exception) blocks that swallow errors or map failures to raw strings]` | Introduce sealed domain error hierarchies (`NetworkDiagnosticError`, `BillingEntitlementError`) with actionable error codes. | Unit tests asserting typed error mapping on HTTP/DNS/Billing faults. |
| `QUAL-02` | `P1` | `OPEN` | Codebase-wide (`!!`, unsafe `as`) | `[Inspect: Search for force-unwraps (!!) and unchecked casts across measurement, DB, and UI layers]` | Replace `!!` and unsafe casts with safe calls, `requireNotNull` with diagnostic context, or default fallbacks. | Zero `!!` in production source sets (`src/main`). |
| `QUAL-03` | `P2` | `OPEN` | Measurement & Retry Constants | `[Inspect: Identify hardcoded timeouts, buffer sizes, retry counts, and endpoint URLs scattered across classes]` | Centralize tunable parameters into typed configuration objects (`MeasurementConfig`, `NetworkValidationPolicy`). | Code review & `detekt` / `ktlint` clean pass. |
| `QUAL-04` | `P2` | `OPEN` | Unused Stubs & Imports | `[Inspect: Identify unreferenced prototype helpers, commented-out blocks, and unused resources]` | Remove dead code and unused resources; document intentional extension hooks clearly. | `./gradlew lint` reports zero unused code/resource warnings in touched files. |


---


### Domain C: Security
**Scope:** `OkHttp` redirect and DNS validation, TLS enforcement, PII/IP redaction in `IspEvidenceReportExporter`, secret hygiene, and release entitlement protection.


| ID | Severity | Status | Component / File Path | Finding & Root Cause | Required Remediation | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `SEC-01` | `P0` | `OPEN` | `OkHttp` Client / Redirect & DNS Validator | `[Inspect: Audit OkHttp redirect handling (cross-host/scheme downgrades, redirect loops, private/loopback IP SSRF) and custom Dns resolution]` | Disable unsafe automatic cross-origin/HTTP-downgrade redirects; validate resolved `InetAddress` against loopback, link-local, RFC1918 private, and multicast ranges before connecting. | Unit tests with `MockWebServer` & fake `Dns` verifying SSRF/downgrade rejection. |
| `SEC-02` | `P0` | `OPEN` | `IspEvidenceReportExporter.kt` | `[Inspect: Check exported JSON/CSV/PDF/Markdown ISP reports for unredacted public/local IPv4/IPv6 addresses, BSSID/SSID, GPS coordinates, device IDs, or user emails]` | Implement deterministic PII/network redaction filter by default (masking IP octets/hextets, BSSID, and account identifiers) with explicit user opt-in disclosure. | Unit tests verifying exported payloads contain zero raw PII/secrets when redacted. |
| `SEC-03` | `P0` | `OPEN` | Billing / Local Entitlement Testing Hooks | `[Inspect: Verify local entitlement test overrides / debug unlock flags cannot be activated in release builds]` | Isolate mock/local entitlement providers strictly to `debug` / `test` source sets (`BuildConfig.DEBUG` gated) and verify Play Billing signatures/tokens. | Release variant bytecode/source audit confirming zero test-bypass classes in `release`. |
| `SEC-04` | `P0` | `OPEN` | `AndroidManifest.xml` & Network Security Config | `[Inspect: Check android:usesCleartextTraffic, android:allowBackup, exported components, and network_security_config.xml]` | Set `android:usesCleartextTraffic="false"`, `android:allowBackup="false"` (or strict backup rules), restrict `exported="true"` to entrypoints, and pin/enforce TLS 1.2+. | `./gradlew lint` security checks + manifest inspection pass. |
| `SEC-05` | `P1` | `OPEN` | Secrets & Firebase / API Configs | `[Inspect: Scan git history and config files for committed API keys, keystore passwords, or service account JSONs]` | Move all signing and environment secrets to `local.properties` / CI environment variables; verify `.gitignore` coverage. | Secret scan across working tree and recent commits returns 0 hits. |


---


### Domain D: Testing
**Scope:** Automated unit tests, `Room` v1–v5 migration tests, `OkHttp` mock server tests, and Compose UI verification.


| ID | Severity | Status | Component / File Path | Finding & Root Cause | Required Remediation | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `TEST-01` | `P0` | `OPEN` | `PulseNetDatabase` (`Room` v1–v5) | `[Inspect: Check existing schema JSON exports and migration paths 1->2, 2->3, 3->4, 4->5]` | Export `Room` schemas for v1–v5 and implement `MigrationTestHelper` tests validating incremental (`1->2->3->4->5`) and destructive-free upgrades with fixture rows. | `./gradlew testDebugUnitTest` (Robolectric) or `connectedCheck` passes all v1–v5 migrations. |
| `TEST-02` | `P1` | `OPEN` | `SubscriptionStateMachine` & `SubscriptionRepository` | `[Inspect: Measure current test coverage for trial, active, grace period, account hold, expired, and revoked transitions]` | Add deterministic table-driven unit tests covering every valid/invalid state transition, idempotent replay, and cache expiry. | 100% branch coverage on `SubscriptionStateMachine`. |
| `TEST-03` | `P1` | `OPEN` | Network Measurement & Validator Suite | `[Inspect: Identify tests relying on live internet endpoints causing flakiness or CI failures]` | Replace live endpoints in unit tests with `MockWebServer`, deterministic byte streams, and `TestCoroutineScheduler`. | Offline test run (`--offline` / airplane mode) passes 100%. |
| `TEST-04` | `P2` | `OPEN` | `SubscriptionPaywallScreen` & Export Flow | `[Inspect: Check Robolectric / Compose UI test coverage for paywall states and report export actions]` | Add Compose UI tests verifying loading, active-pro, error, and redacted-export states. | `./gradlew testDebugUnitTest` passes all UI tests cleanly. |


---


### Domain E: Performance
**Scope:** Throughput measurement precision, dispatcher/thread allocation, memory footprint, database indexing, and UI recomposition efficiency.


| ID | Severity | Status | Component / File Path | Finding & Root Cause | Required Remediation | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `PERF-01` | `P1` | `OPEN` | Download / Upload Throughput Engine | `[Inspect: Audit socket buffer sizes, System.nanoTime() vs currentTimeMillis(), warmup exclusion, and stream allocation overhead]` | Use monotonic `System.nanoTime()`, reusable pooled byte buffers on `Dispatchers.IO`, and exclude TCP slow-start warmup windows from steady-state Mbps calculation. | Benchmark / `iperf3` calibration harness verification within target error margin. |
| `PERF-02` | `P1` | `OPEN` | `PulseNetDatabase` Queries & History Exports | `[Inspect: Check for main-thread DB access, missing indices on timestamp/sessionId, and unbounded SELECT * loads]` | Add indices on query filter/sort columns, paginate history queries, and stream large exports incrementally. | StrictMode disk-read/write check + query `EXPLAIN QUERY PLAN` review. |
| `PERF-03` | `P2` | `OPEN` | Live Speed Gauge & Compose UI | `[Inspect: Check high-frequency gauge updates (e.g., 60Hz+ state emissions) causing full-screen recompositions]` | Throttle UI telemetry snapshots (e.g., 15–30 FPS) and pass stable/immutable state primitives to gauge composables. | Compose layout/recomposition inspection shows isolated gauge redraws. |


---


### Domain F: Deployment
**Scope:** Gradle build configuration, R8/ProGuard shrinker rules, APK/AAB signing, and GitHub Actions CI/CD automation.


| ID | Severity | Status | Component / File Path | Finding & Root Cause | Required Remediation | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `DEP-01` | `P0` | `OPEN` | `app/build.gradle(.kts)` & `proguard-rules.pro` | `[Inspect: Verify minifyEnabled = true, shrinkResources = true, and explicit R8 keep rules for OkHttp, Room, Serialization, Firebase, and Play Billing]` | Enable R8 minification & resource shrinking for `release`; add verified `-keep` rules for reflection/serialization/billing models and strip debug logs. | `./gradlew assembleRelease` succeeds and release artifact passes smoke launch test. |
| `DEP-02` | `P0` | `OPEN` | `.github/workflows/` CI Pipeline | `[Inspect: Check if CI workflow exists and enforces lint, unit tests, schema validation, and release dry-run builds]` | Configure GitHub Actions workflow running `./gradlew lintDebug testDebugUnitTest assembleRelease` with Gradle caching on every PR and push to `main`. | Green CI workflow execution log on clean checkout. |
| `DEP-03` | `P1` | `OPEN` | Gradle Wrapper, SDK & Dependency Hygiene | `[Inspect: Audit compileSdk, targetSdk, minSdk, AGP, Kotlin, and Gradle wrapper integrity]` | Pin deterministic dependency versions via `libs.versions.toml`, verify Gradle wrapper checksums, and resolve deprecated API warnings. | `./gradlew dependencies` & clean build succeed with zero resolution conflicts. |
| `DEP-04` | `P2` | `OPEN` | Release Rollback & Calibration Runbook | `[Inspect: Check deployment docs for Play Console staged rollout and iperf3 server calibration steps]` | Document staged rollout gates (1% -> 5% -> 20% -> 100%), Crashlytics/ANR halt thresholds, and calibration server setup. | Runbook reviewed and linked in `README.md`. |


---


### Domain G: Documentation
**Scope:** Alignment between `README.md`, architectural docs, agent context files (`AGENTS.md` / `.cursorrules`), and actual repository state.


| ID | Severity | Status | Component / File Path | Finding & Root Cause | Required Remediation | Verification Gate |
| :--- | :---: | :---: | :--- | :--- | :--- | :--- |
| `DOC-01` | `P1` | `OPEN` | `README.md` | `[Inspect: Compare README.md feature claims against implemented code in src/]` | Rewrite root `README.md` with an explicit **Implemented vs. Planned Matrix**, exact build/test commands, architecture diagram, and security/privacy guarantees. | Manual cross-check confirming 100% of "Implemented" items exist in `src/`. |
| `DOC-02` | `P2` | `OPEN` | `AGENTS.md` / Developer Setup Guide | `[Inspect: Verify AI coding agents and new contributors have clear module maps, invariants, and test commands]` | Add/update `AGENTS.md` documenting module boundaries, `Room` migration rules, redaction invariants, and mandatory pre-commit verification commands. | Agent dry-run successfully locates modules and runs test suite using only docs. |


---


## 3. Agent Execution & Verification Log


> **Agent Instructions:** Record every command executed during Phases 1–4 below with exact exit codes and key metrics.


| Phase | Command Executed | Exit Code | Key Output / Evidence |
| :--- | :--- | :---: | :--- |
| Phase 1 (Recon) | `git status && git rev-parse HEAD` | `—` | `[Populate during execution]` |
| Phase 2 (`P0` Fixes) | `./gradlew lintDebug` | `—` | `[Populate during execution]` |
| Phase 3 (`P1` & Tests) | `./gradlew testDebugUnitTest` | `—` | `[Populate during execution]` |
| Phase 4 (Release Gate) | `./gradlew assembleRelease` | `—` | `[Populate during execution]` |


---


## 4. Sign-Off & Remaining External Dependencies


- [ ] **Phase 1 Complete:** All 7 domains audited with file/line citations populated above.
- [ ] **Phase 2 Complete:** Zero open `P0` findings across Security, `Room` v1–v5 migrations, and Release/R8 builds.
- [ ] **Phase 3 Complete:** All `P1` architectural/performance fixes applied and unit/migration tests passing offline.
- [ ] **Phase 4 Complete:** `README.md` accurately distinguishes implemented vs. planned features; final scores updated.


### External / Out-of-Repo Items (Cannot Be Automated Solely in Code)
* **Google Play Console:** Configure real subscription product IDs, base plans, offers, and Real-Time Developer Notifications (RTDN).
* **Firebase Project:** Provision production `google-services.json`, Firestore security rules, and Cloud Function receipt verification.
* **Calibration Lab:** Run controlled throughput/latency validation against dedicated `iperf3` / HTTP reference nodes under simulated packet loss and jitter.