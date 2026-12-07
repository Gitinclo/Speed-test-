import test from "node:test";
import assert from "node:assert/strict";
import {
  InMemoryAlertHistoryStore,
  evaluateKillSwitch,
  parseBudgetNotification
} from "../lib/killswitch.mjs";
import {
  FirestoreRestAlertHistoryStore,
  buildVelocityDocumentId
} from "../lib/firestoreStore.mjs";
import {
  createAlertHistoryStore,
  createGcpCloudBillingClient,
  getAccessTokenFromMetadataServer,
  stopBilling
} from "../index.mjs";

function encodePubSubBudget(payload) {
  return {
    data: Buffer.from(JSON.stringify(payload), "utf8").toString("base64")
  };
}

test("parseBudgetNotification decodes base64 Pub/Sub budget payload", () => {
  const parsed = parseBudgetNotification(
    encodePubSubBudget({
      budgetDisplayName: "PulseNet Monthly INR",
      costAmount: 2600,
      budgetAmount: 5000,
      currencyCode: "INR",
      alertThresholdExceeded: 0.5,
      costIntervalStart: "2026-12-01T00:00:00Z"
    })
  );
  assert.equal(parsed.costAmount, 2600);
  assert.equal(parsed.budgetAmount, 5000);
  assert.equal(parsed.currencyCode, "INR");
  assert.equal(parsed.alertThresholdExceeded, 0.5);
});

test("evaluateKillSwitch defaults to DRY_RUN when not armed and unlinks billing only when armed", async () => {
  const store = new InMemoryAlertHistoryStore();
  let disabledCalls = 0;
  const mockBilling = {
    async isBillingEnabled() {
      return disabledCalls === 0;
    },
    async disableBilling() {
      disabledCalls += 1;
    }
  };

  const hardCap = parseBudgetNotification(
    encodePubSubBudget({
      costAmount: 5100,
      budgetAmount: 5000,
      currencyCode: "INR",
      alertThresholdExceeded: 1.0,
      costIntervalStart: "2026-12-01T00:00:00Z"
    })
  );

  // Unarmed -> dry run only
  const dryRun = await evaluateKillSwitch({
    notification: hardCap,
    projectId: "pulsenet-sandbox-in",
    armed: false,
    alertHistoryStore: store,
    billingClient: mockBilling
  });
  assert.equal(dryRun.action, "DRY_RUN_WOULD_DISABLE_BILLING");
  assert.equal(disabledCalls, 0);

  // Armed -> disables billing once, then idempotently reports ALREADY_DISABLED
  const armed = await evaluateKillSwitch({
    notification: hardCap,
    projectId: "pulsenet-sandbox-in",
    armed: true,
    alertHistoryStore: store,
    billingClient: mockBilling
  });
  assert.equal(armed.action, "BILLING_DISABLED");
  assert.equal(disabledCalls, 1);

  const repeat = await evaluateKillSwitch({
    notification: hardCap,
    projectId: "pulsenet-sandbox-in",
    armed: true,
    alertHistoryStore: store,
    billingClient: mockBilling
  });
  assert.equal(repeat.action, "ALREADY_DISABLED");
  assert.equal(disabledCalls, 1);
});

test("evaluateKillSwitch triggers early on spend-avalanche velocity spike (50% -> 80% within 120s)", async () => {
  const store = new InMemoryAlertHistoryStore();
  let disabled = false;
  const mockBilling = {
    async isBillingEnabled() {
      return !disabled;
    },
    async disableBilling() {
      disabled = true;
    }
  };

  const alert50 = parseBudgetNotification(
    encodePubSubBudget({
      costAmount: 2550,
      budgetAmount: 5000,
      currencyCode: "INR",
      alertThresholdExceeded: 0.5,
      costIntervalStart: "2026-12-01T00:00:00Z"
    })
  );
  const res1 = await evaluateKillSwitch({
    notification: alert50,
    projectId: "pulsenet-sandbox-in",
    armed: true,
    velocityWindowSeconds: 600,
    nowMs: 1_700_000_000_000,
    alertHistoryStore: store,
    billingClient: mockBilling
  });
  assert.equal(res1.action, "NOOP");
  assert.equal(disabled, false);

  // 120 seconds later, spend hits 80% threshold -> velocity avalanche detected!
  const alert80 = parseBudgetNotification(
    encodePubSubBudget({
      costAmount: 4050,
      budgetAmount: 5000,
      currencyCode: "INR",
      alertThresholdExceeded: 0.8,
      costIntervalStart: "2026-12-01T00:00:00Z"
    })
  );
  const res2 = await evaluateKillSwitch({
    notification: alert80,
    projectId: "pulsenet-sandbox-in",
    armed: true,
    velocityWindowSeconds: 600,
    nowMs: 1_700_000_120_000,
    alertHistoryStore: store,
    billingClient: mockBilling
  });
  assert.equal(res2.action, "BILLING_DISABLED");
  assert.equal(disabled, true);
  assert.match(res2.triggerReason, /Spend-avalanche velocity detected/);
});

