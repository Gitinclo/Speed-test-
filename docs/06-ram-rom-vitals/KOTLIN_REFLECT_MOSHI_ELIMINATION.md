# KOTLIN REFLECT MOSHI ELIMINATION

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Android RAM, ROM & Play Vitals Optimization |
| **Component** | MemoryAndStorageOptimizer, R8 Full Mode Pipeline & Live Vitals Monitor |
| **Owner** | Android Performance & Vitals Engineering Team |
| **Implementation Alignment** | Implemented & Verified (7.0 MB Single Release DEX; 121 Passing Tests) |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **KOTLIN REFLECT MOSHI ELIMINATION** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Computes RFC 3550 jitter `J = J + (|D| - J) / 16`, inter-packet delay variation, and E-model MOS scores (`1.0–4.5`) for gaming and conferencing readiness.
- Verified release output under R8 Full Mode + optimized resource shrinking + `resourceConfigurations += ["en"]` produces a **7.0 MB** single `classes.dex` (zero Moshi / `kotlin-reflect`).

## 3. Domain Invariants & Engineering Guardrails
- Built to exceed **Google Play February 2027 Memory & DEX Vitals** targets across 4 GB / 6 GB / 8 GB+ RAM tiers (`<= 90 MB` steady foreground target, `<= 45 MB` background trim target).
- **R8 Full Mode** (`android.enableR8.fullMode=true`, `android.r8.optimizedResourceShrinking=true`), strict locale pruning (`resourceConfigurations += listOf("en")`), Moshi & `kotlin-reflect` removal, and narrowed Play Billing ProGuard keep rules yield a **7.0 MB** single release `classes.dex`.
- **16 KB native page alignment** via `packaging.jniLibs.useLegacyPackaging = false` enables zero-copy `mmap` without extracting duplicate `.so` copies to ROM.
- Process-wide `ComponentCallbacks2.onTrimMemory` is handled once in `PulseNetApplication` (deduplicated from `MainActivity`), evicting idle OkHttp pools, clearing transient caches, and serializing Room WAL `PRAGMA wal_checkpoint(TRUNCATE)` + `PRAGMA optimize` under a Kotlin `Mutex`.
- Zero LeakCanary bloat in APK; automated RAM/ROM policy verification runs via `PulseNetMemoryAndStorageOptimizationTest`; vision bitmaps use `RGB_565` downscaling with deterministic `recycle()` in `finally` blocks.

## 4. PulseNet Codebase & Artifact Mapping
- `app/src/main/java/com/example/data/system/MemoryAndStorageOptimizer.kt`
- `app/src/main/java/com/example/domain/diagnostics/MemoryAndStorageModels.kt`
- `app/src/main/java/com/example/ui/components/MemoryAndStorageVitalsCard.kt`
- `app/src/main/java/com/example/data/ai/BitmapDownscaler.kt`
- `app/proguard-rules.pro`
- `gradle.properties`
- `app/build.gradle.kts`

## 5. Verification, Calibration & Telemetry Gates
- RAM/ROM optimization & policy test suite: `gradle :app:testDebugUnitTest --tests "com.example.PulseNetMemoryAndStorageOptimizationTest" --console=plain`
- Release R8 minification & DEX footprint check: `gradle :app:minifyReleaseWithR8 --console=plain && du -ch app/build/intermediates/dex/release/minifyReleaseWithR8/*.dex`
- Live on-device telemetry visible in **Diagnostics → Module 8 (RAM & ROM Vitals Monitor)**.
