---
name: Measurement Accuracy Bug
about: Report throughput, warm-up trimming, unit conversion, or iPerf3/Cloudflare parity discrepancies
title: "[Accuracy] "
labels: ["bug", "measurement-physics"]
assignees: []
---

## 1. Summary of Accuracy Discrepancy
Describe the observed PulseNet download/upload throughput vs. reference ground truth (`iperf3`, Cloudflare Speed Test, or `tc netem` link rate).

## 2. Measurement Comparison
| Metric | PulseNet Reported | Reference Tool (`iperf3` / Cloudflare) | Delta (%) |
| --- | --- | --- | --- |
| Download (Mbps, decimal `1e6` bps) | | | |
| Upload (Mbps, decimal `1e6` bps) | | | |
| Single-Stream Download (Mbps) | | | |
| Test Profile (`Quick` / `Thorough`) | | | |
| Hardware Profile (`Eco` / `Balanced` / `Flagship`) | | | |

## 3. Environment & Network Context
- **Device Model & Android API Level:**
- **PulseNet Version / Build Type (`debug` / `release`):**
- **Transport:** Wi-Fi (2.4 / 5 / 6 GHz) / 5G NR / LTE / USB Ethernet
- **VPN / Private DNS / Custom Server URL:**
- **Server PoP / Cloudflare Colo:**

## 4. Verification Checklist
- [ ] Confirmed `Accept-Encoding: identity` and `Cache-Control: no-store` headers were not altered by a transparent proxy.
- [ ] Confirmed no other heavy downloads/uploads ran concurrently on the LAN.
- [ ] Attached redacted JSON/CSV export (with `redactSensitiveExports = true`, no raw SSID or personal IP).
