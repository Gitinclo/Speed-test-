import {
  PLAY_NOTIFICATION_TO_STATUS,
  mapSubscriptionIdToTier,
  normalizeAuthoritativeEntitlement,
  sanitizeTelemetryRecord
} from "./store.mjs";

const ALLOWED_SORT_ORDER = new Map([
  ["NEWEST", "evaluated_at_millis DESC, record_timestamp_millis DESC"],
  ["HIGHEST_SCORE", "overall_score DESC, evaluated_at_millis DESC"],
  ["LOWEST_SCORE", "overall_score ASC, evaluated_at_millis DESC"]
]);

const ALLOWED_VERDICT_FILTERS = new Set([
  "ALL",
  "GAMING_READY",
  "CALLS_READY",
  "STREAMING_4K_READY",
  "SLA_DISPUTE"
]);

/**
 * Parameterized PostgreSQL (Cloud SQL PG 16) control-plane storage adapter.
 *
 * Security invariants:
 * - 100% bound $1..$N SQL parameters — zero string-concatenated user input.
 * - Whitelist-mapped ORDER BY clauses only.
 * - Zero third-party npm dependencies: accepts any standard async `query(sql, params)` executor
 *   (e.g., `pg.Pool` at Cloud Run runtime or deterministic in-memory SQL test double).
 */
export class PostgresControlPlaneStore {
  constructor({ query, nowProvider = () => Date.now() } = {}) {
    if (typeof query !== "function") {
      throw new Error("PostgresControlPlaneStore requires a parameterized async query(sql, params) function.");
    }
    this.query = query;
    this.nowProvider = nowProvider;
  }

  async getDeviceKey(keyId) {
    const res = await this.query(
      "SELECT key_base64 FROM cp_device_keys WHERE key_id = $1 LIMIT 1",
      [String(keyId)]
    );
    const row = res?.rows?.[0];
    if (!row?.key_base64) return null;
    return Buffer.from(row.key_base64, "base64");
  }

  async saveDeviceKey(keyId, keyBytes) {
    await this.query(
      `INSERT INTO cp_device_keys (key_id, key_base64, updated_at_millis)
       VALUES ($1, $2, $3)
       ON CONFLICT (key_id) DO UPDATE SET
         key_base64 = EXCLUDED.key_base64,
         updated_at_millis = EXCLUDED.updated_at_millis`,
      [String(keyId), Buffer.from(keyBytes).toString("base64"), this.nowProvider()]
    );
  }

  async claimReplayNonce(keyId, nonce, nowMs = Date.now(), ttlMs = 600_000) {
    const nonceKey = `${keyId}:${nonce}`;
    const expiresAt = nowMs + ttlMs;
    const res = await this.query(
      `INSERT INTO cp_replay_nonces (nonce_key, expires_at_millis)
       VALUES ($1, $2)
       ON CONFLICT (nonce_key) DO NOTHING
       RETURNING nonce_key`,
      [nonceKey, expiresAt]
    );
    if ((res?.rows?.length ?? 0) === 0) {
      return { ok: false, duplicate: true };
    }
    return { ok: true, duplicate: false };
  }

  async ingestTelemetryBatch(deviceKeyId, records) {
    let acceptedCount = 0;
    let deduplicatedCount = 0;
    let watermark = 0;

    for (const raw of records) {
      const sanitized = sanitizeTelemetryRecord(raw);
      if (!sanitized) continue;
      if (sanitized.recordTimestampMillis > watermark) {
        watermark = sanitized.recordTimestampMillis;
      }
      const res = await this.query(
        `INSERT INTO cp_telemetry_records (
           device_key_id, record_timestamp_millis, download_mbps, upload_mbps,
           ping_ms, jitter_ms, loaded_download_ping_ms, loaded_upload_ping_ms,
           bufferbloat_grade, network_type, redacted_network_label, server_region,
           data_used_mb, is_background
         ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14)
         ON CONFLICT (device_key_id, record_timestamp_millis) DO NOTHING
         RETURNING record_timestamp_millis`,
        [
          String(deviceKeyId),
          sanitized.recordTimestampMillis,
          sanitized.downloadMbps,
          sanitized.uploadMbps,
          sanitized.pingMs,
          sanitized.jitterMs,
          sanitized.loadedDownloadPingMs,
          sanitized.loadedUploadPingMs,
          sanitized.bufferbloatGrade,
          sanitized.networkType,
          sanitized.redactedNetworkLabel,
          sanitized.serverRegion,
          sanitized.dataUsedMb,
          sanitized.isBackground
        ]
      );
      if ((res?.rows?.length ?? 0) > 0) {
        acceptedCount += 1;
      } else {
        deduplicatedCount += 1;
      }
    }

    return {
      acceptedCount,
      deduplicatedCount,
      serverWatermarkMillis: watermark
    };
  }

