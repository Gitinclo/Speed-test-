# Android API 33 Note: ConnectivityManager-NetworkCallback #041

- **Category:** Android Platform & Play Compliance Notes
- **Android API Scope:** API `33` (within supported `API 26–36` range)
- **Component:** `ConnectivityManager-NetworkCallback`

## Technical Summary

Platform behavior, permission compliance, and lifecycle rules for ConnectivityManager-NetworkCallback on API 33.

## Compliance & Runtime Matrix

| Check | Requirement | PulseNet Implementation |
| --- | --- | --- |
| Permission Posture | Least-privilege | Install-time `INTERNET` + `ACCESS_NETWORK_STATE`; runtime SSID/notifications opt-in only |
| Background Execution | Battery & data safe | `WorkManager` `NetworkType.UNMETERED` safeguard enabled by default |
| Thread Safety | Off main thread | All HTTP/Room/DataStore I/O confined to `Dispatchers.IO` |

## Engineering Notes

1. Never request `READ_EXTERNAL_STORAGE`, `READ_MEDIA_*`, or `ACCESS_BACKGROUND_LOCATION`.
2. Ensure `enableEdgeToEdge()` and `WindowInsets.safeDrawing` prevent system bar overlap on API 33+.
