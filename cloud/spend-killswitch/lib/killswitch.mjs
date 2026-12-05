/**
 * PulseNet Google Cloud Spend Kill-Switch Decision Engine.
 *
 * Supports two automated circuit-breaker triggers:
 * 1. Hard Budget Cap: `costAmount >= budgetAmount` (100% threshold reached).
 * 2. Spend-Avalanche Velocity Trigger: Two escalating threshold alerts arrive within
 *    `velocityWindowSeconds` (default 600s / 10 min), indicating a retry storm or DDoS loop
 *    that could overshoot the budget during GCP billing reporting lag.
 *
 * Safety Guard:
 * Defaults to DRY_RUN (`armed = false`) unless explicitly armed (`KILL_SWITCH_ARMED=true`).
 * Intended ONLY for sandbox or non-critical projects because unlinking billing immediately
 * terminates running services without grace periods.
 */

export function parseBudgetNotification(pubsubMessage) {
  if (!pubsubMessage) {
    throw new Error("Empty Pub/Sub message.");
  }
  const rawData =
    typeof pubsubMessage.data === "string"
      ? Buffer.from(pubsubMessage.data, "base64").toString("utf8")
      : JSON.stringify(pubsubMessage);

  const payload = JSON.parse(rawData);
  const costAmount = Number(payload.costAmount);
  const budgetAmount = Number(payload.budgetAmount);
  const alertThresholdExceeded =
    payload.alertThresholdExceeded !== undefined ? Number(payload.alertThresholdExceeded) : null;

  if (!Number.isFinite(costAmount) || !Number.isFinite(budgetAmount) || budgetAmount <= 0) {
    throw new Error("Invalid budget notification: missing numeric costAmount or budgetAmount.");
  }

  return {
    budgetDisplayName: String(payload.budgetDisplayName ?? "pulsenet-budget"),
    costAmount,
    budgetAmount,
    currencyCode: String(payload.currencyCode ?? "INR"),
    alertThresholdExceeded,
    costIntervalStart: String(payload.costIntervalStart ?? "")
  };
}

export async function evaluateKillSwitch({
  notification,
  projectId,
  armed = false,
  velocityWindowSeconds = 600,
  velocityMinThreshold = 0.8,
  nowMs = Date.now(),
  alertHistoryStore,
  billingClient
}) {
  if (!projectId || typeof projectId !== "string") {
    throw new Error("GCP_PROJECT_ID is required.");
  }

  const ratio = notification.costAmount / notification.budgetAmount;
  const hardCapTriggered = notification.costAmount >= notification.budgetAmount;

  let velocityTriggered = false;
  let deltaSeconds = null;
  if (alertHistoryStore && notification.alertThresholdExceeded !== null) {
    const prev = await alertHistoryStore.getLastAlert(projectId, notification.costIntervalStart);
    if (
      prev &&
      notification.alertThresholdExceeded >= velocityMinThreshold &&
      notification.alertThresholdExceeded > prev.threshold
    ) {
      deltaSeconds = Math.max(0, Math.round((nowMs - prev.timestampMs) / 1000));
      if (deltaSeconds <= velocityWindowSeconds) {
        velocityTriggered = true;
      }
    }
    await alertHistoryStore.recordAlert(projectId, notification.costIntervalStart, {
      threshold: notification.alertThresholdExceeded,
      costAmount: notification.costAmount,
      timestampMs: nowMs
    });
  }

  if (!hardCapTriggered && !velocityTriggered) {
    return {
      action: "NOOP",
      projectId,
      ratio,
      costAmount: notification.costAmount,
      budgetAmount: notification.budgetAmount,
      currencyCode: notification.currencyCode,
      reason: "Spend below budget cap and velocity thresholds."
    };
  }

  const triggerReason = hardCapTriggered
    ? `Hard budget cap reached (${notification.costAmount}/${notification.budgetAmount} ${notification.currencyCode}).`
    : `Spend-avalanche velocity detected (threshold ${notification.alertThresholdExceeded} reached within ${deltaSeconds}s <= ${velocityWindowSeconds}s).`;

  if (!armed) {
    return {
      action: "DRY_RUN_WOULD_DISABLE_BILLING",
      projectId,
      triggerReason,
      costAmount: notification.costAmount,
      budgetAmount: notification.budgetAmount,
      currencyCode: notification.currencyCode
    };
  }

  const billingEnabled = await billingClient.isBillingEnabled(projectId);
  if (!billingEnabled) {
    return {
      action: "ALREADY_DISABLED",
      projectId,
      triggerReason
    };
  }

  await billingClient.disableBilling(projectId);
  return {
    action: "BILLING_DISABLED",
    projectId,
    triggerReason,
    costAmount: notification.costAmount,
    budgetAmount: notification.budgetAmount,
    currencyCode: notification.currencyCode
  };
}

export class InMemoryAlertHistoryStore {
  constructor() {
    this.map = new Map();
  }

  async getLastAlert(projectId, intervalStart) {
    return this.map.get(`${projectId}:${intervalStart}`) ?? null;
  }

  async recordAlert(projectId, intervalStart, entry) {
    this.map.set(`${projectId}:${intervalStart}`, entry);
  }
}
