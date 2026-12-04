# Real-Time Bandwidth Line Chart & Sparkline Specification

> **Document ID:** `ST-09-02`  
> **Domain 09:** UI/UX, Gauges & Data Visualization  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Speedometer Gauge Animation Spec](./SPEEDOMETER_GAUGE_ANIMATION_SPEC.md) · [Next: Logarithmic vs. Linear Scale →](./LOGARITHMIC_VS_LINEAR_SCALE.md)

---

## 1. Purpose

While a single final Mbps number summarizes a speed test, a **real-time dual-series throughput curve** exposes link behavior that averages hide:
- How quickly TCP slow-start ramps during the initial `1.5 s` warm-up window,
- Whether ISP traffic shapers ("PowerBoost" / burst buckets) throttle speeds after 3–5 seconds,
- Micro-stalls caused by Wi-Fi channel interference or cellular tower handovers, and
- Download vs. Upload symmetry over the full elapsed session timeline.

PulseNet implements a native Jetpack Compose Recharts/D3-style Canvas chart in `RealtimeBandwidthChart` (`com.example.ui.components.RealtimeBandwidthChart`).

---

## 2. Visual & Interactive Anatomy

```text
┌─────────────────────────────────────────────────────────────────────────┐
│ REAL-TIME THROUGHPUT                  ● DOWN 342.6 Mbps  ● UP 184.2 Mbps│
│ [Optional Crosshair Tooltip: t = 6.4s     ↓ 351.2 Mbps    ↑ 188.0 Mbps] │
├─────────────────────────────────────────────────────────────────────────┤
│ 500 ┼ ─ ─ ─ ┆ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ┤
│     │ Warm  ┆           ╭──────────────────╮                            │
│ 375 ┼  Up   ┆       ╭───╯     (Cyan DL)    ╰───────────────● (Live)     │
│     │ Zone  ┆   ╭───╯                                                   │
│ 250 ┼ ─ ─ ─ ┆ ──╯─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ┤
│     │       ┆           ╭──────────────────────────────╮ (Emerald UL)   │
│ 125 ┼ ─ ─ ─ ┆ ─ ─ ─ ╭───╯─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ╰───────────●   │
│   0 ┴───────┴───────┴───────────────┴───────────────┴───────────────────┘
│     0s     1.5s    3s              6s              9s              12s
└─────────────────────────────────────────────────────────────────────────┘
```

### 2.1 Dual-Series Visual Coding
- **Download Series:** Electric Cyan (`#00E5FF`) stroke (`2.4.dp`, `StrokeCap.Round`, `StrokeJoin.Round`) + vertical gradient area fill (`alpha = 0.26f → 0.02f → Transparent`).
- **Upload Series:** Signal Emerald (`#10B981`) stroke + vertical gradient area fill plotted on the same elapsed-time X axis (`0..maxDurationMs`) so users can compare downlink and uplink profiles directly.
- **Active Live Head Indicator:** The active series (`ChartActiveSeries.DOWNLOAD` or `UPLOAD`) renders a pulsing outer halo (`scale = 1.0..2.1`, `alpha = 0.55..0.12`, `850 ms` reverse tween) around a solid `3.2.dp` white core.

### 2.2 TCP Slow-Start Warm-Up Zone Overlay
- Whenever `warmUpMillis` (`1,500 ms` default) falls inside `1 .. maxDurationMs`, the chart shades `[leftPx .. warmX]` in translucent `SlateDim` (`0.08f` alpha) bounded by a vertical dashed divider and a compact `"Warm-up"` label so users visually distinguish discarded slow-start samples from steady-state throughput.

---

## 3. Curve Interpolation & Dynamic Nice Axis Scaling

### 3.1 Monotone-Style Horizontal Midpoint Cubic Bezier (`drawSeriesCurve`)
For consecutive screen coordinates $p_0 = (x_0, y_0)$ and $p_1 = (x_1, y_1)$:
$$\text{midX} = \frac{x_0 + x_1}{2}, \qquad \text{cubicTo}(\text{midX},\; y_0,\; \text{midX},\; y_1,\; x_1,\; y_1)$$

This horizontal-tangent cubic spline guarantees **zero vertical overshoot** past local maxima/minima (preventing negative speeds or fake peaks above `yCeiling`) while rendering silky curves at 10 Hz sample density.

### 3.2 Nice Y-Axis Ceiling (`computeNiceAxisMax`)
To prevent jarring axis jumps on every frame, the chart computes a clean human-readable ceiling with **15% headroom** (`target = max(peak * 1.15, minFloor)` where `minFloor = 20.0 Mbps` or `4.0 MB/s`) snapped to `{1.0, 2.0, 2.5, 5.0, 10.0} × 10^n` (e.g., `20, 25, 50, 100, 200, 250, 500, 1000`).

---

## 4. Interactive Touch & Drag Crosshair Scrubbing

- **Tap-to-Inspect / Tap-to-Dismiss:** `detectTapGestures` maps `offset.x` into `[0f..1f]` of the plot area; tapping within `±5%` of the current crosshair dismisses inspection mode.
- **Drag-to-Scrub:** `detectHorizontalDragGestures` smoothly slides the vertical crosshair (`InkPrimary` `0.6f` alpha) across elapsed time, snapping glowing intersection dots onto both Download and Upload curves via `nearestSampleValue()` (within a `±500 ms` tolerance window).
- **Tooltip Strip (`testTag("chart_tooltip_strip")`):** Displays exact `t = X.Xs`, `↓ DL`, and `↑ UL` in the active `SpeedUnit` (`Mbps` or `MB/s`).
- **Auto-Reset:** `LaunchedEffect` clears `scrubFraction` automatically whenever a fresh test session resets both sample lists.

---

## 5. Performance & Accessibility Guardrails

- Sample memory is bounded to `200` points in `SpeedTestEngine.launchSampler`, keeping `drawPath` geometry strictly $O(200)$ per frame (`< 0.5 ms` GPU time).
- Unit conversion (`convertedDown`, `convertedUp`), `yCeiling`, and `maxDurationMs` are memoized via `remember(...)` to minimize recomposition work.
- Accessibility semantics expose `testTag("realtime_bandwidth_chart")`, `contentDescription`, and a live `stateDescription` summarizing latest Download and Upload values.

---

## 6. Related Specifications

- [Speedometer Gauge Animation Spec](./SPEEDOMETER_GAUGE_ANIMATION_SPEC.md)
- [Spline Interpolation Speed Graph](../15_algorithms_and_math_models/SPLINE_INTERPOLATION_SPEED_GRAPH.md)
- [Warm-Up & Slow-Start Trimming](../02_throughput_engines/WARMUP_AND_SLOW_START_TRIMMING.md)
