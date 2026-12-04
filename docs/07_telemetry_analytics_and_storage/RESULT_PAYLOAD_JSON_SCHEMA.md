# Result Payload JSON Schema & Share Export Specification

> **Document ID:** `ST-07-01`  
> **Domain 07:** Telemetry, Analytics & Speed Indexes  
> **Status:** Canonical Tier-1 Deep Specification  
> **Repository Scope:** `Gitinclo/Speed-test-` (Multi-Platform) & **PulseNet Android** (`com.aistudio.pulsenet.kxwrmq`)  
> **Navigation:** [Master Docs Index](../README.md) · [Next: Time-Series Sample Storage →](./TIME_SERIES_SAMPLE_STORAGE.md)

---

## 1. Canonical JSON Export Contract (`schemaVersion = "1.0"`)

PulseNet defines a versioned, human-readable, self-describing JSON export contract via `kotlinx.serialization` (`SpeedTestExportPayload` in `SpeedTestShareExporter.kt`). All multi-platform `Gitinclo/Speed-test-` clients (Android, iOS, Web, CLI) share this schema for interoperable support diagnostics, ISP SLA tickets, and analytics ingestion.

### 1.1 Example Valid Payload

```json
{
  "schemaVersion": "1.0",
  "generator": "PulseNet Android",
  "exportedAtIso": "2026-12-03T18:45:12Z",
  "measuredAtIso": "2026-12-03T18:44:50Z",
  "timestampMillis": 1796323490000,
  "displayUnit": "Mbps",
  "testMode": "Thorough",
  "serverRegion": "Auto Nearest (AUTO)",
  "networkType": "WIFI",
  "wifiSsid": "Studio-6G",
  "ispName": "Example Fiber Telecom",
  "serverHost": "speed.cloudflare.com",
  "edgeColo": "SIN • Singapore, SG",
  "downloadMbps": 412.64,
  "uploadMbps": 198.35,
  "downloadMBPerSec": 51.58,
  "uploadMBPerSec": 24.79,
  "pingMs": 11.42,
  "jitterMs": 1.85,
  "loadedDownloadPingMs": 16.9,
  "loadedUploadPingMs": 24.2,
  "bufferbloatGrade": "A",
  "bytesTransferred": 892410880,
  "parallelStreams": 6,
  "durationSeconds": 12,
  "isBackgroundCheck": false,
  "cappedByDataLimit": false
}
```

### 1.2 Field Specification Table

| Field | Type | Nullable | Precision / Format | Description |
| --- | --- | :---: | --- | --- |
| `schemaVersion` | `string` | No | SemVer `"1.0"` | Contract version for backward-compatible parsers. |
| `generator` | `string` | No | Free text | Originating client (`"PulseNet Android"`, `"SpeedTest Web"`, etc.). |
| `exportedAtIso` | `string` | No | ISO-8601 UTC (`...Z`) | Timestamp when the export artifact was generated. |
| `measuredAtIso` | `string` | No | ISO-8601 UTC (`...Z`) | Timestamp when the benchmark completed. |
| `timestampMillis` | `int64` | No | Unix epoch ms | Exact numeric sort key for telemetry storage. |
| `displayUnit` | `string` | No | `"Mbps"` \| `"MB/s"` | Active display preference when exported. |
| `testMode` | `string` | No | `"Quick"` \| `"Thorough"` | Benchmark profile used. |
| `serverRegion` | `string` | No | `"<Name> (<CODE>)"` | Selected target server region. |
| `networkType` | `string` | No | Enum name | `WIFI`, `CELLULAR`, `ETHERNET`, `UNKNOWN`, `OFFLINE`. |
| `wifiSsid` | `string` | Yes | Quoted-stripped | `null` unless on Wi-Fi with user-granted location permission. |
| `ispName` | `string` | No | String | Resolved ASN organization or custom host label. |
| `serverHost` | `string` | No | Hostname | Target measurement server host. |
| `edgeColo` | `string` | Yes | String | Edge IATA PoP code and city/country when available. |
| `downloadMbps` / `uploadMbps` | `number` | No | Rounded 2 decimals | Steady-state trimmed mean speed in decimal Mbps. |
| `downloadMBPerSec` / `uploadMBPerSec` | `number` | No | Rounded 2 decimals | Equivalent megabytes/sec (`Mbps / 8.0`). |
| `pingMs` / `jitterMs` | `number` | No | Rounded 2 decimals | Idle trimmed mean RTT and PDV jitter (ms). |
| `loadedDownloadPingMs` / `loadedUploadPingMs` | `number` | Yes | Rounded 2 decimals | Median RTT under download/upload load (ms). |
| `bufferbloatGrade` | `string` | Yes | `"A+"`..`"F"` | Waveform-calibrated Bufferbloat grade code. |
| `bytesTransferred` | `int64` | No | Bytes | Combined download + upload payload bytes transferred. |
| `parallelStreams` | `int32` | No | `1..8` | Parallel HTTP/2 streams configured for the run. |
| `durationSeconds` | `int32` | No | Seconds | Configured per-direction test duration. |
| `isBackgroundCheck` | `boolean` | No | Boolean | `true` for WorkManager compact checks; `false` for manual runs. |
| `cappedByDataLimit` | `boolean` | No | Boolean | `true` if either direction terminated early due to active data cap. |

