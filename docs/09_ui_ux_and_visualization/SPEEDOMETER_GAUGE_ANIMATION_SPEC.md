# Speedometer Gauge Animation & Calibration Specification

> **Document ID:** `ST-09-01`  
> **Domain 09:** UI/UX, Gauges & Data Visualization  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [Next: Realtime Sparkline Graph Spec →](./REALTIME_SPARKLINE_GRAPH_SPEC.md)

---

## 1. Visual & Ergonomic Purpose

A linear `0–1000 Mbps` speedometer fails real-world users: a `35 Mbps` 4G LTE connection barely moves the needle `3.5%` off zero, making the instrument look broken. Conversely, capping the dial at `100 Mbps` pins modern fiber and Wi-Fi 6E links at the ceiling.

PulseNet's `CircularSpeedGauge` (`com.example.ui.components.CircularSpeedGauge`) solves this with a **270-degree piece-wise non-linear calibrated dial**, damped spring needle physics, dual-layer luminous sweep bloom, a peak-hold indicator, and zero-jank 60 fps Canvas rendering.

---

## 2. Piece-Wise Non-Linear Scale Calibration (`SpeedMath.speedToGaugeProgress`)

The dial sweeps clockwise across **`270°`** starting at **`135°`** (bottom-left) and ending at **`405°` (`45°`, bottom-right)** using 7 linear-interpolated brackets:

| Calibrated Mbps | Equivalent MB/s | Dial Fraction `[0.0..1.0]` | Dial Angle (`135° + f × 270°`) | Scale Label (`Mbps` / `MB/s`) |
| :---: | :---: | :---: | :---: | :---: |
| `0` | `0` | `0.00` | `135.0°` | `"0"` / `"0"` |
| `10` | `1.25` | `0.16` | `178.2°` | `"10"` / `"1.2"` |
| `25` | `3.125` | `0.30` | `216.0°` | `"25"` / `"3"` |
| `50` | `6.25` | `0.45` | `256.5°` | `"50"` / `"6"` |
| `100` | `12.5` | `0.60` | `297.0°` | `"100"` / `"12"` |
| `250` | `31.25` | `0.74` | `334.8°` | `"250"` / `"31"` |
| `500` | `62.5` | `0.87` | `369.9°` | `"500"` / `"62"` |
| `1000+` | `125+` | `1.00` | `405.0°` | `"1G"` / `"125"` |

This allocates **60% of visual sweep** to `0–100 Mbps` (giving mobile/DSL/cable users vivid needle deflection) while smoothly reserving **40% of sweep** for `100–1000+ Mbps` fiber/5G.

---

## 3. Layered Canvas Rendering Pipeline

Rendered strictly inside a square `Canvas` (`aspectRatio(1f)`, `sizeIn(maxWidth = 324.dp, maxHeight = 324.dp)`) using `DrawScope.size` dynamically (never hardcoded pixel dimensions):

1. **Ambient Radial Halo:** Soft centered `Brush.radialGradient` pulsing between `alpha = 0.08f..0.22f` (`950 ms` reverse tween) while `isActive == true`, resting at `0.06f` when idle.
2. **Inner Instrument Bezel:** Translucent `CardElevated` (`0.72f` alpha) circle with `1.dp` `GraphiteBorder` hairline.
3. **Recessed Outer Track Groove:** Dual-stroke `270°` background arc (`ObsidianBg` outer groove + `GraphiteBorder` `14.dp` inner channel, `StrokeCap.Round`).
4. **48 Radial Graduation Ticks:** Drawn along the inner arc perimeter (`isMajor = i % 6 == 0`, `8.dp` major vs. `4.dp` minor); ticks illuminate with `animatedAccent` as the animated sweep crosses them.
5. **Calibrated Numeric Scale Labels:** Placed at `labelRadius = arcRadius - strokePx * 1.52f` using `rememberTextMeasurer()` in `JetBrainsMonoFontFamily` (`10.sp`), dynamically updating labels when the user toggles `Mbps` ↔ `MB/s`.
6. **Rotated Luminous Progress Sweep:** Canvas `rotate(degrees = 135f, pivot = center)` aligns `Brush.sweepGradient` cleanly from angle `0°` (avoiding the classic 0°/360° gradient seam glitch), painting both an outer bloom halo (`strokePx + 9.dp`) and razor-sharp primary arc (`strokePx`).
7. **Peak-Hold Notch (`AmberPulse`):** Radial `2.6.dp` marker tracking the session's highest observed speed across the arc (`animatedPeakFraction`).
8. **Tapered Precision Pointer Needle + Tip Orb:** Triangular `Path` aligned to `needleAngleDeg = 135° + activeSweep` with a luminous accent orb at `arcRadius`.

---

## 4. Motion & Spring Physics

| Animated Property | Spec | Rationale |
| --- | --- | --- |
| `animatedFraction` (arc & needle) | `spring(stiffness = StiffnessLow, dampingRatio = DampingRatioNoBouncy)` | Smooths `10 Hz` network updates into fluid `60–120 Hz` motion without artificial overshoot. |
| `animatedSpeedMbps` (central digits) | `spring(stiffness = StiffnessMediumLow, dampingRatio = DampingRatioNoBouncy)` | Keeps tabular numeric readout tightly synchronized with needle deflection. |
| `animatedAccent` (phase color) | `tween(durationMillis = 260)` | Seamless transition between Cyan (`DOWNLOAD`), Emerald (`UPLOAD`), and Amber (`PING`). |
| `activePulseAlpha` | `infiniteRepeatable(tween(950), Reverse)` | Subtle living-instrument cue during active measurements. |

---

## 5. Accessibility & Central Digital Readout

- **Tabular Numerics:** Displays `0.0` when idle, `%.1f` under `1000`, and `%.0f` at `>= 1000` inside `displayLarge` (`maxLines = 1`) so digits never jitter horizontally.
- **Phase & Warm-Up Context:** Displays a phase pill (`IDLE`, `PING`, `DOWNLOAD`, `UPLOAD`, `SUMMARY`), optional peak readout, `LinearProgressIndicator(phaseProgress)`, and a `WARM-UP` / `STEADY` badge while active.
- **TalkBack Semantics:** Exposes `testTag("circular_speed_gauge")`, `contentDescription`, and dynamic `stateDescription = "$phaseLabel $formattedValue $unitLabel"`.

---

## 6. Related Specifications

- [Realtime Sparkline Graph Spec](./REALTIME_SPARKLINE_GRAPH_SPEC.md)
- [Logarithmic vs. Linear Scale](./LOGARITHMIC_VS_LINEAR_SCALE.md)
- [UX Performance 60fps Budget](./UX_PERFORMANCE_60FPS_BUDGET.md)
- [Dark Mode & High-Contrast UI](./DARK_MODE_AND_HIGH_CONTRAST_UI.md)