test("FirestoreRestAlertHistoryStore persists velocity state across simulated cold starts", async () => {
  const remoteDocuments = new Map();
  const observedAuthHeaders = [];

  const mockFetch = async (url, init = {}) => {
    observedAuthHeaders.push(init.headers?.Authorization ?? "");
    const parsedUrl = new URL(url);
    const docKey = parsedUrl.pathname;
    if (init.method === "GET") {
      if (!remoteDocuments.has(docKey)) {
        return { status: 404, ok: false, async json() { return { error: { code: 404 } }; } };
      }
      return { status: 200, ok: true, async json() { return remoteDocuments.get(docKey); } };
    }
    if (init.method === "PATCH") {
      const payload = JSON.parse(init.body);
      remoteDocuments.set(docKey, payload);
      return { status: 200, ok: true, async json() { return payload; } };
    }
    return { status: 405, ok: false, async json() { return {}; } };
  };

  assert.equal(
    buildVelocityDocumentId("pulsenet-prod-in", "2026-12-01T00:00:00Z"),
    "pulsenet-prod-in__2026-12-01T00_00_00Z"
  );

  // Instance A (before cold start) records the 50% threshold alert
  const storeInstanceA = createAlertHistoryStore({
    projectId: "pulsenet-prod-in",
    firestoreCollection: "pulsenet_killswitch_state",
    tokenProvider: async () => "gcp-metadata-token-A",
    fetchImpl: mockFetch
  });
  assert.ok(storeInstanceA instanceof FirestoreRestAlertHistoryStore);

  let billingDisabled = false;
  const mockBilling = {
    async isBillingEnabled() {
      return !billingDisabled;
    },
    async disableBilling() {
      billingDisabled = true;
    }
  };

  const first = await evaluateKillSwitch({
    notification: parseBudgetNotification(
      encodePubSubBudget({
        costAmount: 2550,
        budgetAmount: 5000,
        currencyCode: "INR",
        alertThresholdExceeded: 0.5,
        costIntervalStart: "2026-12-01T00:00:00Z"
      })
    ),
    projectId: "pulsenet-prod-in",
    armed: true,
    velocityWindowSeconds: 600,
    nowMs: 1_733_300_000_000,
    alertHistoryStore: storeInstanceA,
    billingClient: mockBilling
  });
  assert.equal(first.action, "NOOP");
  assert.equal(billingDisabled, false);

  // Instance B (fresh cold start, zero local memory) reads Firestore REST state and detects avalanche
  const storeInstanceB = createAlertHistoryStore({
    projectId: "pulsenet-prod-in",
    firestoreCollection: "pulsenet_killswitch_state",
    tokenProvider: async () => "gcp-metadata-token-B",
    fetchImpl: mockFetch
  });

  const second = await evaluateKillSwitch({
    notification: parseBudgetNotification(
      encodePubSubBudget({
        costAmount: 4100,
        budgetAmount: 5000,
        currencyCode: "INR",
        alertThresholdExceeded: 0.8,
        costIntervalStart: "2026-12-01T00:00:00Z"
      })
    ),
    projectId: "pulsenet-prod-in",
    armed: true,
    velocityWindowSeconds: 600,
    nowMs: 1_733_300_180_000, // 180s later <= 600s
    alertHistoryStore: storeInstanceB,
    billingClient: mockBilling
  });
  assert.equal(second.action, "BILLING_DISABLED");
  assert.equal(billingDisabled, true);
  assert.match(second.triggerReason, /Spend-avalanche velocity detected/);
  assert.ok(observedAuthHeaders.includes("Bearer gcp-metadata-token-A"));
  assert.ok(observedAuthHeaders.includes("Bearer gcp-metadata-token-B"));

  // Unconfigured FIRESTORE_COLLECTION falls back cleanly to InMemoryAlertHistoryStore
  const fallbackStore = createAlertHistoryStore({
    projectId: "pulsenet-prod-in",
    firestoreCollection: ""
  });
  assert.ok(fallbackStore instanceof InMemoryAlertHistoryStore);
});

test("kill-switch surfaces Cloud Billing API and Firestore HTTP failures cleanly", async () => {
  const failingFirestoreStore = new FirestoreRestAlertHistoryStore({
    projectId: "pulsenet-prod-in",
    collection: "pulsenet_killswitch_state",
    tokenProvider: async () => "gcp-metadata-token",
    fetchImpl: async () => ({ status: 503, ok: false, async json() { return {}; } })
  });

  await assert.rejects(
    () => failingFirestoreStore.getLastAlert("pulsenet-prod-in", "2026-12-01T00:00:00Z"),
    /HTTP 503/
  );

  const failingBillingClient = {
    async isBillingEnabled() {
      throw new Error("Cloud Billing getBillingInfo failed (HTTP 403).");
    },
    async disableBilling() {
      throw new Error("Should not be called when getBillingInfo fails.");
    }
  };

  await assert.rejects(
    () =>
      evaluateKillSwitch({
        notification: parseBudgetNotification(
          encodePubSubBudget({
            costAmount: 5500,
            budgetAmount: 5000,
            currencyCode: "INR",
            alertThresholdExceeded: 1.0,
            costIntervalStart: "2026-12-01T00:00:00Z"
          })
        ),
        projectId: "pulsenet-sandbox-in",
        armed: true,
        alertHistoryStore: new InMemoryAlertHistoryStore(),
        billingClient: failingBillingClient
      }),
    /HTTP 403/
  );
});

