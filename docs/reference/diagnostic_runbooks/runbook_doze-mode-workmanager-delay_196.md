# Diagnostic Runbook: Doze Mode WorkManager Delay #196

- **Category:** Diagnostic Fault Runbooks
- **Fault Identifier:** `ERR_DOZE_MODE_WORKMANAGER_DELAY_196`
- **Subsystem:** `SpeedTestEngine` / `ConnectivityMonitor`

## Technical Summary

Root-cause analysis, detection signals, and recovery steps for Doze Mode WorkManager Delay.

## Detection & Remediation Matrix

| Signal | Threshold / Trigger | PulseNet Response |
| --- | --- | --- |
| Primary Trigger | `Doze-Mode-WorkManager-Delay` | Cancels active `OkHttp` calls via `invokeOnCancellation` |
| Persistence Action | Incomplete run | Excludes aborted measurement from Room `speed_test_records` |
| User Surface | Inline diagnostic card | Explains cause and offers clean single-tap retry |

## Troubleshooting Checklist

1. Inspect active `NetworkCapabilities` (`NET_CAPABILITY_INTERNET`, `NET_CAPABILITY_NOT_METERED`, `NET_CAPABILITY_VALIDATED`).
2. Confirm `Cache-Control: no-store` is preserved end-to-end without intermediate proxy caching.
3. Verify cooperative cancellation leaves zero leaked sockets on `Dispatchers.IO`.