  async queryTelemetrySince(deviceKeyId, sinceMillis = 0, limit = 50) {
    const safeLimit = Math.max(1, Math.min(200, Number(limit) || 50));
    const safeSince = Math.max(0, Number(sinceMillis) || 0);
    const res = await this.query(
      `SELECT record_timestamp_millis, download_mbps, upload_mbps, ping_ms, jitter_ms,
              loaded_download_ping_ms, loaded_upload_ping_ms, bufferbloat_grade,
              network_type, redacted_network_label, server_region, data_used_mb, is_background
       FROM cp_telemetry_records
       WHERE device_key_id = $1 AND record_timestamp_millis > $2
       ORDER BY record_timestamp_millis ASC
       LIMIT $3`,
      [String(deviceKeyId), safeSince, safeLimit]
    );
    return (res?.rows ?? []).map((row) => ({
      recordTimestampMillis: Number(row.record_timestamp_millis),
      downloadMbps: Number(row.download_mbps),
      uploadMbps: Number(row.upload_mbps),
      pingMs: Number(row.ping_ms),
      jitterMs: Number(row.jitter_ms),
      loadedDownloadPingMs: Number(row.loaded_download_ping_ms ?? 0),
      loadedUploadPingMs: Number(row.loaded_upload_ping_ms ?? 0),
      bufferbloatGrade: String(row.bufferbloat_grade ?? "UNKNOWN"),
      networkType: String(row.network_type ?? "UNKNOWN"),
      redactedNetworkLabel: String(row.redacted_network_label ?? "Redacted"),
      serverRegion: String(row.server_region ?? "AUTO"),
      dataUsedMb: Number(row.data_used_mb ?? 0),
      isBackground: Boolean(row.is_background)
    }));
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

    const rtdnInsert = await this.query(
      `INSERT INTO cp_rtdn_events (
         message_id, purchase_token_hash, notification_type,
         subscription_id, event_time_millis, processed_at_millis
       ) VALUES ($1, $2, $3, $4, $5, $6)
       ON CONFLICT (message_id) DO NOTHING
       RETURNING message_id`,
      [
        String(messageId),
        String(purchaseTokenHash),
        Number(notificationType),
        String(subscriptionId),
        Number(eventTimeMillis),
        this.nowProvider()
      ]
    );
    if ((rtdnInsert?.rows?.length ?? 0) === 0) {
      return { applied: false, duplicate: true, reason: "Duplicate RTDN messageId ignored." };
    }

    const existing = await this.getAuthoritativeEntitlement(purchaseTokenHash);
    if (existing && eventTimeMillis < existing.eventTimeMillis) {
      return {
        applied: false,
        stale: true,
        reason: "Stale RTDN event older than current authoritative watermark."
      };
    }

    const updated = {
      purchaseTokenHash: String(purchaseTokenHash),
      authoritativeTier: mappedStatus === "EXPIRED" || mappedStatus === "REVOKED" ? "FREE" : tier,
      authoritativeStatus: mappedStatus,
      expiresAtMillis: expiresAtMillis ?? existing?.expiresAtMillis ?? null,
      eventTimeMillis: Number(eventTimeMillis),
      lastMessageId: String(messageId)
    };

    await this.query(
      `INSERT INTO cp_entitlements (
         purchase_token_hash, authoritative_tier, authoritative_status,
         expires_at_millis, event_time_millis, last_message_id
       ) VALUES ($1, $2, $3, $4, $5, $6)
       ON CONFLICT (purchase_token_hash) DO UPDATE SET
         authoritative_tier = EXCLUDED.authoritative_tier,
         authoritative_status = EXCLUDED.authoritative_status,
         expires_at_millis = EXCLUDED.expires_at_millis,
         event_time_millis = EXCLUDED.event_time_millis,
         last_message_id = EXCLUDED.last_message_id`,
      [
        updated.purchaseTokenHash,
        updated.authoritativeTier,
        updated.authoritativeStatus,
        updated.expiresAtMillis,
        updated.eventTimeMillis,
        updated.lastMessageId
      ]
    );
    return { applied: true, entitlement: updated };
  }

  async getAuthoritativeEntitlement(purchaseTokenHash) {
    const res = await this.query(
      `SELECT purchase_token_hash, authoritative_tier, authoritative_status,
              expires_at_millis, event_time_millis, last_message_id
       FROM cp_entitlements
       WHERE purchase_token_hash = $1
       LIMIT 1`,
      [String(purchaseTokenHash)]
    );
    const row = res?.rows?.[0];
    if (!row) return null;
    return normalizeAuthoritativeEntitlement({
      purchaseTokenHash: String(row.purchase_token_hash),
      authoritativeTier: String(row.authoritative_tier),
      authoritativeStatus: String(row.authoritative_status),
      expiresAtMillis: row.expires_at_millis != null ? Number(row.expires_at_millis) : null,
      eventTimeMillis: Number(row.event_time_millis),
      lastMessageId: String(row.last_message_id)
    });
  }

