import { redactText } from "./security.mjs";

export const MAX_RECORD_JSON_BYTES = 2_048;

export const PLAY_NOTIFICATION_TO_STATUS = new Map([
  [1, "ACTIVE"],       // SUBSCRIPTION_RECOVERED
  [2, "ACTIVE"],       // SUBSCRIPTION_RENEWED
  [3, "CANCELED"],     // SUBSCRIPTION_CANCELED
  [4, "ACTIVE"],       // SUBSCRIPTION_PURCHASED
  [5, "PAST_DUE"],     // SUBSCRIPTION_ON_HOLD
  [6, "GRACE_PERIOD"], // SUBSCRIPTION_IN_GRACE_PERIOD
  [7, "ACTIVE"],       // SUBSCRIPTION_RESTARTED
  [10, "PAUSED"],      // SUBSCRIPTION_PAUSED
  [12, "REVOKED"],     // SUBSCRIPTION_REVOKED
  [13, "EXPIRED"]      // SUBSCRIPTION_EXPIRED
]);

export const ALLOWED_SUBSCRIPTION_IDS = new Set([
  "pulsenet_pro_monthly",
  "pulsenet_pro_annual",
  "pulsenet_enterprise_monthly"
]);

export const ALLOWED_RECURRING_TIERS = new Set([
  "FREE",
  "PRO_MONTHLY",
  "PRO_ANNUAL",
  "ENTERPRISE_MONTHLY"
]);

export function mapSubscriptionIdToTier(subscriptionId) {
  const normalized = String(subscriptionId ?? "").trim().toLowerCase();
  if (!normalized || normalized.includes("lifetime") || !ALLOWED_SUBSCRIPTION_IDS.has(normalized)) {
    return null;
  }
  if (normalized === "pulsenet_enterprise_monthly") return "ENTERPRISE_MONTHLY";
  if (normalized === "pulsenet_pro_annual") return "PRO_ANNUAL";
  if (normalized === "pulsenet_pro_monthly") return "PRO_MONTHLY";
  return null;
}

export function normalizeAuthoritativeEntitlement(record) {
  if (!record || typeof record !== "object") {
    return null;
  }
  const tier = String(record.authoritativeTier ?? "FREE").trim().toUpperCase();
  if (tier.includes("LIFETIME") || !ALLOWED_RECURRING_TIERS.has(tier)) {
    return {
      ...record,
      authoritativeTier: "FREE",
      authoritativeStatus: "FREE",
      expiresAtMillis: null,
      legacyLifetimeReset: true
    };
  }
  return record;
}

export function sanitizeTelemetryRecord(raw) {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    return null;
  }
  const serializedSize = Buffer.byteLength(JSON.stringify(raw), "utf8");
  if (serializedSize > MAX_RECORD_JSON_BYTES) {
    throw new Error(`Telemetry record exceeds maximum serialized complexity of ${MAX_RECORD_JSON_BYTES} bytes.`);
  }
  const ts = Number(raw.recordTimestampMillis);
  if (!Number.isFinite(ts) || ts <= 0) {
    return null;
  }
  return {
    recordTimestampMillis: Math.round(ts),
    downloadMbps: clampFiniteNumber(raw.downloadMbps, 0, 100_000),
    uploadMbps: clampFiniteNumber(raw.uploadMbps, 0, 100_000),
    pingMs: clampFiniteNumber(raw.pingMs, 0, 60_000),
    jitterMs: clampFiniteNumber(raw.jitterMs, 0, 60_000),
    loadedDownloadPingMs: clampFiniteNumber(raw.loadedDownloadPingMs, 0, 60_000),
    loadedUploadPingMs: clampFiniteNumber(raw.loadedUploadPingMs, 0, 60_000),
    bufferbloatGrade: String(raw.bufferbloatGrade ?? "UNKNOWN").slice(0, 12),
    networkType: String(raw.networkType ?? "UNKNOWN").slice(0, 24),
    redactedNetworkLabel: redactText(String(raw.redactedNetworkLabel ?? "Redacted")),
    serverRegion: redactText(String(raw.serverRegion ?? "AUTO")).slice(0, 48),
    dataUsedMb: clampFiniteNumber(raw.dataUsedMb, 0, 100_000),
    isBackground: Boolean(raw.isBackground)
  };
}

function clampFiniteNumber(val, min, max) {
  const n = Number(val);
  if (!Number.isFinite(n)) return min;
  return Math.min(max, Math.max(min, n));
}

/**
 * In-memory control-plane store implementing the same async interface as
 * `FirestoreRestControlPlaneStore` for deterministic offline tests and local dev.
 */
