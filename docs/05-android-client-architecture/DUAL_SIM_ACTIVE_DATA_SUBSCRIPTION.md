# DUAL SIM ACTIVE DATA SUBSCRIPTION

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Android Client Architecture & Jetpack Compose |
| **Component** | PulseNet Kotlin/Compose App, Manual AppContainer DI, Room v7 & WorkManager |
| **Owner** | Android Client Platform Team |
| **Implementation Alignment** | Implemented in app/src/main/java/com/example/ |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **DUAL SIM ACTIVE DATA SUBSCRIPTION** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Google Play Billing 7.1.1 enforces recurring-only plans (Lifetime Pass permanently removed), 9-state `SubscriptionStateMachine`, append-only `billing_audit_ledger`, 64-hex server verification signatures, and Google OIDC `RS256` RTDN validation.

## 3. Domain Invariants & Engineering Guardrails
- Strict **MVVM + Clean Architecture** with manual constructor-injected `AppContainer` (zero reflection-heavy DI frameworks) and unidirectional `StateFlow` + `collectAsStateWithLifecycle`.
- Type-safe **Navigation Compose 2.8.9** with `@Serializable` routes (`PulseNetRoute`), adaptive `NavigationBar` (Compact) / `NavigationRail` (Medium/Expanded), and `Modifier.testTag` coverage on primary controls.
- Local persistence uses **Room 2.7.0 (Schema v7)** with `exportSchema = true`, forward-only migrations `MIGRATION_1_2`..`MIGRATION_6_7`, `speed_test_records`, `network_health_logs`, `billing_audit_ledger`, and hash-chained `integration_audit_ledger`.
- Play Billing **7.1.1** enforces recurring-subscriptions-only tiers (Lifetime Pass permanently removed), mandatory `enableOneTimeProducts()` SDK initialization flag on `PendingPurchasesParams`, and `BuildConfig.DEBUG`-only local preview isolation.
- Zero `!!` force-unwraps across `app/src/main/java` (CI enforced) and typed sealed errors (`NetworkDiagnosticError`, `BillingEntitlementError`).

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/PulseNetApplication.kt`
- `app/src/main/java/com/example/data/local/PulseNetDatabase.kt`
- `app/src/main/java/com/example/ui/PulseNetApp.kt`
- `app/src/main/java/com/example/worker/BackgroundMonitorScheduler.kt`

## 5. Verification, Calibration & Telemetry Gates
- Full Android JVM, Robolectric, Compose UI, cold-start launch, and Room migration suite: `gradle :app:testDebugUnitTest --console=plain`
- Static Kotlin & Android Lint verification: `gradle :app:compileDebugKotlin :app:compileReleaseKotlin :app:lintDebug --console=plain`
- Zero force-unwrap scan: `grep -rn "!!" app/src/main/java --exclude-dir=build`
