#!/usr/bin/env bash
set -euo pipefail

# PulseNet Google Cloud India (asia-south1) Provisioning Script
# Usage:
#   export GCP_PROJECT_ID="your-pulsenet-project"
#   export GCP_BILLING_ACCOUNT_ID="XXXXXX-XXXXXX-XXXXXX"
#   export MONTHLY_BUDGET_INR="5000"
#   ./cloud/spend-killswitch/deploy-gcp-india.sh

GCP_PROJECT_ID="${GCP_PROJECT_ID:?Set GCP_PROJECT_ID first}"
GCP_BILLING_ACCOUNT_ID="${GCP_BILLING_ACCOUNT_ID:?Set GCP_BILLING_ACCOUNT_ID first}"
GCP_REGION="${GCP_REGION:-asia-south1}"
MONTHLY_BUDGET_INR="${MONTHLY_BUDGET_INR:-5000}"
BUDGET_TOPIC="${BUDGET_TOPIC:-pulsenet-billing-alerts}"
KILL_SWITCH_ARMED="${KILL_SWITCH_ARMED:-false}"
FIRESTORE_COLLECTION="${FIRESTORE_COLLECTION:-pulsenet_killswitch_state}"

echo "==> 1. Enabling required APIs in ${GCP_PROJECT_ID} (${GCP_REGION})..."
gcloud services enable \
  run.googleapis.com \
  cloudfunctions.googleapis.com \
  pubsub.googleapis.com \
  cloudbilling.googleapis.com \
  billingbudgets.googleapis.com \
  secretmanager.googleapis.com \
  firestore.googleapis.com \
  --project="${GCP_PROJECT_ID}"

echo "==> 2. Creating Pub/Sub topic for Cloud Billing budget alerts..."
gcloud pubsub topics create "${BUDGET_TOPIC}" --project="${GCP_PROJECT_ID}" || true

echo "==> 3. Deploying PulseNet Control Plane to Cloud Run (${GCP_REGION}, Standard Network Tier)..."
gcloud run deploy pulsenet-control-plane \
  --source="./cloud/control-plane" \
  --region="${GCP_REGION}" \
  --project="${GCP_PROJECT_ID}" \
  --allow-unauthenticated \
  --min-instances=0 \
  --max-instances=3 \
  --memory=256Mi \
  --cpu=1 \
  --set-env-vars="GCP_REGION=${GCP_REGION},PULSENET_REQUIRE_REGISTERED_KEYS=true,PULSENET_MAX_WINDOW_REQUESTS=120,PULSENET_WINDOW_SECONDS=86400"

echo "==> 4. Deploying Spend Kill-Switch Cloud Run Function (KILL_SWITCH_ARMED=${KILL_SWITCH_ARMED})..."
gcloud functions deploy pulsenet-stop-billing \
  --gen2 \
  --runtime=nodejs20 \
  --region="${GCP_REGION}" \
  --project="${GCP_PROJECT_ID}" \
  --source="./cloud/spend-killswitch" \
  --entry-point="stopBilling" \
  --trigger-topic="${BUDGET_TOPIC}" \
  --set-env-vars="GCP_PROJECT_ID=${GCP_PROJECT_ID},KILL_SWITCH_ARMED=${KILL_SWITCH_ARMED},VELOCITY_WINDOW_SECONDS=600,FIRESTORE_COLLECTION=${FIRESTORE_COLLECTION}"

echo "==> 5. Creating INR Monthly Budget (${MONTHLY_BUDGET_INR} INR) with 50%, 80%, 100% alerts..."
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
echo "  1. Bind PULSENET_BILLING_SIGNING_SECRET, PLAY_RTDN_WEBHOOK_TOKEN, and PULSENET_DEVICE_PROVISION_TOKEN via GCP Secret Manager."
echo "  2. Grant the kill-switch service account roles/datastore.user (for Firestore velocity persistence) and roles/billing.admin & roles/billing.projectManager ONLY when arming KILL_SWITCH_ARMED=true."
echo "  3. Keep speed-test payload traffic routed via Cloudflare Edge (Settings -> Cloudflare Global Edge)."
