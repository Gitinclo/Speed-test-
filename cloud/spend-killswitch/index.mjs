import {
  InMemoryAlertHistoryStore,
  evaluateKillSwitch,
  parseBudgetNotification
} from "./lib/killswitch.mjs";
import { FirestoreRestAlertHistoryStore } from "./lib/firestoreStore.mjs";

const METADATA_TOKEN_URL =
  "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token";
const CLOUD_BILLING_API_BASE = "https://cloudbilling.googleapis.com/v1";

const fallbackInMemoryStore = new InMemoryAlertHistoryStore();

export async function getAccessTokenFromMetadataServer(fetchImpl = globalThis.fetch) {
  const response = await fetchImpl(METADATA_TOKEN_URL, {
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

export function createAlertHistoryStore({
  projectId,
  firestoreCollection = process.env.FIRESTORE_COLLECTION ?? "",
  firestoreDatabaseId = process.env.FIRESTORE_DATABASE_ID ?? "(default)",
  tokenProvider = getAccessTokenFromMetadataServer,
  fetchImpl = globalThis.fetch
} = {}) {
  const collection = String(firestoreCollection ?? "").trim();
  if (collection && projectId) {
    return new FirestoreRestAlertHistoryStore({
      projectId,
      collection,
      databaseId: firestoreDatabaseId,
      tokenProvider,
      fetchImpl
    });
  }
  return fallbackInMemoryStore;
}

export function createGcpCloudBillingClient({
  fetchImpl = globalThis.fetch,
  tokenProvider = () => getAccessTokenFromMetadataServer(fetchImpl)
} = {}) {
  return {
    async isBillingEnabled(projectId) {
      const token = await tokenProvider();
      const res = await fetchImpl(`${CLOUD_BILLING_API_BASE}/projects/${encodeURIComponent(projectId)}/billingInfo`, {
        headers: { Authorization: `Bearer ${token}` }
      });
      if (!res.ok) {
        throw new Error(`Cloud Billing getBillingInfo failed (HTTP ${res.status}).`);
      }
      const info = await res.json();
      return Boolean(info?.billingEnabled);
    },

    async disableBilling(projectId) {
      const token = await tokenProvider();
      const res = await fetchImpl(`${CLOUD_BILLING_API_BASE}/projects/${encodeURIComponent(projectId)}/billingInfo`, {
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
 * - FIRESTORE_COLLECTION: Optional Firestore collection (e.g. `pulsenet_killswitch_state`) for
 *   cold-start-resilient spend-avalanche velocity tracking.
 */
export async function stopBilling(cloudEvent, deps = {}) {
  const fetchImpl = deps.fetchImpl ?? globalThis.fetch;
  const env = deps.env ?? process.env;
  const message = cloudEvent?.data?.message ?? cloudEvent;
  const notification = parseBudgetNotification(message);
  const projectId = env.GCP_PROJECT_ID ?? "";
  const armed = env.KILL_SWITCH_ARMED === "true";
  const velocityWindowSeconds = Number(env.VELOCITY_WINDOW_SECONDS ?? 600);
  const alertHistoryStore =
    deps.alertHistoryStore ??
    createAlertHistoryStore({
      projectId,
      firestoreCollection: env.FIRESTORE_COLLECTION ?? "",
      firestoreDatabaseId: env.FIRESTORE_DATABASE_ID ?? "(default)",
      tokenProvider: () => getAccessTokenFromMetadataServer(fetchImpl),
      fetchImpl
    });

  const billingClient = deps.billingClient ?? createGcpCloudBillingClient({ fetchImpl });

  const outcome = await evaluateKillSwitch({
    notification,
    projectId,
    armed,
    velocityWindowSeconds,
    alertHistoryStore,
    billingClient
  });

  console.log(JSON.stringify({ event: "pulsenet_spend_killswitch", ...outcome }));
  return outcome;
}
