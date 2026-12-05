# PulseNet Incident Response, Rollback & Pre-Launch Runbook

> **Last Updated:** `2026-12-05`  
> **Scope:** Google Cloud India (`asia-south1`) Control Plane, GCP Spend Kill-Switch, Play Billing RTDN, and Pre-Launch Android Package Rename.

---

## 1. Emergency Cloud Run Rollback (`asia-south1`)

If a new Cloud Run revision elevates 5xx error rates, latency, or authentication failures:

```bash
# 1. Inspect recent revisions
gcloud run revisions list \
  --service="pulsenet-control-plane-prod" \
  --region="asia-south1" \
  --project="${GCP_PROJECT_ID}"

# 2. Route 100% traffic back to the last known-good revision immediately
gcloud run services update-traffic "pulsenet-control-plane-prod" \
  --to-revisions="LAST_GOOD_REVISION=100" \
  --region="asia-south1" \
  --project="${GCP_PROJECT_ID}"

# 3. Verify health and storage backend posture
curl -fsS "https://YOUR_CONTROL_PLANE_URL/healthz"
```

Verify that `/healthz` reports `"status":"ok"`, `"storageBackend":"firestore-rest"`, `"rtdnAuthMode":"google-oidc-jwt"`, and `"strictKeyRegistration":true`.

---

## 2. Secret Rotation & Compromise Containment

All control-plane secrets are stored in **Google Cloud Secret Manager** and injected as environment variables into Cloud Run (`:latest` or pinned version).

### Rotating `PULSENET_BILLING_SIGNING_SECRET` or `PULSENET_DEVICE_PROVISION_TOKEN`
1. Generate a new 256-bit cryptographically random secret:
   ```bash
   openssl rand -hex 32 | gcloud secrets versions add "pulsenet-billing-signing-secret-prod" \
     --data-file=- --project="${GCP_PROJECT_ID}"
   ```
2. Deploy a fresh Cloud Run revision so all replicas pick up the new version atomically (`--update-secrets=...`).
3. Verify `/v1/billing/verify` and `/v1/devices/register` succeed against staging before disabling the previous Secret Manager version.
4. Disable (and after 24 hours destroy) the compromised secret version in Secret Manager.

### Revoking a Compromised Device Key
Delete the affected document from Firestore collection `${FIRESTORE_COLLECTION_PREFIX}_device_keys/{keyId}` and revoke/re-provision the client installation. Because strict registered-key mode (`PULSENET_REQUIRE_REGISTERED_KEYS=true`) queries Firestore per request, revocation takes effect immediately across all replicas.

---

## 3. Spend Kill-Switch Trigger & Recovery

By default, `pulsenet-stop-billing` deploys with `KILL_SWITCH_ARMED=false` (`DRY_RUN_WOULD_DISABLE_BILLING`).

- **If Armed Trigger Fires Unexpectedly:**
  1. Check Cloud Logging for `event="pulsenet_spend_killswitch"` to inspect `triggerReason` (hard cap vs. spend-avalanche velocity `ΔT <= 600s`).
  2. Identify the runaway source (Cloud Run traffic spike, Pub/Sub retry loop, or egress misconfiguration — confirm speed-test payloads are NOT hitting GCP!).
  3. Set `KILL_SWITCH_ARMED=false` on `pulsenet-stop-billing` before re-linking the billing account so stale queued Pub/Sub alerts do not immediately re-unlink billing.
  4. Re-link the project to the GCP Billing Account in Cloud Billing Console and verify Cloud Run `/healthz`.

---

## 4. Play Billing RTDN & Out-of-Order Recovery

- RTDN `messageId` deduplication is stored in `${FIRESTORE_COLLECTION_PREFIX}_rtdn_events` using create-only writes, preventing duplicate Pub/Sub redeliveries from double-applying state.
- If a Pub/Sub push subscription suffers prolonged downtime, replay unacknowledged messages or query the Google Play Developer API `purchases.subscriptionsv2.get` to reconcile `${FIRESTORE_COLLECTION_PREFIX}_entitlements/{purchaseTokenHash}`.
- On Android, `SubscriptionStateMachine` enforces monotonic timestamps and idempotency keys (`server_verify:{serverEventId}`), safely ignoring stale or replayed events.

---

## 5. Pre-Google-Play Android Package & Namespace Rename Checklist

To preserve AI Studio preview compatibility and existing Room `v1`–`v6` schema history during development, PulseNet currently uses `applicationId = "com.aistudio.pulsenet.kxwrmq"` and `namespace = "com.example"`. **Before publishing the first listing on Google Play Console**, execute this one-time migration on a dedicated release branch:

1. Choose permanent reverse-DNS identifiers (e.g., `applicationId = "io.pulsenet.speedtest"`, `namespace = "io.pulsenet.speedtest"`).
2. Update `applicationId` and `namespace` in `app/build.gradle.kts` and update `package` declarations/imports across `app/src/main/java/` and `app/src/test/java/`.
3. Update `app/proguard-rules.pro` (`-keep class io.pulsenet.speedtest.**$$serializer`) and `AndroidManifest.xml` (`FileProvider` authority `${applicationId}.fileprovider` adapts automatically).
4. Move or regenerate Room schema snapshots from `app/schemas/com.example.data.local.PulseNetDatabase/` to `app/schemas/io.pulsenet.speedtest.data.local.PulseNetDatabase/` and verify `PulseNetHardeningAndMigrationTest`.
5. Update `PULSENET_ALLOWED_PACKAGE_NAME` in `cloud/control-plane/.env.example`, `cloud/spend-killswitch/deploy-gcp-india.sh`, `infra/terraform/variables.tf`, and `CloudSyncViewModel.kt`.
6. Run the full verification gate (`:app:testDebugUnitTest`, `:app:lintDebug`, `:app:minifyReleaseWithR8`, and `node --test`).
