# Loaded Latency & Bufferbloat Measurement Specification

> **Document ID:** `ST-03-02`  
> **Domain 03:** Latency, Jitter, Packet Loss & Bufferbloat  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Idle Latency Measurement](./IDLE_LATENCY_MEASUREMENT.md) · [Next: Bufferbloat Grading Algorithm →](./BUFFERBLOAT_GRADING_ALGORITHM.md)

---

## 1. What Is Bufferbloat and Why It Matters More Than Peak Mbps

**Bufferbloat** is excessive queuing delay caused by oversized, unmanaged FIFO packet buffers in consumer routers, cable modems (DOCSIS), Wi-Fi access points, and ISP access concentrators. When a household downloads a large update or uploads cloud photos, an un-shaped FIFO queue fills completely before dropping packets to signal TCP congestion—inflating interactive latency from `15 ms` (idle) to `300–1,200 ms` (loaded).

Users experience this as frozen Zoom/Meet audio, rubber-banding in online games, and sluggish DNS/web browsing **even on a 500 Mbps connection**. Measuring **Loaded Latency** during active download and upload saturation is therefore one of the highest-signal diagnostics a speed test can surface.

---

## 2. Concurrent Probing Architecture (`SpeedTestEngine.launchLoadedLatencyProbe`)

PulseNet measures loaded latency **independently for Download and Upload** rather than collapsing them into a single number, because uplink and downlink router queues behave very differently on asymmetric broadband links:

```text
Bulk Transfer Coroutines (1..8 HTTP/2 Streams)          Loaded Latency Probe Coroutine
──────────────────────────────────────────────          ──────────────────────────────
  t = 0 ms       Start bulk saturation                    Sleep 350 ms (let queues engage)
  t = 350 ms     TCP cwnd ramping / saturating link       probeOnce(pingUrl) ──▶ RTT_1
  t = 800 ms     Steady-state queue occupancy             probeOnce(pingUrl) ──▶ RTT_2
  t = 1250 ms    Steady-state queue occupancy             probeOnce(pingUrl) ──▶ RTT_3
     ...                 ...                                (every 450 ms into
                                                             RollingLatencyWindow[16])
  t = endMs      All workers complete / byte cap hit      cancelAndJoin()
                                                          finalLoadedLatency = median(loadedSamples)
```

### 2.1 Pacing & Window Mechanics
- **Initial Offset (`350 ms`):** Waits briefly after bulk transfer launch so parallel HTTP/2 streams begin filling the bottleneck link before the first loaded probe fires.
- **Probe Cadence (`450 ms`):** Fires lightweight zero-byte HTTP/2 probes via `LatencyTracker.probeOnce(pingUrl)` roughly twice per second—fast enough to capture queue inflation in real time while consuming `< 0.1%` of link bandwidth.
- **Live Display (`RollingLatencyWindow`, capacity `16`):** Each successful finite RTT (`>= 0.0`) updates a thread-safe `ArrayDeque<Double>` bounded to `16` recent samples (`RollingLatencyWindow.DEFAULT_WINDOW_SIZE = 16`). `latestLoadedLatency` publishes `window.snapshotStats().medianMs` into every `TransferProgressUpdate` for real-time telemetry cards.
- **Final Aggregation:** At transfer completion, `TransferOutcome.loadedLatencyMs` computes `SpeedMath.calculateMedian(loadedSamples)` (falling back to `latestLoadedLatency.get()` if needed). Median aggregation prevents a single transient TCP retransmission timeout from distorting the session grade.

---

## 3. Download vs. Upload Loaded Latency Diagnostics

| Observation Pattern | Likely Root Cause | Remediation Guidance |
| --- | --- | --- |
| **Idle 15 ms · DL Loaded 18 ms · UL Loaded 20 ms** | Active Queue Management (FQ-CoDel / CAKE) active or symmetric uncongested fiber | Optimal (`A+` / `A`) for gaming, VoIP, and 4K video calls under load. |
| **Idle 15 ms · DL Loaded 35 ms · UL Loaded 480 ms** | Classic asymmetric cable/DSL/LTE uplink FIFO queue bloat | Enable Smart Queue Management (SQM / CAKE / FQ-CoDel) on router WAN egress set to ~90% of measured upload. |
| **Idle 15 ms · DL Loaded 260 ms · UL Loaded 280 ms** | Saturated Wi-Fi airtime or unmanaged ISP CPE ingress+egress buffers | Test over Ethernet or 5/6 GHz Wi-Fi; enable bidirectional SQM. |
| **Idle 95 ms · DL Loaded 105 ms · UL Loaded 110 ms** | High base propagation delay (e.g., GEO/long-haul routing), NOT router bufferbloat | Low inflation delta (`+15 ms` → Grade `A`), though base RTT impacts twitch gaming. |

---

## 4. Data Persistence & Export Integration

PulseNet persists and exports both directional loaded RTTs alongside idle ping:
- **Room Database (`speed_test_records`, Schema v3):** `loadedDownloadPingMs: Double?`, `loadedUploadPingMs: Double?`, `bufferbloatGrade: String?`.
- **JSON Export (`SpeedTestExportPayload` v1.0):** `loadedDownloadPingMs`, `loadedUploadPingMs`, `bufferbloatGrade`.
- **Shareable PNG Summary Card (`1080×1350`):** Renders `"Grade <X> • ↓<dl>ms ↑<ul_ms>"` in the metadata table.

---

## 5. Related Specifications

- [Bufferbloat Grading Algorithm](./BUFFERBLOAT_GRADING_ALGORITHM.md)
- [Idle Latency Measurement](./IDLE_LATENCY_MEASUREMENT.md)
- [RPM (Round-Trips Per Minute)](./RPM_ROUND_TRIPS_PER_MINUTE.md)
- [Test Case: Severe Bufferbloat 500 ms](../21_qa_calibration_and_accuracy/TEST_CASE_SEVERE_BUFFERBLOAT_500MS.md)
