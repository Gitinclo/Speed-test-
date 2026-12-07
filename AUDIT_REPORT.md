# Comprehensive 7-Domain Engineering Audit Report: `Gitinclo/Speed-test-` (PulseNet)

| Audit Metadata | Value |
| :--- | :--- |
| **Repository** | `https://github.com/Gitinclo/Speed-test-` |
| **Project / Codename** | PulseNet (`com.aistudio.pulsenet.kxwrmq`, `namespace = "com.example"`) + Google Cloud India (`asia-south1`) Control Plane & Spend Kill-Switch |
| **Audit Scope** | Full Stack: Android App (`app/`) + Cloud Control Plane (`cloud/control-plane/`) + GCP Spend Kill-Switch (`cloud/spend-killswitch/`) + Optional Rust Edge (`cloud/edge-rust/`) + Terraform IaC (`infra/terraform/`) + CI/CD (`.github/workflows/`) + Firestore Rules (`firestore.rules`, `firestore.test.js`) + OpenAPI & Governance Docs |
| **Verification Date** | `2026-12-07` (Specification Baseline: `04/12/2026`) |
| **Toolchain Verified** | JDK `21.0.13.1` • Gradle `9.3.1` • AGP `9.1.1` • Kotlin `2.4.21` • KSP `2.3.5` • Room `2.7.0` (`v8`) • Compose BOM `2024.09.00` • OkHttp `4.10.0` • Play Billing `7.1.1` • Firebase BOM `35.1.0` • Node.js `20+` |
| **Verified Automated Gate Totals** | **157 passing tests across 23 suites** (`133` Android JVM/Robolectric tests across `21` suites + `24` Node.js cloud tests at `89.95%` line / `64.45%` branch / `85.00%` function coverage) |
| **Assessment Split** | **In-Repo Engineering & Offline CI Gates:** Verified green on this checkout • **Live Production Readiness:** External GCP, Play Console, Firebase per-variant, and physical hardware prerequisites remain open (Section 4) |

---

## 1. Executive Summary & Honest Scope Boundary

This report separates **commands actually executed on this checkout** from **external operational prerequisites** that cannot run inside an offline workspace.

- **Verified in This Checkout:** `0` Kotlin `!!` force-unwraps, `0` hardcoded secrets, **133/133** Android JVM/Robolectric tests across **21** suites (including forward-only Room `v1→v8` migrations with direct `v6→v7` coverage, the Room-backed **Last Session** dashboard widget, the **Sort/Score/Decide** engine, and RAM/ROM Vitals), **24/24** Node.js control-plane & spend kill-switch tests (`89.95%` line / `64.45%` branch / `85.00%` function coverage), `lintDebug`, `assembleDebug`, R8 Full Mode release shrinking (**7.1 MB** single `classes.dex`), Room `v8` exported schema verification (`8.json`), and fail-closed `verifyReleaseSigningEnv`.
- **Audit Remediation Completed on `2026-12-07` (Independent Audit N1–N7):**
  - **N1 (Fixed):** Added an automatic `keytool` debug-keystore fallback in `.github/workflows/android-ci.yml` and `.github/workflows/16kb_page_alignment_check.yml` so clean GitHub checkouts without `debug.keystore.base64` still build `assembleDebug`.
  - **N2 (Fixed):** Added an isolated manifest (`tests/firestore-rules/package.json`) declaring `@firebase/rules-unit-testing` and `firebase-tools`, and wired a dedicated `firestore-rules` CI job in `.github/workflows/android-ci.yml` running `firestore.test.js` against the local Firestore Emulator.
  - **N3 (Fixed):** Added a direct Room `v6→v8` (`MIGRATION_6_7`) test in `PulseNetHardeningAndMigrationTest.kt`, renamed `openMigratedV5Database` to `openMigratedV8Database`, added a CI gate confirming `app/schemas/.../<version>.json` matches `@Database(version = 8)`, and reconciled docs to list the real committed snapshots (`7.json`, `8.json`).
  - **N4 (Fixed):** Reconciled stale numbers across `README.md`, `AUDIT_REPORT.md`, and `AGENTS.md` (`133` Android / `24` Node tests, `89.95%` line / `64.45%` branch / `85.00%` function coverage, `18` OpenAPI paths in `docs/openapi.yaml`, `>= 16`-char provision token check in `server.mjs:88`, Room `v8`, and removal of obsolete Lifetime Pass SKU references).
  - **N5 (Verified Not a Defect):** Direct inspection of `cloud/edge-rust/src/lib.rs` (lines 274–337) confirms **5 Rust `#[test]` unit tests** already exist (`conn_slot_is_exactly_16_bytes`, `slab_table_reuses_slots_without_growth`, `ipv6_anyip_maps_beyond_16bit_port_ceiling`, `rotating_payload_slab_has_high_entropy_and_wraps`, `parses_pulsenet_speed_test_routes_and_clamps_sizes`). Because `cargo` is not installed in this container, executing `cargo test` remains an external check.
  - **N6 (Documented):** Expanded `docs/INCIDENT_RESPONSE_RUNBOOK.md` Section 5 with per-variant debug/release Firebase project separation, dedicated release `google-services.json`, and switching release builds to `MissingGoogleServicesStrategy.FAIL` alongside the pre-Play package rename.
  - **N7 (Fixed):** Added `.github/dependabot.yml` (Gradle, GitHub Actions, Docker, Firestore rules test npm) and re-verified every documented file/folder path on disk with an automated script.

