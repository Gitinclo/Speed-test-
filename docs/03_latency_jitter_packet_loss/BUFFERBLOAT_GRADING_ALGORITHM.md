# Bufferbloat Grading Algorithm Specification

> **Document ID:** `ST-03-03`  
> **Domain 03:** Latency, Jitter, Packet Loss & Bufferbloat  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Loaded Latency & Bufferbloat](./LOADED_LATENCY_AND_BUFFERBLOAT.md) · [Next: RPM Round-Trips Per Minute →](./RPM_ROUND_TRIPS_PER_MINUTE.md)

---

## 1. Grading Philosophy

Raw milliseconds of loaded latency are hard for non-specialist users to interpret because a `45 ms` loaded ping is outstanding on a `40 ms` idle link (`+5 ms` bloat) but poor on a `5 ms` idle fiber link (`+40 ms` bloat). Therefore, **PulseNet** and **Speed-test-** grade Bufferbloat strictly on the **worst-case latency inflation delta** above idle ping, aligned with the industry-standard **Waveform Bufferbloat Scale (A+ through F)**.

---

## 2. Mathematical Formula (`SpeedMath`)

Given:
- $L_{\text{idle}}$ = idle baseline ping (`pingMs`, ms)
- $L_{\text{down}}$ = optional median loaded download RTT (`loadedDownloadPingMs`, ms)
- $L_{\text{up}}$ = optional median loaded upload RTT (`loadedUploadPingMs`, ms)

### Step 1: Non-Negative Directional Inflation (`computeBufferbloatDeltaMs`)
$$\Delta_{\text{down}} = \max(0.0,\; L_{\text{down}} - L_{\text{idle}})$$
$$\Delta_{\text{up}} = \max(0.0,\; L_{\text{up}} - L_{\text{idle}})$$

If neither $L_{\text{down}}$ nor $L_{\text{up}}$ was measured, the delta is `null` (no grade fabricated). If only one direction succeeded, that direction's delta is used. When both exist, worst-case inflation governs interactive user experience:

$$\Delta_{\text{bloat}} = \max(\Delta_{\text{down}},\; \Delta_{\text{up}})$$

### Step 2: Grade Classification (`computeBufferbloatGrade`)

| Grade | Enum / Code | Latency Inflation $\Delta_{\text{bloat}}$ | Real-Time Quality Assessment | Recommended UI Accent |
| :---: | :---: | :---: | --- | --- |
| **A+** | `A_PLUS` (`"A+"`) | `< 5.0 ms` | Virtually zero queue bloat; ideal for competitive gaming & VoIP | Signal Emerald (`#10B981`) |
| **A** | `A` (`"A"`) | `5.0 ms <= Δ < 30.0 ms` | Excellent active queue control; low-latency calls under heavy load | Signal Emerald (`#10B981`) |
| **B** | `B` (`"B"`) | `30.0 ms <= Δ < 60.0 ms` | Good general responsiveness; slight latency rise during saturation | Electric Cyan (`#00E5FF`) |
| **C** | `C` (`"C"`) | `60.0 ms <= Δ < 200.0 ms` | Noticeable bufferbloat; gaming jitter and voice lag under full load | Amber Pulse (`#F59E0B`) |
| **D** | `D` (`"D"`) | `200.0 ms <= Δ < 400.0 ms` | Heavy router queue bloat; video calls stutter when link is busy | Amber / Orange Warning |
| **F** | `F` (`"F"`) | `>= 400.0 ms` | Severe bufferbloat; interactive traffic stalls during bulk transfers | Crimson Alert (`#EF4444`) |

---

## 3. Edge Cases & Boundary Invariants

1. **Loaded RTT Slightly Below Idle RTT:** Because routing variance can occasionally yield $L_{\text{loaded}} = 14.2\text{ ms}$ when $L_{\text{idle}} = 15.0\text{ ms}$, each directional delta clamps via `.coerceAtLeast(0.0)` so negative bloat never occurs and grades cleanly as `A+`.
2. **Exact Threshold Boundaries:** All intervals are strictly left-closed, right-open (`< 5.0`, `< 30.0`, `< 60.0`, `< 200.0`, `< 400.0`). Thus:
   - `4.99 ms` → `A+`, `5.00 ms` → `A`
   - `29.99 ms` → `A`, `30.00 ms` → `B`
   - `59.99 ms` → `B`, `60.00 ms` → `C`
   - `199.99 ms` → `C`, `200.00 ms` → `D`
   - `399.99 ms` → `D`, `400.00 ms` → `F`
3. **Missing Loaded Measurements:** Returns `null` rather than defaulting to `A+` or `F`; `BufferbloatCard` and `SpeedTestShareExporter` display `"Not measured"` cleanly.

---

## 4. Verification Matrix

Verified in `BufferbloatAndPrivacyTest` and `SpeedMathTest`:
- Boundary tests at `0.0`, `4.9`, `5.0`, `29.9`, `30.0`, `59.9`, `60.0`, `199.9`, `200.0`, `399.9`, `400.0`, and `850.0` ms.
- Asymmetric tests verifying `max(downDelta, upDelta)` picks uplink bloat when upload delta dominates download delta.
- Nullability tests verifying `(null, null)` returns `null`.

---

## 5. Related Specifications

- [Loaded Latency & Bufferbloat](./LOADED_LATENCY_AND_BUFFERBLOAT.md)
- [Bufferbloat Grade Badge Design](../09_ui_ux_and_visualization/BUFFERBLOAT_GRADE_BADGE_DESIGN.md)
- [Bufferbloat Latency Inflation Ratio](../15_algorithms_and_math_models/BUFFERBLOAT_LATENCY_INFLATION_RATIO.md)
