# Diagnostic Runbook: Mid Test WiFi To Cellular Switch #121

- **Category:** Diagnostic Fault Runbooks
- **Fault Identifier:** `ERR_MID_TEST_WIFI_TO_CELLULAR_SWITCH_121`
- **Subsystem:** `SpeedTestEngine` / `ConnectivityMonitor`

## Technical Summary

Root-cause analysis, detection signals, and recovery steps for Mid Test WiFi To Cellular Switch.

## Detection & Remediation Matrix

| Signal | Threshold / Trigger | PulseNet Response |
| --- | --- | --- |
| Primary Trigger | `Mid-Test-WiFi-To-Cellular-Switch` | Cancels active `OkHttp` calls via `invokeOnCancellation` |
| Persistence Action | Incomplete run | Excludes aborted measurement from Room `speed_test_records` |
| User Surface | Inline diagnostic card | Explains cause and offers clean single-tap retry |

## Troubleshooting Checklist

1. Inspect active `NetworkCapabilities` (`NET_CAPABILITY_INTERNET`, `NET_CAPABILITY_NOT_METERED`, `NET_CAPABILITY_VALIDATED`).
2. Confirm `Cache-Control: no-store` is preserved end-to-end without intermediate proxy caching.
3. Verify cooperative cancellation leaves zero leaked sockets on `Dispatchers.IO`.