| Domain | Local Gate Status | Open Local Defects | External / Live Prerequisites | Key Verified Evidence & Known Gaps |
| :--- | :---: | :---: | :---: | :--- |
| **A. Architecture** | `PASS` | 0 | Live GCP & Play wiring | Clean Android MVVM + Room `v8` (5 tables) + DataStore; Node control plane with in-memory, Firestore REST (`firestoreStore.mjs`), and parameterized PostgreSQL (`postgresStore.mjs`) adapters; **18 paths** documented in `docs/openapi.yaml`. |
| **B. Code Quality** | `PASS` | 0 | Optional workspace asset pruning | `0` Kotlin `!!` force-unwraps; portable dynamic Robolectric cache discovery; structured Cloud Logging with PII scrubbing. Note: `public/assets/aistudio/` contains AI Studio workspace attachments that should be excluded before public Play release. |
| **C. Security** | `PASS` (Offline) | 0 | Live App Check, RTDN OIDC, key rotation | Fail-closed production startup (`PULSENET_BILLING_SIGNING_SECRET >= 32`, `PULSENET_DEVICE_PROVISION_TOKEN >= 16`), RS256 Google OIDC RTDN verifier, recurring-only SKU allowlist, Android SSRF/redirect/raw-socket guards, `allowBackup="false"`, default-deny `firestore.rules` matching `FirestorePdfVaultRepository.kt` 1-to-1. Note: `integrityHmacHex` in `firestore.rules` is checked structurally (`size == 64`), not cryptographically inside rules. |
| **D. Testing** | `PASS` | 0 | Emulator CI run, `cargo test`, device tests | **133/133** Android JVM/Robolectric tests (`21` suites, incl. `v1→v8` & direct `v6→v8` Room migrations) + **24/24** Node tests (`89.95%` line / `64.45%` branch / `85.00%` funcs). Known coverage gap: `cloud/spend-killswitch/index.mjs` is at `43.12%` line / `25.00%` function coverage (Cloud Function wrapper); `firestore.test.js` runs in GitHub CI via `tests/firestore-rules/`. |
| **E. Performance** | `PASS` (Build) | 0 | Physical device & netem benchmarks | R8 Full Mode + resource shrinking produces a verified **7.1 MB** single release `classes.dex`; `useLegacyPackaging = false` (16 KB alignment); `Mutex` Room WAL compaction & `8 MB / 15 file` cache LRU. Physical `90/120 Hz` frame timing, `4 GB` RAM soak, and `iperf3`/`tc netem` accuracy calibration have **not** been executed here. |
| **F. Deployment** | `PASS` (Offline) | 0 | Live Terraform, WIF, GitHub Environments | CI debug keystore `keytool` fallback added (`android-ci.yml`, `16kb_page_alignment_check.yml`); Room schema gate & Firestore emulator job added; `.github/dependabot.yml` added; `verifyReleaseSigningEnv` blocks unsigned release builds. Action SHA pinning and live GCP/WIF deployment remain external ops steps. |
| **G. Documentation** | `PASS` | 0 | Ongoing sync | `README.md`, `AUDIT_REPORT.md`, `AGENTS.md`, and `docs/INCIDENT_RESPONSE_RUNBOOK.md` reconciled against live command outputs and verified disk paths. |

---

## 2. Verified Command & Execution Log (`2026-12-07`)

Every entry below was executed directly on this checkout on `2026-12-07`:

