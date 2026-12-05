import test from "node:test";
import assert from "node:assert/strict";
import {
  InMemoryAlertHistoryStore,
  evaluateKillSwitch,
  parseBudgetNotification
} from "../lib/killswitch.mjs";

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
