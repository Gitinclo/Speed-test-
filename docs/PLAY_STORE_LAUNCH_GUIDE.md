# PulseNet — Google Play Store Launch & Pre-Release Guide

> **Last Updated:** `04/12/2026`  
> **Scope:** Play Console submission checklist, Data Safety answers, Permissions declarations, Play Billing recurring terms, Generative AI disclosure, Account/Data Deletion compliance, and staged production rollout.

---

## 1. App Identity & Package Rename Before Production Upload

Inside the AI Studio workspace, PulseNet retains its generated development identifiers:
- `applicationId`: `com.aistudio.pulsenet.kxwrmq`
- `namespace`: `com.example`
- `app_name`: `PulseNet` (8 chars — compliant with Play Store's 30-character limit; no emojis, ALL CAPS, or promotional buzzwords)
- `versionCode`: `1` • `versionName`: `1.0.0`

**Before uploading your first production `.aab` to Google Play Console** (application IDs are permanent once published):
1. Choose your owned reverse-domain ID (for example, `com.yourorg.pulsenet`).
2. Update `applicationId` (and optionally `namespace` + Kotlin package imports) in `app/build.gradle.kts`.
3. Register the production `applicationId` and **Play App Signing** SHA-1/SHA-256 fingerprints in your production Firebase project, then download the fresh `app/google-services.json` (do not commit live keys to public repos).
4. Update `PLAY_PACKAGE_NAME` in Cloud Run / Secret Manager (`cloud/control-plane/.env.example`) so Google Play RTDN verification matches your production package ID.

---

## 2. Google Play Data Safety Form (Ready-to-Paste Mapping)

PulseNet defaults to **on-device local-only storage** with **zero third-party advertising or analytics SDKs**.

| Play Console Data Category | Collected? | Shared with 3rd Parties? | Optional / Required | Purpose & Handling |
| --- | --- | --- | --- | --- |
| **Personal Info — Email / Name** | Optional (only if user signs in with Google for Firebase PDF Cloud Vault) | No | Optional | Authenticated via Jetpack Credential Manager + Firebase Auth strictly for owner-only Firestore vault (`users/{uid}/pdf_reports`). |
| **App Activity / Diagnostics — Speed & Latency Telemetry** | Optional (on-device by default; synced only if user enables Cloud Control Plane or invokes Gemini Copilot) | No (Cloudflare Edge receives HTTP requests during speed tests; Gemini receives PII-redacted metrics via Firebase AI Logic) | Optional | Core benchmark functionality, AI bottleneck diagnosis, and optional multi-device sync over HTTPS + HMAC-SHA256 + AES-256-GCM. |
| **Photos and Videos** | Optional (user-selected via Android Photo Picker only in Copilot Vision) | No | Optional | User explicitly selects a router photo or screenshot for one-off Gemini Vision troubleshooting; zero storage permission requested. |
| **Financial Info — Purchase History** | Handled by Google Play Billing | No | Optional (Pro subscriptions) | Managed by Google Play Billing 7.1.1; hashed purchase token verified against Play RTDN / control plane. |
| **Location** | **Not collected / not transmitted** | No | Optional | Foreground-only `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` requested **after** an in-app prominent rationale dialog strictly so Android permits reading the local Wi-Fi SSID. SSID is redacted by default before export or sync. |

**Data Safety Security Practices:**
- **Encrypted in transit:** Yes (HTTPS/TLS 1.3 enforced; cleartext disabled via `network_security_config.xml`; optional AES-256-GCM envelope encryption for cloud telemetry sync).
- **Backup protection:** `android:allowBackup="false"` in `AndroidManifest.xml`.
- **Users can request data deletion:** Yes — in-app via **Settings → Privacy & Logging Transparency → Delete My Data** (wipes local Room tables & share cache, deletes all Firebase PDF Cloud Vault documents, sends signed `DELETE /v1/devices/data` to the Cloud Control Plane, and supports Google Sign-In sign-out).

---

## 3. Android Permissions & Play Policy Compliance

| Permission | Justification | User Experience / Safeguard |
| --- | --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Core speed tests, latency/bufferbloat probes, and Wi-Fi link metadata. | Normal install-time permissions. |
| `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION` | Required by Android OS APIs strictly to display the active Wi-Fi network name (SSID). | **Prominent in-app rationale dialog** (`location_rationale_dialog`) shown before OS prompt. Speed tests work 100% without granting. Never used for GPS tracking or background location. |
| `POST_NOTIFICATIONS` | Optional 24/7 Pro background monitor SLA drop alerts (Android 13+). | Requested only when the user enables Low-Speed Alerts in Settings. |
| Prohibited Storage / Broad Permissions | **None declared.** | Media selection uses zero-permission Android Photo Picker (`PickVisualMedia`); exports use scoped `FileProvider`. Automatically enforced by CI (`Google Play Policy Preflight Gate`). |

---

## 4. Subscriptions, Generative AI & Account Deletion Checklist

- **Google Play Billing Subscriptions:**
  - Create matching subscription products in Play Console (`pulsenet_pro_monthly`, `pulsenet_pro_annual`, `pulsenet_enterprise_monthly`).
  - Configure Google Play Real-Time Developer Notifications (RTDN) Pub/Sub Push pointing to `POST /v1/billing/rtdn` with OIDC audience `PLAY_RTDN_OIDC_AUDIENCE`.
  - Release builds automatically strip all local entitlement preview cards and developer guardrail simulation buttons (`BuildConfig.DEBUG` gated) while displaying Google Play auto-renewal terms and a **Manage in Google Play** deep link.
- **Generative AI Transparency:**
  - Copilot and Gemini-scored `Sort, Score & Decide` verdicts display clear **AI Advisory** labels, automatic PII redaction notices, and a quick output clear control.
  - Enable **Firebase App Check** (Play Integrity provider in production) before launching to protect Gemini API quotas.
- **Account & Data Deletion Web URL:**
  - Play Console requires a public web URL alongside the in-app deletion button (`Settings → Delete My Data`) for apps supporting account sign-in. Publish a static privacy/deletion page (e.g., on your domain or GitHub Pages) documenting both the in-app **Delete My Data** flow and a support email fallback.

---

## 5. Staged Release & Build Verification Checklist

1. **Automated Pre-Release Gates (Verified in Repo / CI):**
   - `Google Play Policy Preflight Gate` (`.github/workflows/android-ci.yml`): verifies `allowBackup="false"`, zero prohibited permissions, Play-compliant `app_name`, 16 KB page-size packaging (`useLegacyPackaging = false`), and R8 shrinking/resource shrinking.
   - Zero Kotlin `!!` force-unwraps, full JVM + Robolectric + Room `v1→v8` migration suite, Android Lint, Node 20 control-plane & spend-killswitch suite (`DELETE /v1/devices/data` + security headers), and Firestore rules emulator tests.
2. **Release Signing & Artifact Build (CI / Local with Managed Secrets):**
   - Provide `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` via encrypted CI secrets (never commit keystores).
   - Run `./gradlew :app:verifyReleaseSigningEnv :app:bundleRelease` and upload `app/build/outputs/bundle/release/app-release.aab` + `app/build/outputs/mapping/release/mapping.txt` (ProGuard/R8 deobfuscation mapping) to Play Console.
3. **Production Cloud & Infrastructure Readiness:**
   - Copy `infra/terraform/backend.tf.example` to `infra/terraform/backend.tf` with a versioned GCS state bucket.
   - Provision GCP `asia-south1` Cloud Run, Secret Manager secrets, and billing budgets (`KILL_SWITCH_ARMED=false` during staging smoke tests, then arm after verifying alerts).
4. **Phased Play Store Rollout:**
   - **Internal Testing** (24–48h): Verify Google Sign-In with Play App Signing SHA-1/SHA-256, live Play Billing test card purchase/restore/cancel, Firebase App Check Play Integrity attestation, and **Delete My Data** end-to-end.
   - **Closed Testing**: Collect feedback across Android 10–16 devices and 16 KB page-size hardware.
   - **Production Staged Rollout**: `5% → 20% → 50% → 100%`, monitoring Android Vitals crash rate (< 1.09%), ANR rate (< 0.47%), and `asia-south1` Cloud Run billing dashboard.
