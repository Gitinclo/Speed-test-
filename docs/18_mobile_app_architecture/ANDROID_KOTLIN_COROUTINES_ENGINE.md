# Android Kotlin Coroutines & WorkManager Engine Specification

> **Document ID:** `ST-18-02`  
> **Domain 18:** Mobile App Architecture  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: iOS Swift Concurrency Engine](./IOS_SWIFT_CONCURRENCY_NETWORK_ENGINE.md) · [Next: React Native & Flutter Bridge Spec →](./REACT_NATIVE_FLUTTER_BRIDGE_SPEC.md)

---

## 1. Structured Concurrency Architecture

PulseNet executes all network benchmarking, latency tracking, connectivity observation, and background Wi-Fi health monitoring using **Kotlin Coroutines + Flow** with strict dispatcher isolation so the Compose main thread never blocks on socket I/O or Room queries:

| Dispatcher / Executor | Subsystems Assigned | Rationale |
| --- | --- | --- |
| **`Dispatchers.Main.immediate`** | Jetpack Compose UI, `StateFlow` emission, `Intent.createChooser` launch | Keeps 60–120 fps gauge animations and touch scrubbing completely fluid. |
| **`Dispatchers.IO`** | Parallel OkHttp workers (`1..8`), `LatencyTracker` HTTP/TCP probes, `NetworkMonitorWorker`, Room DB writes, `FileProvider` PNG/JSON file I/O | Absorbs blocking socket reads/writes and disk I/O without starving CPU pools. |
| **`Dispatchers.Default`** | `10 Hz` (`100 ms`) throughput sampler coroutine (`launchSampler`), `SpeedMath` trimmed-mean & window math | Lightweight CPU sampling isolated from blocked I/O threads so timer cadence remains crisp. |
| **Android System Callback Thread** | `ConnectivityManager.NetworkCallback` bridged via `callbackFlow` + `awaitClose` | Guarantees clean callback unregistration whenever the collecting coroutine cancels. |

---

## 2. Reactive `Flow` Contracts

### 2.1 Throughput Streams (`SpeedTestEngine.streamDownload` / `streamUpload`)
- Implemented with `channelFlow` wrapping `measureDownload` / `measureUpload`.
- Inside `coroutineScope { ... }`, three child jobs coordinate under structured concurrency:
  1. `tickerJob` (`launchSampler` at `100 ms` intervals emitting `TransferProgressUpdate`),
  2. `loadedPingJob` (`launchLoadedLatencyProbe` polling `LatencyTracker.probeOnce` every `450 ms`),
  3. `workerJobs` (`(1..streamCount).map { async { ... } }`).
- Once `workerJobs.awaitAll()` completes (time budget or data cap reached), `loadedPingJob?.cancelAndJoin()` and `tickerJob.cancelAndJoin()` guarantee zero orphan coroutines remain running before `TransferOutcome` is returned.

### 2.2 Latency Stream (`LatencyTracker.trackLatency`)
- Wraps `measureLatency()` in `channelFlow`, emitting `LatencyProgressSnapshot` after every probe with live `completedProbes`, `plannedProbes` (which dynamically expands if adaptive convergence triggers), `latestProbe`, and running `LatencyStats`.

### 2.3 Connectivity Streams (`ConnectivityMonitor`)
- `observeEnvironment(): Flow<NetworkEnvironment>` — continuous UI badge stream (Wi-Fi/Cellular/VPN/RSSI/band).
- `observeMidTestSwitch(initialTransport, initialHandle): Flow<NetworkSwitchSignal>` — active benchmark watchdog that immediately signals `SwitchedTransport` or `ConnectionLost`.

---

## 3. 24/7 Background Wi-Fi Health Monitoring (`NetworkMonitorWorker`)

PulseNet uses Jetpack **WorkManager** (`CoroutineWorker`) to continuously audit Wi-Fi stability and log telemetry into Room without requiring invasive foreground services or battery-draining wakelocks:

```text
WorkManager Scheduler (Unique Periodic Work: "pulsenet_wifi_health_monitor")
  • Minimum Interval: 15 minutes (coerced >= DEFAULT_INTERVAL_MINUTES)
  • ExistingPeriodicWorkPolicy.KEEP (idempotent re-registration on app launch)
  • Constraints: NetworkType.NOT_REQUIRED (logs OFFLINE outages honestly!)
                                   │
                                   ▼
                 NetworkMonitorWorker.doWork() [Dispatchers.IO]
  1. Capture ConnectivityMonitor.snapshot() + captureWifiLinkMetrics()
  2. Check !container.isForegroundTestRunning.get()
     └─ If connected & no active foreground test -> LatencyTracker.probeOnce(pingUrl)
  3. Classify via evaluateHealth(env, metrics, pingMs)
     -> HEALTHY | DEGRADED | METERED_FALLBACK | OFFLINE
  4. Insert NetworkHealthLog into Room (network_health_logs)
  5. Prune rows older than 30 days (RETENTION_DAYS = 30L)
  6. Retry up to MAX_RETRY_ATTEMPTS = 3 on transient exceptions
```

### Key WorkManager Design Decisions
- **Why `NetworkType.NOT_REQUIRED`?** Using `NetworkType.CONNECTED` would prevent WorkManager from running during a Wi-Fi outage—creating blind spots in the user's 24/7 health timeline. `NOT_REQUIRED` ensures outages are accurately recorded as `HealthStatus.OFFLINE`.
- **Foreground Contention Guard:** Checking `container.isForegroundTestRunning.get()` guarantees background checks never inject latency or steal bandwidth during a user-initiated speed test.
- **On-Demand Check:** `NetworkMonitorWorker.runOneTimeNow(context)` enqueues unique one-time work (`"pulsenet_wifi_health_check_now"`, `ExistingWorkPolicy.REPLACE`) for immediate health verification from the Monitoring screen.

---

## 4. Verification Criteria

- `SpeedTestEngineAndWorkerTest` and `LatencyTrackerTest` validate coroutine cancellation, `evaluateHealth` classification rules, retry bounds, and Room persistence under JVM/Robolectric test dispatchers.

---

## 5. Related Specifications

- [Android OkHttp & Cronet](../06_client_sdks_and_platforms/MOBILE_ANDROID_OKHTTP_CRONET.md)
- [Local SQLite History Migrations](./LOCAL_SQLITE_HISTORY_MIGRATIONS.md)
- [Android ConnectivityManager Callbacks](./ANDROID_CONNECTIVITYMANAGER_CALLBACKS.md)
- [Wi-Fi PHY Link Speed & RSSI](../05_network_diagnostics_and_rf/WIFI_PHY_LINK_SPEED_AND_RSSI.md)
