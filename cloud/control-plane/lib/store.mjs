import { redactText } from "./security.mjs";

const PLAY_NOTIFICATION_TO_STATUS = new Map([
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

/**
 * In-memory pluggable control-plane store designed to mirror Firestore / Cloud SQL Postgres
 * collections (`telemetry_records`, `billing_entitlements`, `rtdn_events`).
 */
export class ControlPlaneStore {
  constructor() {
    this.telemetryByDevice = new Map(); // deviceKeyId -> Map<timestampMillis, record>
    this.rtdnProcessedIds = new Set();  // messageId deduplication
    this.entitlementsByTokenHash = new Map(); // purchaseTokenHash -> entitlement record
  }

  ingestTelemetryBatch(deviceKeyId, records) {
    let deviceMap = this.telemetryByDevice.get(deviceKeyId);
    if (!deviceMap) {
      deviceMap = new Map();
      this.telemetryByDevice.set(deviceKeyId, deviceMap);
    }

    let acceptedCount = 0;
    let deduplicatedCount = 0;
    let watermark = 0;

    for (const raw of records) {
      const ts = Number(raw.recordTimestampMillis);
      if (!Number.isFinite(ts) || ts <= 0) continue;
      if (ts > watermark) watermark = ts;

      if (deviceMap.has(ts)) {
        deduplicatedCount += 1;
        continue;
      }

      deviceMap.set(ts, {
        recordTimestampMillis: ts,
        downloadMbps: Number(raw.downloadMbps) || 0,
        uploadMbps: Number(raw.uploadMbps) || 0,
        pingMs: Number(raw.pingMs) || 0,
        jitterMs: Number(raw.jitterMs) || 0,
        loadedDownloadPingMs: Number(raw.loadedDownloadPingMs) || 0,
        loadedUploadPingMs: Number(raw.loadedUploadPingMs) || 0,
        bufferbloatGrade: String(raw.bufferbloatGrade ?? "UNKNOWN").slice(0, 12),
        networkType: String(raw.networkType ?? "UNKNOWN").slice(0, 24),
        redactedNetworkLabel: redactText(String(raw.redactedNetworkLabel ?? "Redacted")),
        serverRegion: redactText(String(raw.serverRegion ?? "AUTO")),
        dataUsedMb: Number(raw.dataUsedMb) || 0,
        isBackground: Boolean(raw.isBackground)
      });
      acceptedCount += 1;
    }

    return {
      acceptedCount,
      deduplicatedCount,
      serverWatermarkMillis: watermark
    };
  }

  queryTelemetrySince(deviceKeyId, sinceMillis = 0, limit = 50) {
    const deviceMap = this.telemetryByDevice.get(deviceKeyId);
    if (!deviceMap) return [];
    const safeLimit = Math.max(1, Math.min(200, Number(limit) || 50));
    return Array.from(deviceMap.values())
      .filter((r) => r.recordTimestampMillis > sinceMillis)
      .sort((a, b) => a.recordTimestampMillis - b.recordTimestampMillis)
      .slice(0, safeLimit);
  }

  applyPlayRtdn({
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

    const existing = this.entitlementsByTokenHash.get(purchaseTokenHash);
    if (existing && eventTimeMillis < existing.eventTimeMillis) {
      return {
        applied: false,
        stale: true,
        reason: "Stale RTDN event older than current authoritative watermark."
      };
    }

    const tier = mapSubscriptionIdToTier(subscriptionId);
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

  getAuthoritativeEntitlement(purchaseTokenHash) {
    return this.entitlementsByTokenHash.get(purchaseTokenHash) ?? null;
  }
}

function mapSubscriptionIdToTier(subscriptionId) {
  const lower = String(subscriptionId ?? "").toLowerCase();
  if (lower.includes("lifetime")) return "PRO_LIFETIME";
  if (lower.includes("annual") || lower.includes("year")) return "PRO_ANNUAL";
  if (lower.includes("month")) return "PRO_MONTHLY";
  return "PRO_ANNUAL";
}
