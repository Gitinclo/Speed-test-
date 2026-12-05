#!/usr/bin/env bash
set -euo pipefail

# PulseNet Google Cloud India (asia-south1) Provisioning Script
# Enforces strict IAM separation between the public Cloud Run control plane and the
# private Pub/Sub spend kill-switch, Secret Manager binding, and Firestore persistence.
#
# Usage:
#   export GCP_PROJECT_ID="your-pulsenet-project"
#   export GCP_BILLING_ACCOUNT_ID="XXXXXX-XXXXXX-XXXXXX"
#   export MONTHLY_BUDGET_INR="5000"
#   export PLAY_RTDN_OIDC_AUDIENCE="https://pulsenet-control-plane-xxxx-el.a.run.app/v1/billing/rtdn"
#   ./cloud/spend-killswitch/deploy-gcp-india.sh

GCP_PROJECT_ID="${GCP_PROJECT_ID:?Set GCP_PROJECT_ID first}"
GCP_BILLING_ACCOUNT_ID="${GCP_BILLING_ACCOUNT_ID:?Set GCP_BILLING_ACCOUNT_ID first}"
GCP_REGION="${GCP_REGION:-asia-south1}"
MONTHLY_BUDGET_INR="${MONTHLY_BUDGET_INR:-5000}"
BUDGET_TOPIC="${BUDGET_TOPIC:-pulsenet-billing-alerts}"
KILL_SWITCH_ARMED="${KILL_SWITCH_ARMED:-false}"
FIRESTORE_COLLECTION="${FIRESTORE_COLLECTION:-pulsenet_killswitch_state}"
FIRESTORE_COLLECTION_PREFIX="${FIRESTORE_COLLECTION_PREFIX:-pulsenet}"
PULSENET_ALLOWED_PACKAGE_NAME="${PULSENET_ALLOWED_PACKAGE_NAME:-com.aistudio.pulsenet.kxwrmq}"
PLAY_RTDN_OIDC_AUDIENCE="${PLAY_RTDN_OIDC_AUDIENCE:-}"

CONTROL_PLANE_SA="pulsenet-control-plane-sa@${GCP_PROJECT_ID}.iam.gserviceaccount.com"
KILLSWITCH_SA="pulsenet-killswitch-sa@${GCP_PROJECT_ID}.iam.gserviceaccount.com"

echo "==> 1. Enabling required APIs in ${GCP_PROJECT_ID} (${GCP_REGION})..."
gcloud services enable \
  run.googleapis.com \
  cloudfunctions.googleapis.com \
  pubsub.googleapis.com \
  cloudbilling.googleapis.com \
  billingbudgets.googleapis.com \
  secretmanager.googleapis.com \
  firestore.googleapis.com \
  iam.googleapis.com \
  --project="${GCP_PROJECT_ID}"

echo "==> 2. Creating dedicated least-privilege service accounts (strict IAM separation)..."
gcloud iam service-accounts create pulsenet-control-plane-sa \
  --display-name="PulseNet Control Plane (No Billing Permissions)" \
  --project="${GCP_PROJECT_ID}" || true

gcloud iam service-accounts create pulsenet-killswitch-sa \
  --display-name="PulseNet Spend Kill-Switch (Private Pub/Sub Only)" \
  --project="${GCP_PROJECT_ID}" || true

# Control plane receives ONLY Firestore + Secret Manager access (ZERO billing IAM roles)
gcloud projects add-iam-policy-binding "${GCP_PROJECT_ID}" \
  --member="serviceAccount:${CONTROL_PLANE_SA}" \
  --role="roles/datastore.user" >/dev/null
gcloud projects add-iam-policy-binding "${GCP_PROJECT_ID}" \
  --member="serviceAccount:${CONTROL_PLANE_SA}" \
  --role="roles/secretmanager.secretAccessor" >/dev/null

# Kill-switch receives Firestore velocity persistence (billing roles must be granted explicitly only if armed)
gcloud projects add-iam-policy-binding "${GCP_PROJECT_ID}" \
  --member="serviceAccount:${KILLSWITCH_SA}" \
  --role="roles/datastore.user" >/dev/null