| Gate | Command Executed | Exit Code | Verified Output |
| :--- | :--- | :---: | :--- |
| Zero Force-Unwrap Scan | `grep -rn '!!' app/src/main/java --exclude-dir=build \|\| echo "ZERO_FORCE_UNWRAPS"` | `0` | `ZERO_FORCE_UNWRAPS` (`0` occurrences). |
| Secret Hygiene Scan | `grep -rnE '(AIza[0-9A-Za-z_-]{35}\|sk-[0-9A-Za-z]{20,}\|ghp_[0-9A-Za-z]{36}\|AKIA[0-9A-Z]{16}\|BEGIN (RSA\|EC\|PRIVATE) KEY)' app/src cloud docs infra .github scripts \|\| echo "ZERO_HARDCODED_SECRETS"` | `0` | `ZERO_HARDCODED_SECRETS` (`0` leaked keys/tokens in scanned paths). |
| Room Schema Snapshot Check | `test -f "app/schemas/com.example.data.local.PulseNetDatabase/8.json"` | `0` | `ROOM_SCHEMA_V8_PRESENT` (`7.json` & `8.json` present on disk). |
| Node Syntax & Coverage Tests | `node --check cloud/control-plane/server.mjs cloud/control-plane/lib/*.mjs cloud/spend-killswitch/index.mjs cloud/spend-killswitch/lib/*.mjs && node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs` | `0` | **24/24 tests passed** (`0` failures, `0` skipped); **`89.95%` line / `64.45%` branch / `85.00%` function coverage** (`postgresStore.mjs` `94.02%`, `responseCache.mjs` `95.96%`, `slabRingLimiter.mjs` `93.41%`, `killswitch.mjs` `95.77%`, `firestoreStore.mjs` `87.99%`, `server.mjs` `85.96%`, `spend-killswitch/index.mjs` `43.12%`). |
| Android Compile, Unit/Robolectric Tests, Lint, R8 & Debug APK | `gradle :app:compileDebugKotlin :app:compileReleaseKotlin :app:testDebugUnitTest :app:lintDebug :app:minifyReleaseWithR8 :app:assembleDebug --console=plain && du -ch app/build/intermediates/dex/release/minifyReleaseWithR8/*.dex` | `0` | `BUILD SUCCESSFUL`; **133/133 tests passed across 21 suites** (`0` failures, `0` errors, `0` skipped); `lintDebug` clean; `assembleDebug` clean; release R8 `classes.dex` = **`7.1 MB`**. |
| Release Signing Preflight Guard | `gradle :app:verifyReleaseSigningEnv --console=plain` | `1` (Expected w/o secrets) | Intentionally blocked unsigned release build citing missing `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD`; configuration cache stored cleanly. |
| Firestore Rules Emulator Suite | Defined in `.github/workflows/android-ci.yml` (`firestore-rules` job) via `tests/firestore-rules/package.json` | `External / CI` | Not executed inside offline container; executes in GitHub Actions against Firebase Firestore Emulator on port `8085`. |
| Rust Edge Unit Tests (`5` tests) | `cargo test` in `cloud/edge-rust/` | `External` | `cargo` is not installed in this container; 5 `#[test]` functions verified present in `cloud/edge-rust/src/lib.rs:274-337`. |
| Signed Release APK / AAB | `gradle :app:assembleRelease :app:bundleRelease` | `External` | Blocked intentionally by `verifyReleaseSigningEnv` until managed CI upload keystore & secrets are provided. |

---

## 3. Remaining External Operational Prerequisites (Before Google Play Launch)

1. **GCP Infrastructure & Secret Manager:** Apply `infra/terraform/` in a live GCP project, configure remote Terraform state locking, and populate Secret Manager with `PULSENET_BILLING_SIGNING_SECRET` (`>= 32` chars), `PULSENET_DEVICE_PROVISION_TOKEN` (`>= 16` chars, `>= 32` recommended), and Pub/Sub OIDC settings.
2. **Per-Variant Firebase & App Check:** Create separate debug and release Firebase projects, add release `google-services.json`, switch release builds from `MissingGoogleServicesStrategy.WARN` to `FAIL`, and verify Firebase App Check enforcement rejects unattested traffic.
3. **Google Play Console & RTDN Sandbox:** Configure recurring-only subscription SKUs (`pulsenet_pro_monthly`, `pulsenet_pro_annual`, `pulsenet_enterprise_monthly`, `pulsenet_enterprise_annual` — no lifetime SKUs), wire Pub/Sub Push OIDC to `POST /v1/billing/rtdn`, and validate live sandbox renewal/cancellation/revocation flows.
4. **One-Time Pre-Play Package/Namespace Rename:** Follow Section 5 of `docs/INCIDENT_RESPONSE_RUNBOOK.md` on a dedicated release branch to replace `com.example` / `com.aistudio.pulsenet.kxwrmq` with permanent reverse-DNS identifiers.
5. **CI Supply-Chain Hardening & Workspace Cleanup:** Configure GitHub branch protection, manual approval on the `production` GitHub Environment, Workload Identity Federation secrets for `cloud-cd.yml`, optional commit-SHA pinning on GitHub Actions, and prune AI Studio workspace attachments (`public/assets/aistudio/`) prior to public Play release.
6. **Physical Hardware Calibration:** Execute `iperf3` / `tc netem` accuracy validation, `4 GB` RAM soak testing, and `90/120 Hz` Compose frame profiling on physical Android devices and archive the real benchmark outputs.
