# PRO SUBSCRIPTION PAYWALL UX

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | UI/UX, Accessibility & Data Visualization |
| **Component** | PulseNet Material 3 Obsidian Telemetry UI, Canvas Gauges & Adaptive Layouts |
| **Owner** | Design Systems & Jetpack Compose UI Team |
| **Implementation Alignment** | Implemented in app/src/main/java/com/example/ui/ |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **PRO SUBSCRIPTION PAYWALL UX** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Compaction runs under `MemoryAndStorageOptimizer.maintenanceMutex`: trims `network_health_logs` to 500 rows, prunes share cache to `8 MB / 15 files`, and executes `PRAGMA wal_checkpoint(TRUNCATE)` + `PRAGMA optimize`.
- Google Play Billing 7.1.1 enforces recurring-only plans (Lifetime Pass permanently removed), 9-state `SubscriptionStateMachine`, append-only `billing_audit_ledger`, 64-hex server verification signatures, and Google OIDC `RS256` RTDN validation.

## 3. Domain Invariants & Engineering Guardrails
- Material Design 3 dark telemetry palette centralized in `Theme.kt` (no hardcoded hex strings in Composables; high-contrast semantic status tokens).
- All speedometers, sparklines, and empty-state radar illustrations render via zero-bitmap **Jetpack Compose Canvas** (eliminating large raster PNG/JPEG ROM and heap overhead).
- Interactive elements enforce `>= 48dp × 48dp` touch targets, explicit `contentDescription` semantics for TalkBack, and `Modifier.testTag("snake_case")` identifiers for automated UI tests.
- Adaptive responsive layouts switch between bottom `NavigationBar` on `Compact` viewports and side `NavigationRail` with `widthIn(max = 600.dp)` constraints on tablets and foldables.
- Live UI updates are throttled at 10 Hz (`100 ms`) with immutable state snapshots to preserve smooth 60/90/120 Hz frame pacing.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/ui/PulseNetApp.kt`
- `app/src/main/java/com/example/ui/theme/Theme.kt`
- `app/src/main/java/com/example/ui/screens/TestDashboardScreen.kt`
- `app/src/main/java/com/example/ui/screens/DiagnosticsScreen.kt`
- `app/src/main/java/com/example/ui/screens/HistoryScreen.kt`
- `app/src/main/java/com/example/ui/components/MemoryAndStorageVitalsCard.kt`

## 5. Verification, Calibration & Telemetry Gates
- Compose UI & Robolectric screen tests: `gradle :app:testDebugUnitTest --tests "com.example.ExampleRobolectricTest" --console=plain`
- Vitals card & diagnostics scroll/visibility checks in `PulseNetMemoryAndStorageOptimizationTest`.
- Frame timing verification via `adb shell dumpsys gfxinfo com.aistudio.pulsenet.kxwrmq framestats` on physical hardware.
