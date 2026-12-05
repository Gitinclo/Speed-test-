import {
  InMemoryAlertHistoryStore,
  evaluateKillSwitch,
  parseBudgetNotification
} from "./lib/killswitch.mjs";

const METADATA_TOKEN_URL =
  "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token";
const CLOUD_BILLING_API_BASE = "https://cloudbilling.googleapis.com/v1";

const alertHistoryStore = new InMemoryAlertHistoryStore();

async function getAccessTokenFromMetadataServer() {
  const response = await fetch(METADATA_TOKEN_URL, {
    headers: { "Metadata-Flavor": "Google" }
  });
  if (!response.ok) {
    throw new Error(`Failed to fetch GCP metadata access token (HTTP ${response.status}).`);
  }
  const data = await response.json();
  if (!data?.access_token) {
    throw new Error("GCP metadata server returned no access_token.");
  }
  return data.access_token;
}

function createGcpCloudBillingClient() {
  return {
    async isBillingEnabled(projectId) {
      const token = await getAccessTokenFromMetadataServer();
      const res = await fetch(`${CLOUD_BILLING_API_BASE}/projects/${encodeURIComponent(projectId)}/billingInfo`, {
        headers: { Authorization: `Bearer ${token}` }
      });
      if (!res.ok) {
        throw new Error(`Cloud Billing getBillingInfo failed (HTTP ${res.status}).`);
      }
      const info = await res.json();
      return Boolean(info?.billingEnabled);
    },

    async disableBilling(projectId) {
      const token = await getAccessTokenFromMetadataServer();
      const res = await fetch(`${CLOUD_BILLING_API_BASE}/projects/${encodeURIComponent(projectId)}/billingInfo`, {
        method: "PUT",
        headers: {
          Authorization: `Bearer ${token}`,
          "Content-Type": "application/json"
        },
        body: JSON.stringify({ billingAccountName: "" })
      });
      if (!res.ok) {
        throw new Error(`Cloud Billing updateBillingInfo failed (HTTP ${res.status}).`);
      }
      return res.json();
    }
  };
}

/**
 * Cloud Run Functions (2nd gen) Pub/Sub entrypoint: `stopBilling`.
 *
 * Required Environment Variables:
 * - GCP_PROJECT_ID: Target project ID to unlink when armed.
 * - KILL_SWITCH_ARMED: Set to "true" ONLY on sandbox/non-critical projects to execute billing unlink.
 * - VELOCITY_WINDOW_SECONDS: Optional (default 600s) for rapid spend-avalanche detection.
 */
export async function stopBilling(cloudEvent) {
  const message = cloudEvent?.data?.message ?? cloudEvent;
  const notification = parseBudgetNotification(message);
  const projectId = process.env.GCP_PROJECT_ID ?? "";
  const armed = process.env.KILL_SWITCH_ARMED === "true";
  const velocityWindowSeconds = Number(process.env.VELOCITY_WINDOW_SECONDS ?? 600);

  const outcome = await evaluateKillSwitch({
    notification,
    projectId,
    armed,
    velocityWindowSeconds,
    alertHistoryStore,
    billingClient: createGcpCloudBillingClient()
  });

  console.log(JSON.stringify({ event: "pulsenet_spend_killswitch", ...outcome }));
  return outcome;
}