  async saveDecisionEvaluation(deviceKeyId, evaluation) {
    await this.query(
      `INSERT INTO cp_decision_evaluations (
         device_key_id, record_timestamp_millis, overall_score, tier_grade, category,
         gaming_ready, video_call_ready, streaming_4k_ready, sla_dispute_recommended,
         confidence_percent, summary_reason, recommended_action, evaluation_source,
         model_used, evaluated_at_millis
       ) VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, $15)
       ON CONFLICT (device_key_id, record_timestamp_millis) DO UPDATE SET
         overall_score = EXCLUDED.overall_score,
         tier_grade = EXCLUDED.tier_grade,
         category = EXCLUDED.category,
         gaming_ready = EXCLUDED.gaming_ready,
         video_call_ready = EXCLUDED.video_call_ready,
         streaming_4k_ready = EXCLUDED.streaming_4k_ready,
         sla_dispute_recommended = EXCLUDED.sla_dispute_recommended,
         confidence_percent = EXCLUDED.confidence_percent,
         summary_reason = EXCLUDED.summary_reason,
         recommended_action = EXCLUDED.recommended_action,
         evaluation_source = EXCLUDED.evaluation_source,
         model_used = EXCLUDED.model_used,
         evaluated_at_millis = EXCLUDED.evaluated_at_millis`,
      [
        String(deviceKeyId),
        Number(evaluation.recordTimestampMillis),
        Number(evaluation.overallScore),
        String(evaluation.tierGrade),
        String(evaluation.category),
        Boolean(evaluation.gamingReady),
        Boolean(evaluation.videoCallReady),
        Boolean(evaluation.streaming4kReady),
        Boolean(evaluation.slaDisputeRecommended),
        Number(evaluation.confidencePercent),
        String(evaluation.summaryReason),
        String(evaluation.recommendedAction),
        String(evaluation.evaluationSource),
        String(evaluation.modelUsed),
        Number(evaluation.evaluatedAtMillis)
      ]
    );
    return evaluation;
  }

  async queryDecisionEvaluations(
    deviceKeyId,
    { verdictFilter = "ALL", sortBy = "NEWEST", limit = 50 } = {}
  ) {
    const safeFilter = ALLOWED_VERDICT_FILTERS.has(String(verdictFilter).toUpperCase())
      ? String(verdictFilter).toUpperCase()
      : "ALL";
    const orderSql = ALLOWED_SORT_ORDER.get(String(sortBy).toUpperCase())
      ?? ALLOWED_SORT_ORDER.get("NEWEST");
    const safeLimit = Math.max(1, Math.min(200, Number(limit) || 50));

    const res = await this.query(
      `SELECT record_timestamp_millis, overall_score, tier_grade, category,
              gaming_ready, video_call_ready, streaming_4k_ready, sla_dispute_recommended,
              confidence_percent, summary_reason, recommended_action, evaluation_source,
              model_used, evaluated_at_millis
       FROM cp_decision_evaluations
       WHERE device_key_id = $1
         AND ($2 = 'ALL'
              OR ($2 = 'GAMING_READY' AND gaming_ready = TRUE)
              OR ($2 = 'CALLS_READY' AND video_call_ready = TRUE)
              OR ($2 = 'STREAMING_4K_READY' AND streaming_4k_ready = TRUE)
              OR ($2 = 'SLA_DISPUTE' AND sla_dispute_recommended = TRUE))
       ORDER BY ${orderSql}
       LIMIT $3`,
      [String(deviceKeyId), safeFilter, safeLimit]
    );

    return (res?.rows ?? []).map((row) => ({
      recordTimestampMillis: Number(row.record_timestamp_millis),
      overallScore: Number(row.overall_score),
      tierGrade: String(row.tier_grade),
      category: String(row.category),
      gamingReady: Boolean(row.gaming_ready),
      videoCallReady: Boolean(row.video_call_ready),
      streaming4kReady: Boolean(row.streaming_4k_ready),
      slaDisputeRecommended: Boolean(row.sla_dispute_recommended),
      confidencePercent: Number(row.confidence_percent),
      summaryReason: String(row.summary_reason),
      recommendedAction: String(row.recommended_action),
      evaluationSource: String(row.evaluation_source),
      modelUsed: String(row.model_used),
      evaluatedAtMillis: Number(row.evaluated_at_millis)
    }));
  }

  async deleteDeviceData(deviceKeyId) {
    const key = String(deviceKeyId);
    const telRes = await this.query(
      "DELETE FROM cp_telemetry_records WHERE device_key_id = $1 RETURNING record_timestamp_millis",
      [key]
    );
    const decRes = await this.query(
      "DELETE FROM cp_decision_evaluations WHERE device_key_id = $1 RETURNING record_timestamp_millis",
      [key]
    );
    const keyRes = await this.query(
      "DELETE FROM cp_device_keys WHERE key_id = $1 RETURNING key_id",
      [key]
    );
    return {
      deletedTelemetryCount: telRes?.rows?.length ?? 0,
      deletedDecisionCount: decRes?.rows?.length ?? 0,
      deviceKeyRevoked: (keyRes?.rows?.length ?? 0) > 0
    };
  }
}
