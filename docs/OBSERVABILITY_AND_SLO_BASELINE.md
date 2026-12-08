# PulseNet Production Observability, SLO & Support Baseline

> **Scope:** Authoritative SRE & support baseline for PulseNet Android Client (`com.aistudio.pulsenet.kxwrmq`) and GCP India (`asia-south1`) Control Plane (`cloud/control-plane/` + `cloud/spend-killswitch/`).  
> **Companion IaC & Runbooks:** [`infra/terraform/observability.tf`](../infra/terraform/observability.tf) • [`docs/INCIDENT_RESPONSE_RUNBOOK.md`](INCIDENT_RESPONSE_RUNBOOK.md) • [`docs/PLAY_STORE_LAUNCH_GUIDE.md`](PLAY_STORE_LAUNCH_GUIDE.md)

---

## 1. Service-Level Indicators (SLIs) & Objectives (SLOs)

| Surface | SLI Definition | Production SLO Target | Measurement Source | Alert / Enforcement |
| --- | --- | --- | --- | --- |
| **Control Plane Availability** | Share of non-4xx HTTP requests returning `2xx`/`3xx` + `/healthz` probes returning `200 {"status":"ok"}` | **99.9%** over rolling 30 days (`43.2 min` error budget) | Cloud Monitoring Uptime Check + `run.googleapis.com/request_count` | `control_plane_uptime_failure`, `control_plane_5xx_rate` (`infra/terraform/observability.tf`) |
| **Control Plane Latency** | Server-side p95 latency for `/v1/sync/telemetry`, `/v1/billing/verify`, `/v1/devices/data` | **p95 <= 250 ms** (warm instances) | `run.googleapis.com/request_latencies` | `control_plane_p95_latency` (`infra/terraform/observability.tf`) |
| **Billing RTDN Ingestion** | Share of valid Google Pub/Sub Push RTDN events acknowledged `200`/`204` within 5 seconds | **99.95%** over rolling 30 days | Cloud Run structured logs (`route="/v1/billing/rtdn"`) + Pub/Sub dead-letter count | Pub/Sub retry/DLQ inspection + 5xx alert policy |
| **Cloud Spend Safety** | Monthly GCP bill against configured INR cap (`monthly_budget_inr`) | **<= 100%** budget ceiling (`50%`, `80%`, `100%` alerts) | `google_billing_budget.monthly_inr_cap` + `cloud/spend-killswitch/` | Pub/Sub `pulsenet-billing-alerts-*` (dry-run by default; opt-in `KILL_SWITCH_ARMED`) |
| **Android Stability & Play Vitals** | User-perceived crash rate & ANR rate on Play Console | Crash rate **< 1.09%**, ANR rate **< 0.47%** (Play bad-behavior thresholds) | Google Play Console Android Vitals | Staged Play rollout (`5% -> 20% -> 50% -> 100%`) halt trigger |
| **Android Memory & Packaging** | Foreground PSS / background RSS & release DEX footprint | Release DEX **<= 8 MB** (currently verified `7.1 MB`), 16 KB page alignment | CI `minifyReleaseWithR8` + `16kb_page_alignment_check.yml` + Play Vitals | Automated CI gates + physical soak profiling prior to 100% rollout |

---

## 2. Structured Logging, Redaction & Correlation

- **Cloud Control Plane (`cloud/control-plane/lib/logger.mjs`):**
  - Emits newline-delimited JSON to `stdout`/`stderr` ingested natively by Google Cloud Logging.
  - Every request logs `timestamp`, `severity`, `service`, `method`, `path`, `statusCode`, `durationMs`, and request correlation ID (`X-Cloud-Trace-Context` / `X-Request-Id`).
  - Redaction is enforced centrally in `logger.mjs`: authorization headers, HMAC signatures, provisioning tokens, purchase tokens, IP addresses, emails, and SSIDs are scrubbed before serialization.
- **Android Client:**
  - Never logs user PII, raw tokens, or unredacted SSIDs/IPs.
  - Exportable diagnostics (PNG/JSON/CSV/PDF) default to `redactSensitiveExports = true`.
  - Release App Check uses `RecaptchaAppCheckProviderFactory` exclusively (`app/src/release/java/com/example/data/ai/VariantAppCheckInstaller.kt`); debug App Check binaries are excluded via `debugImplementation`.

---

## 3. Metrics & Tracing Checklist (External GCP Activation)

When provisioning `staging` or `prod` via Terraform (`infra/terraform/`):
1. Supply at least one Cloud Monitoring notification channel ID via `-var='monitoring_notification_channels=["projects/<id>/notificationChannels/<ch>"]'` so `observability.tf` routes uptime, 5xx, and p95 latency alerts to on-call email/PagerDuty/Slack.
2. Preserve `X-Cloud-Trace-Context` propagation on Cloud Run ingress so Cloud Logging automatically correlates structured JSON logs with Cloud Trace spans.
3. Monitor `GET /v1/runtime/footprint` (authenticated / internal checks) during load tests to track Node.js heap, RSS, slab limiter utilization, and active keep-alive socket counts.

---

## 4. Incident Severity, Ownership & Rollback

| Severity | Trigger Example | Response SLA | Mitigation Path |
| --- | --- | --- | --- |
| **SEV-1 (Critical)** | `/healthz` down >3 min, RTDN verification rejecting valid Play purchases, secret compromise, Play crash spike >1.5% | **15 min** | Halt Play staged rollout or roll back Cloud Run traffic to prior immutable revision (`gcloud run services update-traffic`), rotate compromised secrets in Secret Manager (`docs/INCIDENT_RESPONSE_RUNBOOK.md`). |
| **SEV-2 (High)** | Sustained 5xx spike or p95 latency >250 ms for >5 min, budget 80% threshold hit | **1 hour** | Inspect Cloud Logging error codes, verify Firestore index & quota health, cap `max_instances` or throttle abusers via slab rate limiter. |
| **SEV-3 (Normal)** | Single-device sync mismatch, minor UI regression, dependency vulnerability advisory | **Next business day** | Triage via GitHub Issues (`CODEOWNERS` routes to domain maintainer), patch with regression test, release in next train. |

---

## 5. GitHub Branch Protection & Approval Baseline

Configure the following rules on the `main` branch in GitHub Repository Settings before public launch:
- Require pull requests with **>= 1 approving review from Code Owners** (`.github/CODEOWNERS`).
- Require status checks to pass before merging: `Test, Lint & Build`, `Firestore Security Rules Emulator Tests`, `Node 20 Tests, Coverage & Container Hardening`, and `Optional Rust Edge Module Tests (Non-Core)`.
- Require manual reviewer approval on the GitHub `production` deployment environment used by `.github/workflows/cloud-cd.yml` (`deploy-prod`) and `.github/workflows/play_internal_track_deploy.yml`.