test("getAccessTokenFromMetadataServer returns token and rejects HTTP or empty payload errors", async () => {
  const token = await getAccessTokenFromMetadataServer(async (url, init) => {
    assert.match(url, /metadata\.google\.internal/);
    assert.equal(init.headers["Metadata-Flavor"], "Google");
    return { ok: true, status: 200, async json() { return { access_token: "ya29.test-token" }; } };
  });
  assert.equal(token, "ya29.test-token");

  await assert.rejects(
    () => getAccessTokenFromMetadataServer(async () => ({ ok: false, status: 500, async json() { return {}; } })),
    /HTTP 500/
  );

  await assert.rejects(
    () => getAccessTokenFromMetadataServer(async () => ({ ok: true, status: 200, async json() { return {}; } })),
    /no access_token/
  );
});

test("createGcpCloudBillingClient queries and unlinks Cloud Billing and surfaces HTTP failures", async () => {
  const calls = [];
  const client = createGcpCloudBillingClient({
    tokenProvider: async () => "ya29.billing-token",
    fetchImpl: async (url, init = {}) => {
      calls.push({ url, method: init.method ?? "GET", body: init.body ?? null, auth: init.headers?.Authorization });
      if ((init.method ?? "GET") === "GET") {
        return { ok: true, status: 200, async json() { return { billingEnabled: true }; } };
      }
      return { ok: true, status: 200, async json() { return { billingAccountName: "" }; } };
    }
  });

  assert.equal(await client.isBillingEnabled("pulsenet-sandbox"), true);
  const unlinked = await client.disableBilling("pulsenet-sandbox");
  assert.equal(unlinked.billingAccountName, "");
  assert.equal(calls.length, 2);
  assert.equal(calls[0].auth, "Bearer ya29.billing-token");
  assert.equal(calls[1].method, "PUT");
  assert.equal(calls[1].body, JSON.stringify({ billingAccountName: "" }));

  const failingClient = createGcpCloudBillingClient({
    tokenProvider: async () => "ya29.billing-token",
    fetchImpl: async () => ({ ok: false, status: 403, async json() { return {}; } })
  });
  await assert.rejects(() => failingClient.isBillingEnabled("pulsenet-sandbox"), /getBillingInfo failed \(HTTP 403\)/);
  await assert.rejects(() => failingClient.disableBilling("pulsenet-sandbox"), /updateBillingInfo failed \(HTTP 403\)/);
});

test("stopBilling entrypoint handles Pub/Sub CloudEvents in dry-run and armed modes end-to-end", async () => {
  let billingEnabled = true;
  const mockFetch = async (url, init = {}) => {
    if (String(url).includes("metadata.google.internal")) {
      return { ok: true, status: 200, async json() { return { access_token: "ya29.e2e" }; } };
    }
    if ((init.method ?? "GET") === "GET") {
      return { ok: true, status: 200, async json() { return { billingEnabled }; } };
    }
    if (init.method === "PUT") {
      billingEnabled = false;
      return { ok: true, status: 200, async json() { return { billingAccountName: "" }; } };
    }
    return { ok: false, status: 404, async json() { return {}; } };
  };

  const cloudEvent = {
    data: {
      message: encodePubSubBudget({
        costAmount: 5500,
        budgetAmount: 5000,
        currencyCode: "INR",
        alertThresholdExceeded: 1.0,
        costIntervalStart: "2026-12-01T00:00:00Z"
      })
    }
  };

  const dryRun = await stopBilling(cloudEvent, {
    fetchImpl: mockFetch,
    env: { GCP_PROJECT_ID: "pulsenet-sandbox", KILL_SWITCH_ARMED: "false" },
    alertHistoryStore: new InMemoryAlertHistoryStore()
  });
  assert.equal(dryRun.action, "DRY_RUN_WOULD_DISABLE_BILLING");
  assert.equal(billingEnabled, true);

  const armed = await stopBilling(cloudEvent, {
    fetchImpl: mockFetch,
    env: { GCP_PROJECT_ID: "pulsenet-sandbox", KILL_SWITCH_ARMED: "true" },
    alertHistoryStore: new InMemoryAlertHistoryStore()
  });
  assert.equal(armed.action, "BILLING_DISABLED");
  assert.equal(billingEnabled, false);

  const alreadyOff = await stopBilling(cloudEvent, {
    fetchImpl: mockFetch,
    env: { GCP_PROJECT_ID: "pulsenet-sandbox", KILL_SWITCH_ARMED: "true" },
    alertHistoryStore: new InMemoryAlertHistoryStore()
  });
  assert.equal(alreadyOff.action, "ALREADY_DISABLED");
});
