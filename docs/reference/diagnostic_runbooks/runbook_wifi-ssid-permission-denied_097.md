# Diagnostic Runbook: Wifi SSID Permission Denied #097

- **Category:** Diagnostic Fault Runbooks
- **Fault Identifier:** `ERR_WIFI_SSID_PERMISSION_DENIED_097`
- **Subsystem:** `SpeedTestEngine` / `ConnectivityMonitor`

## Technical Summary

Root-cause analysis, detection signals, and recovery steps for Wifi SSID Permission Denied.

## Detection & Remediation Matrix

| Signal | Threshold / Trigger | PulseNet Response |
| --- | --- | --- |
| Primary Trigger | `Wifi-SSID-Permission-Denied` | Cancels active `OkHttp` calls via `invokeOnCancellation` |
| Persistence Action | Incomplete run | Excludes aborted measurement from Room `speed_test_records` |
| User Surface | Inline diagnostic card | Explains cause and offers clean single-tap retry |

## Troubleshooting Checklist

1. Inspect active `NetworkCapabilities` (`NET_CAPABILITY_INTERNET`, `NET_CAPABILITY_NOT_METERED`, `NET_CAPABILITY_VALIDATED`).
2. Confirm `Cache-Control: no-store` is preserved end-to-end without intermediate proxy caching.
3. Verify cooperative cancellation leaves zero leaked sockets on `Dispatchers.IO`.