echo "==> 3. Creating Pub/Sub topic for Cloud Billing budget alerts..."
gcloud pubsub topics create "${BUDGET_TOPIC}" --project="${GCP_PROJECT_ID}" || true

echo "==> 4. Deploying PulseNet Control Plane to Cloud Run (${GCP_REGION})..."
CONTROL_PLANE_ENV="NODE_ENV=production,GCP_PROJECT_ID=${GCP_PROJECT_ID},GCP_REGION=${GCP_REGION},FIRESTORE_COLLECTION_PREFIX=${FIRESTORE_COLLECTION_PREFIX},PULSENET_ALLOWED_PACKAGE_NAME=${PULSENET_ALLOWED_PACKAGE_NAME},PULSENET_REQUIRE_REGISTERED_KEYS=true,PULSENET_MAX_WINDOW_REQUESTS=120,PULSENET_WINDOW_SECONDS=86400"
if [ -n "${PLAY_RTDN_OIDC_AUDIENCE}" ]; then
  CONTROL_PLANE_ENV="${CONTROL_PLANE_ENV},PLAY_RTDN_OIDC_AUDIENCE=${PLAY_RTDN_OIDC_AUDIENCE}"
fi

gcloud run deploy pulsenet-control-plane \
  --source="./cloud/control-plane" \
  --region="${GCP_REGION}" \
  --project="${GCP_PROJECT_ID}" \
  --service-account="${CONTROL_PLANE_SA}" \
  --allow-unauthenticated \
  --min-instances=0 \
  --max-instances=3 \
  --memory=256Mi \
  --cpu=1 \
  --set-env-vars="${CONTROL_PLANE_ENV}" \
  --set-secrets="PULSENET_BILLING_SIGNING_SECRET=pulsenet-billing-signing-secret:latest,PULSENET_DEVICE_PROVISION_TOKEN=pulsenet-device-provision-token:latest"

echo "==> 5. Deploying Spend Kill-Switch Cloud Run Function (KILL_SWITCH_ARMED=${KILL_SWITCH_ARMED})..."
gcloud functions deploy pulsenet-stop-billing \
  --gen2 \
  --runtime=nodejs20 \
  --region="${GCP_REGION}" \
  --project="${GCP_PROJECT_ID}" \
  --service-account="${KILLSWITCH_SA}" \
  --source="./cloud/spend-killswitch" \
  --entry-point="stopBilling" \
  --trigger-topic="${BUDGET_TOPIC}" \
  --set-env-vars="GCP_PROJECT_ID=${GCP_PROJECT_ID},KILL_SWITCH_ARMED=${KILL_SWITCH_ARMED},VELOCITY_WINDOW_SECONDS=600,FIRESTORE_COLLECTION=${FIRESTORE_COLLECTION}"

echo "==> 6. Creating INR Monthly Budget (${MONTHLY_BUDGET_INR} INR) with 50%, 80%, 100% alerts..."
gcloud billing budgets create \
  --billing-account="${GCP_BILLING_ACCOUNT_ID}" \
  --display-name="PulseNet Monthly Cap (${MONTHLY_BUDGET_INR} INR)" \
  --filter-projects="projects/${GCP_PROJECT_ID}" \
  --budget-amount="${MONTHLY_BUDGET_INR}INR" \
  --threshold-rule=percent=0.5 \
  --threshold-rule=percent=0.8 \
  --threshold-rule=percent=1.0 \
  --notifications-rule-pubsub-topic="projects/${GCP_PROJECT_ID}/topics/${BUDGET_TOPIC}"

echo "==> Done! Remember to:"
echo "  1. Populate Secret Manager secrets 'pulsenet-billing-signing-secret' and 'pulsenet-device-provision-token' before first deploy."
echo "  2. Configure Google Play Pub/Sub push subscription with OIDC authentication and set PLAY_RTDN_OIDC_AUDIENCE + PLAY_RTDN_OIDC_EMAIL."
echo "  3. Grant ${KILLSWITCH_SA} roles/billing.admin & roles/billing.projectManager ONLY on sandbox projects when KILL_SWITCH_ARMED=true."
echo "  4. Keep speed-test payload traffic routed via Cloudflare Edge (Settings -> Cloudflare Global Edge)."