export class ControlPlaneStore {
  constructor({
    initialDeviceKeys = null,
    maxRecordsPerDevice = 5_000,
    maxSeenNonces = 10_000
  } = {}) {
    this.deviceKeys = new Map();
    if (initialDeviceKeys instanceof Map) {
      for (const [k, v] of initialDeviceKeys.entries()) {
        this.deviceKeys.set(k, Buffer.from(v));
      }
    }
    this.telemetryByDevice = new Map(); // deviceKeyId -> Map<timestampMillis, record>
    this.decisionsByDevice = new Map(); // deviceKeyId -> Map<timestampMillis, evaluation>
    this.rtdnProcessedIds = new Set();  // messageId deduplication
    this.entitlementsByTokenHash = new Map(); // purchaseTokenHash -> entitlement record
    this.seenNonces = new Map(); // `${keyId}:${nonce}` -> expiresAtMs
    this.maxRecordsPerDevice = maxRecordsPerDevice;
    this.maxSeenNonces = maxSeenNonces;
  }

  async getDeviceKey(keyId) {
    return this.deviceKeys.get(keyId) ?? null;
  }

  async saveDeviceKey(keyId, keyBytes) {
    this.deviceKeys.set(keyId, Buffer.from(keyBytes));
  }

  async claimReplayNonce(keyId, nonce, nowMs = Date.now(), ttlMs = 600_000) {
    const nonceKey = `${keyId}:${nonce}`;
    const existingExpiry = this.seenNonces.get(nonceKey);
    if (existingExpiry !== undefined && existingExpiry > nowMs) {
      return { ok: false, duplicate: true };
    }
    this.seenNonces.set(nonceKey, nowMs + ttlMs);
    if (this.seenNonces.size > this.maxSeenNonces) {
      for (const [k, exp] of this.seenNonces.entries()) {
        if (exp <= nowMs) {
          this.seenNonces.delete(k);
        }
      }
    }
    return { ok: true, duplicate: false };
  }

  async ingestTelemetryBatch(deviceKeyId, records) {
    let deviceMap = this.telemetryByDevice.get(deviceKeyId);
    if (!deviceMap) {
      deviceMap = new Map();
      this.telemetryByDevice.set(deviceKeyId, deviceMap);
    }

    let acceptedCount = 0;
    let deduplicatedCount = 0;
    let watermark = 0;

    for (const raw of records) {
      const sanitized = sanitizeTelemetryRecord(raw);
      if (!sanitized) continue;
      if (sanitized.recordTimestampMillis > watermark) {
        watermark = sanitized.recordTimestampMillis;
      }
      if (deviceMap.has(sanitized.recordTimestampMillis)) {
        deduplicatedCount += 1;
        continue;
      }
      deviceMap.set(sanitized.recordTimestampMillis, sanitized);
      acceptedCount += 1;
    }

    // Bound per-device in-memory retention to prevent unbounded heap growth
    if (deviceMap.size > this.maxRecordsPerDevice) {
      const sortedKeys = Array.from(deviceMap.keys()).sort((a, b) => a - b);
      const overflow = deviceMap.size - this.maxRecordsPerDevice;
      for (let i = 0; i < overflow; i += 1) {
        deviceMap.delete(sortedKeys[i]);
      }
    }

    return {
      acceptedCount,
      deduplicatedCount,
      serverWatermarkMillis: watermark
    };
  }

  async queryTelemetrySince(deviceKeyId, sinceMillis = 0, limit = 50) {
    const deviceMap = this.telemetryByDevice.get(deviceKeyId);
    if (!deviceMap) return [];
    const safeLimit = Math.max(1, Math.min(200, Number(limit) || 50));
    const safeSince = Math.max(0, Number(sinceMillis) || 0);
    return Array.from(deviceMap.values())
      .filter((r) => r.recordTimestampMillis > safeSince)
      .sort((a, b) => a.recordTimestampMillis - b.recordTimestampMillis)
      .slice(0, safeLimit);
  }

