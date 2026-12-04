# Local SQLite (Room) History & Schema Migrations Specification

> **Document ID:** `ST-18-11`  
> **Domain 18:** Mobile App Architecture  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [← Previous: App Deep Linking Result Sharing](./APP_DEEP_LINKING_RESULT_SHARING.md) · [Next: Location Permission Rationale Flow →](./LOCATION_PERMISSION_RATIONALE_FLOW.md)

---

## 1. Local Storage Architecture

PulseNet splits local persistence cleanly by data durability and query shape:
1. **Room SQLite (`pulsenet_telemetry.db`, Schema Version `3`):** Structured, queryable time-series tables for `speed_test_records` and `network_health_logs`, exposed reactively via Kotlin `Flow` DAOs.
2. **Jetpack Preferences DataStore:** Lightweight key-value persistence for `UserSettings` (`TestMode`, `ServerRegion`, `SpeedUnit`, `BackendMode`, `customBaseUrl`, `dataCapMb`, `privateOneOffMode`, `backgroundMonitoringEnabled`).
3. **App Cache Directory (`cacheDir/shared_reports/`):** Ephemeral PNG/JSON export artifacts served via `FileProvider` without external storage permissions.

---

## 2. Room Database Schema (Version 3 — `PulseNetDatabase`)

### 2.1 `speed_test_records` Table (`SpeedTestRecordEntity`)

Stores completed manual and compact background speed benchmarks (skipped entirely when `privateOneOffMode == true`):

| Column | SQLite Type | Nullable | Added In | Description |
| --- | :---: | :---: | :---: | --- |
| `id` | `INTEGER PK AUTOINCREMENT` | No | v1 | Local primary key. |
| `timestampMillis` | `INTEGER` | No | v1 | UTC Unix epoch ms of test completion. |
| `networkType` | `TEXT` | No | v1 | `WIFI`, `CELLULAR`, `ETHERNET`, `UNKNOWN`, `OFFLINE`. |
| `wifiSsid` | `TEXT` | Yes | v1 | Optional SSID (only when Location permission granted). |
| `ispName` | `TEXT` | No | v1 | Resolved ASN organization or custom server host. |
| `serverHost` | `TEXT` | No | v1 | Target measurement host + region suffix. |
| `edgeColo` | `TEXT` | Yes | v1 | Cloudflare IATA PoP / city metadata. |
| `pingMs` | `REAL` | No | v1 | Idle trimmed mean RTT (ms). |
| `jitterMs` | `REAL` | No | v1 | Idle PDV jitter (ms). |
| `downloadMbps` | `REAL` | No | v1 | Steady-state download throughput (decimal Mbps). |
| `uploadMbps` | `REAL` | No | v1 | Steady-state upload throughput (decimal Mbps). |
| `bytesTransferred` | `INTEGER` | No | v1 | Total download + upload payload bytes. |
| `parallelStreams` | `INTEGER` | No | v1 | Parallel HTTP/2 stream count (`1..8`). |
| `durationSeconds` | `INTEGER` | No | v1 | Per-direction duration setting. |
| `isBackgroundCheck` | `INTEGER` | No | v1 | `1` for scheduled compact check, `0` for manual run. |
| `loadedDownloadPingMs` | `REAL` | Yes | **v3** | Median loaded RTT during download saturation (ms). |
| `loadedUploadPingMs` | `REAL` | Yes | **v3** | Median loaded RTT during upload saturation (ms). |
| `bufferbloatGrade` | `TEXT` | Yes | **v3** | Waveform grade enum (`A_PLUS`, `A`, `B`, `C`, `D`, `F`). |
| `cappedByDataLimit` | `INTEGER` | No | **v3** | `DEFAULT 0`; `1` if active byte cap ended transfer early. |

### 2.2 `network_health_logs` Table (`NetworkHealthLogEntity`, Added in v2)

Stores periodic 24/7 Wi-Fi connectivity & RF telemetry written by `NetworkMonitorWorker`:

```sql
CREATE TABLE IF NOT EXISTS `network_health_logs` (
    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    `timestampMillis` INTEGER NOT NULL,
    `isWifiConnected` INTEGER NOT NULL,
    `transportType` TEXT NOT NULL,
    `wifiSsid` TEXT,
    `rssiDbm` INTEGER,
    `linkSpeedMbps` INTEGER,
    `frequencyMhz` INTEGER,
    `downstreamBandwidthKbps` INTEGER NOT NULL,
    `upstreamBandwidthKbps` INTEGER NOT NULL,
    `isMetered` INTEGER NOT NULL,
    `isValidated` INTEGER NOT NULL,
    `pingMs` REAL,
    `healthStatus` TEXT NOT NULL,
    `notes` TEXT NOT NULL
);
```

---

## 3. Forward-Only Migration Policy (Zero Data Loss)

PulseNet **never** enables `fallbackToDestructiveMigration()` in production builds. Every schema upgrade ships an explicit forward-only `Migration` registered in `PulseNetDatabase.getInstance()`:

- **`MIGRATION_1_2` (`v1 → v2`):** Creates `network_health_logs` using `CREATE TABLE IF NOT EXISTS`, preserving all v1 `speed_test_records` intact.
- **`MIGRATION_2_3` (`v2 → v3`):** Executes four additive `ALTER TABLE speed_test_records ADD COLUMN` statements (`loadedDownloadPingMs`, `loadedUploadPingMs`, `bufferbloatGrade`, `cappedByDataLimit INTEGER NOT NULL DEFAULT 0`), ensuring legacy v1/v2 records remain fully readable with `null` bufferbloat fields.

---

## 4. Retention, Privacy & Storage Hygiene

1. **Automatic 30-Day Rolling Prune:** At the end of every `NetworkMonitorWorker.doWork()` run, `networkHealthRepository.pruneOlderThan(now - 30 days)` bounds `network_health_logs` to at most ~2,880 rows (at 15-min intervals), keeping SQLite database size under a few hundred kilobytes.
2. **Private One-Off Mode:** When toggled ON in `SettingsScreen` or `QuickSettingsDialog`, completed speed tests display in the Summary UI and remain shareable via PNG/JSON, while **bypassing `speedTestDao().insert(...)` completely**.
3. **User-Controlled Clear History:** Users can wipe local Room records at any time from Settings.

---

## 5. Related Specifications

- [Result Payload JSON Schema](../07_telemetry_analytics_and_storage/RESULT_PAYLOAD_JSON_SCHEMA.md)
- [Android Kotlin Coroutines Engine](./ANDROID_KOTLIN_COROUTINES_ENGINE.md)
- [Schema Migration Zero Downtime](../16_database_and_data_engineering/SCHEMA_MIGRATION_ZERO_DOWNTIME.md)
- [Data Retention & Archival](../07_telemetry_analytics_and_storage/DATA_RETENTION_AND_ARCHIVAL.md)
