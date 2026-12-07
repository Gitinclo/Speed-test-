# BILLING LEDGER TAMPER TESTS

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Calibration, Verification & Lab Testing |
| **Component** | Automated Unit/Robolectric Suites, Netem Calibration & Release QA Gates |
| **Owner** | Quality Engineering & Measurement Calibration Team |
| **Implementation Alignment** | Implemented (121 Offline Android Tests + 22 Cloud Tests; Physical Netem/Device Lab Runbooks) |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **BILLING LEDGER TAMPER TESTS** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Google Play Billing 7.1.1 enforces recurring-only plans (Lifetime Pass permanently removed), 9-state `SubscriptionStateMachine`, append-only `billing_audit_ledger`, 64-hex server verification signatures, and Google OIDC `RS256` RTDN validation.

## 3. Domain Invariants & Engineering Guardrails
- All CI tests execute deterministically offline on JVM + Robolectric `4.16.1` without requiring an emulator or live internet access.
- Room migration tests verify schema continuity across every forward migration (`v1 → v7`) without data loss.
- Automated RAM/ROM policy tests validate share-cache LRU pruning (`8 MB` / `15` files), Room WAL compaction, `RGB_565` bitmap bounds, and Play February 2027 compliance without shipping LeakCanary.
- Release R8 build verification runs `:app:compileReleaseKotlin :app:minifyReleaseWithR8` to catch serialization or ProGuard reflection regressions before Play Store upload.
- Physical lab calibration validates throughput accuracy against `tc netem` token-bucket filters and `iperf3` within `±2%`.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/test/java/com/example/ExampleRobolectricTest.kt`
- `app/src/test/java/com/example/PulseNetHardeningAndMigrationTest.kt`
- `app/src/test/java/com/example/PulseNetMemoryAndStorageOptimizationTest.kt`
- `app/src/test/java/com/example/SpeedMathTest.kt`
- `cloud/control-plane/test/control-plane.test.mjs`

## 5. Verification, Calibration & Telemetry Gates
- Full Android test suite (121 tests): `gradle :app:testDebugUnitTest --console=plain`
- Full Cloud test suite (22 tests + coverage): `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Release R8 verification: `gradle :app:minifyReleaseWithR8 --console=plain`