---

## 2. Shareable PNG Telemetry Summary Card (`1080×1350`)

Alongside JSON export, `SpeedTestShareExporter.renderSummaryBitmap()` draws a high-contrast `4:5` (`1080 × 1350 px`, `ARGB_8888`) precision telemetry card directly onto an offscreen Android `Canvas`:
- **Palette:** Dark Obsidian (`#070B12`) with radial Electric Cyan glow (`#00E5FF`), elevated Slate cards (`#0F172A` / `#152036`), Signal Emerald (`#10B981`) Upload hero, Amber Pulse (`#F59E0B`) Jitter accent.
- **Visual Sections:**
  1. Brand header + UTC/local timestamp + Mode/Region pill (`THOROUGH • AUTO`).
  2. Dual hero speed cards (Download & Upload) with proportional non-linear progress bars (`SpeedMath.speedToGaugeProgress`).
  3. Secondary metric triad: **PING** (ms), **JITTER** (±ms), and **PAYLOAD** (MB transferred).
  4. Six-row diagnostic metadata table (Network/SSID, ISP, Server Region, Server Host, Bufferbloat Grade + Loaded ↓/↑ ms, Stream/Duration Profile).
- **Zero-Permission Sharing:** Written to `context.cacheDir/shared_reports/pulsenet_summary_<ts>.png` (or `pulsenet_report_<ts>.json`) and shared via `FileProvider` (`${packageName}.fileprovider`) with `Intent.FLAG_GRANT_READ_URI_PERMISSION`. Requires **zero** external storage permissions under Google Play policy.

---

## 3. Privacy & Minimization Rules

- **No Client IP in Shared Card:** The rendered PNG card intentionally omits raw client IP addresses so users can safely share screenshots on social media or ISP forums.
- **Private One-Off Compatibility:** Users may still export a volatile Private One-Off result manually from the Summary sheet without ever persisting it to Room SQLite.

---

## 4. Related Specifications

- [Shareable Result Card Generator](./SHAREABLE_RESULT_CARD_GENERATOR.md)
- [CSV, JSON & PDF Export Spec](./CSV_JSON_PDF_EXPORT_SPEC.md)
- [Local SQLite History Migrations](../18_mobile_app_architecture/LOCAL_SQLITE_HISTORY_MIGRATIONS.md)
- [Play Store Data Safety Declaration](../18_mobile_app_architecture/PLAY_STORE_DATA_SAFETY_DECLARATION.md)
