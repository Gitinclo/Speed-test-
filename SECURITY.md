# Security Policy

## Supported Versions

| Component | Supported Version | Security Maintenance |
| :--- | :--- | :--- |
| PulseNet Android Client (`app/`) | `main` branch | Active |
| PulseNet Cloud Control Plane (`cloud/control-plane/`) | `main` branch (Node.js 20+) | Active |
| PulseNet Spend Kill-Switch (`cloud/spend-killswitch/`) | `main` branch (Node.js 20+) | Active |

## Reporting a Vulnerability

Please **do not** open public GitHub issues for suspected security vulnerabilities, secret exposures, billing bypasses, or SSRF findings.

1. Use GitHub's private Security Advisories ("Report a vulnerability" under the repository's **Security** tab) or contact the repository maintainer directly.
2. Include the affected file/endpoint, reproduction steps, expected vs. actual behavior, and any relevant redacted logs (never attach live secrets, purchase tokens, or real user PII).
3. Target acknowledgment time is **72 hours**, with remediation prioritized according to severity (`P0` blockers immediately before any release promotion).

## Security Architecture & Invariants

- **Zero Secrets in Repository or APK:** Signing keystores, `PULSENET_BILLING_SIGNING_SECRET`, `PULSENET_DEVICE_PROVISION_TOKEN`, and Play RTDN credentials live strictly in CI secrets and Google Cloud Secret Manager. Production control-plane startup fails closed if required secrets are missing.
- **Network & Custom Server Protections:** Android custom test servers and control-plane endpoints block non-public IPs (loopback, RFC 1918, CGNAT `100.64/10`, link-local/metadata `169.254/16`, IPv6 ULA/link-local), DNS rebinding, HTTPS→HTTP downgrades, and cross-host redirects. Raw diagnostic sockets filter DNS-resolved IPs before connect.
- **Signed Device Sync & Replay Protection:** Every `GET` and `POST` control-plane telemetry or billing verification request requires a registered per-device 256-bit HMAC-SHA256 key, body SHA-256 digest, ±300s timestamp window, atomic replay-nonce deduplication, and per-device sliding-window rate limits.
- **Google Play RTDN Integrity:** `POST /v1/billing/rtdn` verifies Google-signed Pub/Sub Push OIDC RS256 JWTs (`iss`, `aud`, `exp`, optional push service-account email) and enforces Android `packageName` and subscription SKU allowlists before persisting authoritative entitlements.
- **Least-Privilege IAM Separation:** The public Cloud Run control-plane service account holds zero Cloud Billing modification permissions; automated billing unlink authority is isolated strictly to the private Pub/Sub spend kill-switch (which defaults to `KILL_SWITCH_ARMED=false` dry-run mode).
- **Privacy & Backup Defaults:** `android:allowBackup="false"`, `cleartextTrafficPermitted="false"`, default-on PII redaction (`redactSensitiveExports = true`), and `BuildConfig.DEBUG`-only local entitlement preview isolation.