  async applyPlayRtdn({
    messageId,
    purchaseTokenHash,
    notificationType,
    subscriptionId = "pulsenet_pro_annual",
    eventTimeMillis = Date.now(),
    expiresAtMillis = null
  }) {
    if (!messageId || !purchaseTokenHash) {
      return { applied: false, reason: "Missing messageId or purchaseTokenHash." };
    }
    if (this.rtdnProcessedIds.has(messageId)) {
      return { applied: false, duplicate: true, reason: "Duplicate RTDN messageId ignored." };
    }

    const mappedStatus = PLAY_NOTIFICATION_TO_STATUS.get(Number(notificationType));
    if (!mappedStatus) {
      return { applied: false, reason: `Unsupported notificationType: ${notificationType}` };
    }

    const tier = mapSubscriptionIdToTier(subscriptionId);
    if (!tier) {
      return {
        applied: false,
        reason: `Unsupported or lifetime subscriptionId rejected: ${subscriptionId || "(empty)"}`
      };
    }

    const existing = this.entitlementsByTokenHash.get(purchaseTokenHash);
    if (existing && eventTimeMillis < existing.eventTimeMillis) {
      return {
        applied: false,
        stale: true,
        reason: "Stale RTDN event older than current authoritative watermark."
      };
    }

    const updated = {
      purchaseTokenHash,
      authoritativeTier: mappedStatus === "EXPIRED" || mappedStatus === "REVOKED" ? "FREE" : tier,
      authoritativeStatus: mappedStatus,
      expiresAtMillis: expiresAtMillis ?? existing?.expiresAtMillis ?? null,
      eventTimeMillis,
      lastMessageId: messageId
    };
    this.rtdnProcessedIds.add(messageId);
    this.entitlementsByTokenHash.set(purchaseTokenHash, updated);
    return { applied: true, entitlement: updated };
  }

  async getAuthoritativeEntitlement(purchaseTokenHash) {
    return normalizeAuthoritativeEntitlement(this.entitlementsByTokenHash.get(purchaseTokenHash) ?? null);
  }

  async saveDecisionEvaluation(deviceKeyId, evaluation) {
    let deviceMap = this.decisionsByDevice.get(deviceKeyId);
    if (!deviceMap) {
      deviceMap = new Map();
      this.decisionsByDevice.set(deviceKeyId, deviceMap);
    }
    deviceMap.set(Number(evaluation.recordTimestampMillis), { ...evaluation });
    if (deviceMap.size > this.maxRecordsPerDevice) {
      const sortedKeys = Array.from(deviceMap.keys()).sort((a, b) => a - b);
      const overflow = deviceMap.size - this.maxRecordsPerDevice;
      for (let i = 0; i < overflow; i += 1) {
        deviceMap.delete(sortedKeys[i]);
      }
    }
    return evaluation;
  }

  async queryDecisionEvaluations(
    deviceKeyId,
    { verdictFilter = "ALL", sortBy = "NEWEST", limit = 50 } = {}
  ) {
    const deviceMap = this.decisionsByDevice.get(deviceKeyId);
    if (!deviceMap) return [];
    const safeLimit = Math.max(1, Math.min(200, Number(limit) || 50));
    const filterKey = String(verdictFilter ?? "ALL").toUpperCase();
    const sortKey = String(sortBy ?? "NEWEST").toUpperCase();

    let list = Array.from(deviceMap.values());
    if (filterKey === "GAMING_READY") {
      list = list.filter((e) => e.gamingReady);
    } else if (filterKey === "CALLS_READY") {
      list = list.filter((e) => e.videoCallReady);
    } else if (filterKey === "STREAMING_4K_READY") {
      list = list.filter((e) => e.streaming4kReady);
    } else if (filterKey === "SLA_DISPUTE") {
      list = list.filter((e) => e.slaDisputeRecommended);
    }

    if (sortKey === "HIGHEST_SCORE") {
      list.sort((a, b) => b.overallScore - a.overallScore || b.evaluatedAtMillis - a.evaluatedAtMillis);
    } else if (sortKey === "LOWEST_SCORE") {
      list.sort((a, b) => a.overallScore - b.overallScore || b.evaluatedAtMillis - a.evaluatedAtMillis);
    } else {
      list.sort((a, b) => b.evaluatedAtMillis - a.evaluatedAtMillis || b.recordTimestampMillis - a.recordTimestampMillis);
    }
    return list.slice(0, safeLimit);
  }

  async deleteDeviceData(deviceKeyId) {
    const telemetryMap = this.telemetryByDevice.get(deviceKeyId);
    const deletedTelemetryCount = telemetryMap ? telemetryMap.size : 0;
    this.telemetryByDevice.delete(deviceKeyId);

    const decisionMap = this.decisionsByDevice.get(deviceKeyId);
    const deletedDecisionCount = decisionMap ? decisionMap.size : 0;
    this.decisionsByDevice.delete(deviceKeyId);

    const deviceKeyRevoked = this.deviceKeys.delete(deviceKeyId);

    return {
      deletedTelemetryCount,
      deletedDecisionCount,
      deviceKeyRevoked
    };
  }
}
