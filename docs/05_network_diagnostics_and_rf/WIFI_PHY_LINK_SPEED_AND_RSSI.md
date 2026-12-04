# Wi-Fi PHY Link Speed, Band & RSSI Diagnostics Specification

> **Document ID:** `ST-05-02`  
> **Domain 05:** Network Diagnostics & Quality-of-Experience  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: Connection Type Detection](./CONNECTION_TYPE_DETECTION.md) · [Next: Wi-Fi Channel Width & Interference →](./WIFI_CHANNEL_WIDTH_AND_INTERFERENCE.md)

---

## 1. Purpose

Separating a slow **local Wi-Fi hop** from a slow **upstream ISP link** is impossible without radio-layer link metadata. If a subscriber pays for 1 Gbps fiber but tests over a 2.4 GHz link at `-81 dBm` with a `72 Mbps` PHY rate, the measured `45 Mbps` download reflects local RF attenuation rather than ISP failure.

PulseNet captures real-time Wi-Fi RF telemetry via `ConnectivityMonitor` and evaluates it continuously in `NetworkMonitorWorker` without requesting broad invasive permissions.

---

## 2. Android API Capture Strategy (`ConnectivityMonitor.captureWifiLinkMetrics`)

### 2.1 Modern API 29+ (`Android 10+`) vs. Legacy API 26–28 Fallback
1. Inspect `connectivityManager.activeNetwork` and `getNetworkCapabilities(activeNetwork)`.
2. Extract OS-estimated `linkDownstreamBandwidthKbps` and `linkUpstreamBandwidthKbps` (available for all transports).
3. Verify `caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)`.
4. Retrieve `WifiInfo`:
   - **API 29+ (`Build.VERSION_CODES.Q`):** Prefer `(caps.transportInfo as? WifiInfo)` — modern non-deprecated transport-scoped accessor.
   - **Fallback:** `wifiManager?.connectionInfo` when `transportInfo` is null or on API 26–28.
5. Sanitize hardware readings:
   - `rssiDbm`: kept only when `in -127..-1` (filters invalid `-127` / `0` sentinel values).
   - `linkSpeedMbps`: kept only when `> 0`.
   - `frequencyMhz`: kept only when `> 0`.

### 2.2 Frequency Band Classification (`NetworkMonitorWorker.evaluateHealth`)

| Frequency Range (`frequencyMhz`) | Classified Band | Typical Real-World Throughput Ceiling |
| :---: | :---: | --- |
| `< 4,900 MHz` (e.g., `2,412–2,484 MHz`) | **2.4 GHz** | `20 – 100 Mbps` (high wall penetration, heavy interference) |
| `4,900 – 5,924 MHz` (e.g., `5,180–5,825 MHz`) | **5 GHz** | `200 – 900+ Mbps` (80/160 MHz channels, Wi-Fi 5/6) |
| `>= 5,925 MHz` (e.g., `5,955–7,115 MHz`) | **6 GHz** | `600 – 2,400+ Mbps` (Wi-Fi 6E / Wi-Fi 7 low congestion) |

### 2.3 Privacy-First Optional SSID Resolution
- Reading Wi-Fi SSID on Android requires `ACCESS_FINE_LOCATION` (or `ACCESS_COARSE_LOCATION`).
- PulseNet **never blocks** speed tests or Wi-Fi RF telemetry if location permission is denied. When granted, `resolveWifiSsid()` strips surrounding quotes and filters Android's `"<unknown ssid>"` sentinel; when denied, `wifiSsid` cleanly resolves to `null`.

---

## 3. Additional Transport & Security Flags (`NetworkEnvironment`)

`ConnectivityMonitor.snapshot()` simultaneously surfaces:
- **Transport Type:** `WIFI`, `CELLULAR`, `ETHERNET`, `UNKNOWN`, or `OFFLINE`.
- **Metered Status (`isMetered`):** `!caps.hasCapability(NET_CAPABILITY_NOT_METERED)` — triggers metered-network warnings and data-cap prompts.
- **Validated Internet (`isValidated`):** `caps.hasCapability(NET_CAPABILITY_VALIDATED)` — distinguishes connected-no-internet / captive-portal Wi-Fi from live WAN access.
- **VPN Detection (`isVpn`):** `caps.hasTransport(TRANSPORT_VPN)` — displays a prominent VPN badge in `TelemetryCards` so users know encrypted tunnel overhead/routing may alter latency and server region.

---

## 4. Automated 24/7 Health Classification (`NetworkMonitorWorker.evaluateHealth`)

Every 15 minutes (or on manual "Check Now"), `NetworkMonitorWorker` combines `ConnectivityMonitor` RF telemetry with a single lightweight zero-byte ping from `LatencyTracker`:

| Condition | Assigned `HealthStatus` | Diagnostic Summary Pattern |
| --- | :---: | --- |
| `!isConnected \|\| OFFLINE` | `OFFLINE` | `"No active internet connectivity"` |
| Non-Wi-Fi & `isMetered` | `METERED_FALLBACK` | `"Wi-Fi disconnected; on metered CELLULAR • <ping> ms"` |
| Non-Wi-Fi & Unmetered | `HEALTHY` | `"Connected via ETHERNET • <ping> ms"` |
| Wi-Fi & `!isValidated` | `DEGRADED` | `"Wi-Fi connected without validated internet access"` |
| `rssiDbm < -75` AND `pingMs > 120.0` | `DEGRADED` | `"Weak Wi-Fi signal & high latency (-80 dBm • ...)"` |
| `rssiDbm < -75` | `DEGRADED` | `"Weak Wi-Fi signal (-79 dBm • 72 Mbps PHY • 2.4 GHz)"` |
| `pingMs > 120.0` | `DEGRADED` | `"Elevated Wi-Fi latency (... • 165 ms ping)"` |
| `pingMs == null` (probe failed) | `DEGRADED` | `"Wi-Fi link up; edge ping unreachable (...)"` |
| Otherwise | `HEALTHY` | `"Wi-Fi healthy (-54 dBm • 866 Mbps PHY • 5 GHz • 14 ms ping)"` |

---

## 5. Mid-Test Transport Handover Protection

`ConnectivityMonitor.observeMidTestSwitch(initialTransport, initialHandle)` registers a `ConnectivityManager.NetworkCallback` monitoring `onAvailable`, `onCapabilitiesChanged`, and `onLost`. If the OS switches transport (e.g., Wi-Fi → 5G) or changes `networkHandle` mid-benchmark, it emits `NetworkSwitchSignal.SwitchedTransport` or `NetworkSwitchSignal.ConnectionLost` so the active test aborts immediately instead of saving corrupted mixed-transport metrics.

---

## 6. Related Specifications

- [Android ConnectivityManager Callbacks](../18_mobile_app_architecture/ANDROID_CONNECTIVITYMANAGER_CALLBACKS.md)
- [Wi-Fi Standards 802.11be/ax/ac](../13_wifi_and_lan_diagnostics/WIFI_STANDARDS_80211_BE_AX_AC.md)
- [VPN & Proxy Detection](./VPN_AND_PROXY_DETECTION.md)
- [Android Kotlin Coroutines Engine](../18_mobile_app_architecture/ANDROID_KOTLIN_COROUTINES_ENGINE.md)
