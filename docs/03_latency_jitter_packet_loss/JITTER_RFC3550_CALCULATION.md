# Jitter & RFC 3550 Calculation Specification

> **Document ID:** `ST-03-05`  
> **Domain 03:** Latency, Jitter, Packet Loss & Bufferbloat  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: RPM Round-Trips Per Minute](./RPM_ROUND_TRIPS_PER_MINUTE.md) · [Next: Inter-Packet Delay Variation (IPDV) →](./INTER_PACKET_DELAY_VARIATION_IPDV.md)

---

## 1. Why Jitter Matters

**Jitter** measures the short-term instability of packet delivery delay. Even a modest `25 ms` average ping will break VoIP audio, WebRTC video conferences, and online games if consecutive packets bounce unpredictably between `12 ms` and `65 ms`—forcing playback de-jitter buffers to expand or drop late frames.

PulseNet's `LatencyTracker.computeStats()` computes **both** industry-standard jitter formulations simultaneously on every latency session:
1. **Mean Consecutive Packet Delay Variation (PDV Jitter)** — primary user-facing metric (`LatencyStats.jitterMs`).
2. **RFC 3550 Section A.8 Smoothed Interarrival Jitter** — standards-aligned VoIP/RTP metric (`LatencyStats.rfc3550JitterMs`).

---

## 2. Prerequisite: Chronological Order Preservation

> [!IMPORTANT]
> Never sort RTT samples before computing jitter! Sorting destroys arrival order and artificially collapses consecutive differences to near zero.

In `LatencyTracker.trimOutliersPreservingOrder(valid)`:
- Transient high-latency spikes are removed by identifying the top-10% (or top-1 for `3..7` samples) **indices** and filtering them out while preserving the exact chronological sequence $[r_0, r_1, \dots, r_{m-1}]$ of the remaining probes.

---

## 3. Mathematical Formulations

Let the trimmed chronological sequence of valid RTT samples be $R = [r_0, r_1, \dots, r_{m-1}]$ (in milliseconds). For $m < 2$, both jitter estimators return `0.0 ms`.

Define the consecutive absolute transit-time differences:
$$D_i = |r_i - r_{i-1}| \quad \text{for } i = 1, \dots, m - 1$$

### 3.1 Consecutive-Delta PDV Jitter (`LatencyStats.jitterMs`)
$$\text{Jitter}_{\text{PDV}} = \frac{1}{m - 1} \sum_{i=1}^{m-1} |r_i - r_{i-1}|$$

- **Strengths:** Intuitive millisecond interpretation directly matching consumer speed-test expectations and `SpeedMath.computePingAndJitter()`.

### 3.2 RFC 3550 Section A.8 Smoothed Interarrival Jitter (`LatencyStats.rfc3550JitterMs`)
Initialized with $J_0 = 0.0$, updated recursively for each $i = 1 \dots m - 1$ with gain factor $1/16$:

$$J_i = J_{i-1} + \frac{D_i - J_{i-1}}{16.0}$$

- **Strengths:** Matches IETF RFC 3550 (RTP) VoIP/WebRTC jitter estimators; smooths isolated spikes with an exponential low-pass filter (`alpha = 0.0625`).

---

## 4. Worked Numerical Test Vector

Given chronologically ordered trimmed RTTs `[20.0, 24.0, 18.0, 22.0]`:
- Consecutive deltas $D$: `[|24 - 20| = 4.0, |18 - 24| = 6.0, |22 - 18| = 4.0]`.
- **PDV Jitter (`jitterMs`):** $(4.0 + 6.0 + 4.0) / 3 = \mathbf{4.6667\text{ ms}}$.
- **RFC 3550 Jitter (`rfc3550JitterMs`):**
  - $J_1 = 0 + (4.0 - 0)/16 = 0.2500$
  - $J_2 = 0.25 + (6.0 - 0.25)/16 = 0.609375$
  - $J_3 = 0.609375 + (4.0 - 0.609375)/16 = \mathbf{0.821289\text{ ms}}$

---

## 5. Quality Thresholds for Real-Time Applications

| Jitter (PDV) | Quality Tier | Impact on VoIP / Gaming / Video Calls |
| :---: | :---: | --- |
| `< 5 ms` | Excellent | Crisp VoIP & competitive gaming; minimal de-jitter buffer needed |
| `5 – 15 ms` | Good | Smooth HD video calls and casual multiplayer |
| `15 – 30 ms` | Fair | Occasional robotic audio or micro-stutters on real-time streams |
| `> 30 ms` | Poor | Packet reordering, voice dropouts, and visible frame freezes |

---

## 6. Related Specifications

- [Idle Latency Measurement](./IDLE_LATENCY_MEASUREMENT.md)
- [RFC 3550 Jitter Estimator Math](../15_algorithms_and_math_models/RFC3550_JITTER_ESTIMATOR_MATH.md)
- [Real-Time Gaming & VoIP MOS Score](./REALTIME_GAMING_VOIP_MOS_SCORE.md)
