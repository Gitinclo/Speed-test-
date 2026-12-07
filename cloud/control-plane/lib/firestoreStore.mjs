import {
  PLAY_NOTIFICATION_TO_STATUS,
  mapSubscriptionIdToTier,
  normalizeAuthoritativeEntitlement,
  sanitizeTelemetryRecord
} from "./store.mjs";
import { sha256Hex } from "./security.mjs";

const METADATA_TOKEN_URL =
  "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token";
const DEFAULT_FIRESTORE_API_BASE = "https://firestore.googleapis.com/v1";

export async function fetchGcpMetadataAccessToken(fetchImpl = globalThis.fetch) {
  const res = await fetchImpl(METADATA_TOKEN_URL, {
    headers: { "Metadata-Flavor": "Google" }
  });
  if (!res.ok) {
    throw new Error(`Failed to fetch GCP metadata OAuth token (HTTP ${res.status}).`);
  }
  const data = await res.json();
  if (!data?.access_token) {
    throw new Error("GCP metadata token response missing access_token.");
  }
  return data.access_token;
}

function safeDocId(raw) {
  return String(raw ?? "")
    .trim()
    .replace(/[^A-Za-z0-9_-]/g, "_")
    .slice(0, 120);
}

/**
 * Zero-dependency Firestore REST v1 persistence store for PulseNet's Cloud Run control plane.
 * Keeps device HMAC keys, atomic replay nonces, redacted telemetry records, and authoritative
 * Play Billing RTDN entitlements consistent across horizontal replicas and scale-to-zero restarts.
 */
export class FirestoreRestControlPlaneStore {
  constructor({
    projectId,
    collectionPrefix = "pulsenet",
    databaseId = "(default)",
    tokenProvider = () => fetchGcpMetadataAccessToken(),
    fetchImpl = globalThis.fetch,
    firestoreBaseUrl = DEFAULT_FIRESTORE_API_BASE
  }) {
    if (!projectId || typeof projectId !== "string") {
      throw new Error("FirestoreRestControlPlaneStore requires a non-empty projectId.");
    }
    this.projectId = projectId;
    this.collectionPrefix = String(collectionPrefix || "pulsenet").replace(/[^A-Za-z0-9_]/g, "_");
    this.databaseId = databaseId;
    this.tokenProvider = tokenProvider;
    this.fetchImpl = fetchImpl;
    this.firestoreBaseUrl = firestoreBaseUrl.replace(/\/+$/, "");
  }

  documentsRoot() {
    return `${this.firestoreBaseUrl}/projects/${encodeURIComponent(this.projectId)}/databases/${encodeURIComponent(this.databaseId)}/documents`;
  }

  collectionUrl(suffix) {
    return `${this.documentsRoot()}/${encodeURIComponent(`${this.collectionPrefix}_${suffix}`)}`;
  }

  documentUrl(suffix, docId) {
    return `${this.collectionUrl(suffix)}/${encodeURIComponent(safeDocId(docId))}`;
  }

  async authedFetch(url, options = {}) {
    const token = await this.tokenProvider();
    return this.fetchImpl(url, {
      ...options,
      headers: {
        Authorization: `Bearer ${token}`,
        Accept: "application/json",
        ...(options.headers ?? {})
      }
    });
  }

  async getDeviceKey(keyId) {
    const res = await this.authedFetch(this.documentUrl("device_keys", keyId), { method: "GET" });
    if (res.status === 404) return null;
    if (!res.ok) {
      throw new Error(`Firestore getDeviceKey failed (HTTP ${res.status}).`);
    }
    const doc = await res.json();
    const b64 = doc?.fields?.deviceKeyBase64?.stringValue;
    if (!b64) return null;
    const buf = Buffer.from(b64, "base64");
    return buf.length === 32 ? buf : null;
  }

  async saveDeviceKey(keyId, keyBytes) {
    const url =
      `${this.documentUrl("device_keys", keyId)}` +
      "?updateMask.fieldPaths=keyId&updateMask.fieldPaths=deviceKeyBase64&updateMask.fieldPaths=updatedAtIso";
    const res = await this.authedFetch(url, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        fields: {
          keyId: { stringValue: String(keyId) },
          deviceKeyBase64: { stringValue: Buffer.from(keyBytes).toString("base64") },
          updatedAtIso: { stringValue: new Date().toISOString() }
        }
      })
    });
    if (!res.ok) {
      throw new Error(`Firestore saveDeviceKey failed (HTTP ${res.status}).`);
    }
  }

  /**
   * Atomically creates a replay-nonce document using Firestore create-only POST (?documentId=...).
   * Returns `{ ok: false, duplicate: true }` if any replica already claimed the nonce (HTTP 409).
   */
  async claimReplayNonce(keyId, nonce, nowMs = Date.now(), ttlMs = 600_000) {
    const docId = sha256Hex(`${keyId}:${nonce}`).slice(0, 48);
    const url = `${this.collectionUrl("replay_nonces")}?documentId=${encodeURIComponent(docId)}`;
    const res = await this.authedFetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        fields: {
          keyId: { stringValue: String(keyId) },
          seenAtMs: { integerValue: String(Math.round(nowMs)) },
          expiresAtMs: { integerValue: String(Math.round(nowMs + ttlMs)) }
        }
      })
    });
    if (res.status === 409) {
      return { ok: false, duplicate: true };
    }
    if (!res.ok) {
      throw new Error(`Firestore claimReplayNonce failed (HTTP ${res.status}).`);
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

      const docId = `${safeDocId(deviceKeyId)}__${sanitized.recordTimestampMillis}`;
      const url = `${this.collectionUrl("telemetry_records")}?documentId=${encodeURIComponent(docId)}`;
      const res = await this.authedFetch(url, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          fields: encodeTelemetryFields(deviceKeyId, sanitized)
        })
      });
      if (res.status === 409) {
        deduplicatedCount += 1;
        continue;
      }
      if (!res.ok) {
        throw new Error(`Firestore ingestTelemetryBatch failed (HTTP ${res.status}).`);
      }
      acceptedCount += 1;
    }

    return {
      acceptedCount,
      deduplicatedCount,
      serverWatermarkMillis: watermark
    };
  }

  async queryTelemetrySince(deviceKeyId, sinceMillis = 0, limit = 50) {
    const safeLimit = Math.max(1, Math.min(200, Number(limit) || 50));
    const url = `${this.documentsRoot()}:runQuery`;
    const res = await this.authedFetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        structuredQuery: {
          from: [{ collectionId: `${this.collectionPrefix}_telemetry_records` }],
          where: {
            compositeFilter: {
              op: "AND",
              filters: [
                {
                  fieldFilter: {
                    field: { fieldPath: "deviceKeyId" },
                    op: "EQUAL",
                    value: { stringValue: String(deviceKeyId) }
                  }
                },
                {
                  fieldFilter: {
                    field: { fieldPath: "recordTimestampMillis" },
                    op: "GREATER_THAN",
                    value: { integerValue: String(Math.max(0, Math.round(Number(sinceMillis) || 0))) }
                  }
                }
              ]
            }
          },
          orderBy: [{ field: { fieldPath: "recordTimestampMillis" }, direction: "ASCENDING" }],
          limit: safeLimit
        }
      })
    });
    if (!res.ok) {
      throw new Error(`Firestore queryTelemetrySince failed (HTTP ${res.status}).`);
    }
    const rows = await res.json();
    if (!Array.isArray(rows)) return [];
    const results = [];
    for (const row of rows) {
      if (row?.document?.fields) {
        results.push(decodeTelemetryFields(row.document.fields));
      }
    }
    return results.slice(0, safeLimit);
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

    // Atomic cross-replica deduplication of RTDN messageId via create-only POST
    const rtdnDocId = sha256Hex(String(messageId)).slice(0, 48);
    const rtdnUrl = `${this.collectionUrl("rtdn_events")}?documentId=${encodeURIComponent(rtdnDocId)}`;
    const rtdnRes = await this.authedFetch(rtdnUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        fields: {
          messageId: { stringValue: String(messageId) },
          purchaseTokenHash: { stringValue: String(purchaseTokenHash) },
          notificationType: { integerValue: String(Number(notificationType)) },
          eventTimeMillis: { integerValue: String(Math.round(eventTimeMillis)) }
        }
      })
    });
    if (rtdnRes.status === 409) {
      return { applied: false, duplicate: true, reason: "Duplicate RTDN messageId ignored." };
    }
    if (!rtdnRes.ok) {
      throw new Error(`Firestore RTDN deduplication write failed (HTTP ${rtdnRes.status}).`);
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
      purchaseTokenHash,
      authoritativeTier: mappedStatus === "EXPIRED" || mappedStatus === "REVOKED" ? "FREE" : tier,
      authoritativeStatus: mappedStatus,
      expiresAtMillis: expiresAtMillis ?? existing?.expiresAtMillis ?? null,
      eventTimeMillis,
      lastMessageId: messageId
    };

    const entUrl =
      `${this.documentUrl("entitlements", purchaseTokenHash)}` +
      "?updateMask.fieldPaths=purchaseTokenHash" +
      "&updateMask.fieldPaths=authoritativeTier" +
      "&updateMask.fieldPaths=authoritativeStatus" +
      "&updateMask.fieldPaths=expiresAtMillis" +
      "&updateMask.fieldPaths=eventTimeMillis" +
      "&updateMask.fieldPaths=lastMessageId";
    const entRes = await this.authedFetch(entUrl, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        fields: {
          purchaseTokenHash: { stringValue: updated.purchaseTokenHash },
          authoritativeTier: { stringValue: updated.authoritativeTier },
          authoritativeStatus: { stringValue: updated.authoritativeStatus },
          expiresAtMillis:
            updated.expiresAtMillis === null
              ? { nullValue: null }
              : { integerValue: String(Math.round(updated.expiresAtMillis)) },
          eventTimeMillis: { integerValue: String(Math.round(updated.eventTimeMillis)) },
          lastMessageId: { stringValue: String(updated.lastMessageId) }
        }
      })
    });
    if (!entRes.ok) {
      throw new Error(`Firestore entitlement update failed (HTTP ${entRes.status}).`);
    }
    return { applied: true, entitlement: updated };
  }

  async getAuthoritativeEntitlement(purchaseTokenHash) {
    if (!purchaseTokenHash) return null;
    const res = await this.authedFetch(this.documentUrl("entitlements", purchaseTokenHash), {
      method: "GET"
    });
    if (res.status === 404) return null;
    if (!res.ok) {
      throw new Error(`Firestore getAuthoritativeEntitlement failed (HTTP ${res.status}).`);
    }
    const doc = await res.json();
    const f = doc?.fields;
    if (!f) return null;
    return normalizeAuthoritativeEntitlement({
      purchaseTokenHash: String(f.purchaseTokenHash?.stringValue ?? purchaseTokenHash),
      authoritativeTier: String(f.authoritativeTier?.stringValue ?? "FREE"),
      authoritativeStatus: String(f.authoritativeStatus?.stringValue ?? "FREE"),
      expiresAtMillis:
        f.expiresAtMillis?.integerValue !== undefined ? Number(f.expiresAtMillis.integerValue) : null,
      eventTimeMillis: Number(f.eventTimeMillis?.integerValue ?? 0),
      lastMessageId: String(f.lastMessageId?.stringValue ?? "")
    });
  }

  async deleteDeviceData(deviceKeyId) {
    const queryUrl = `${this.documentsRoot()}:runQuery`;
    const queryRes = await this.authedFetch(queryUrl, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        structuredQuery: {
          from: [{ collectionId: `${this.collectionPrefix}_telemetry_records` }],
          where: {
            fieldFilter: {
              field: { fieldPath: "deviceKeyId" },
              op: "EQUAL",
              value: { stringValue: String(deviceKeyId) }
            }
          }
        }
      })
    });
    if (!queryRes.ok) {
      throw new Error(`Firestore deleteDeviceData query failed (HTTP ${queryRes.status}).`);
    }
    const rows = await queryRes.json();
    let deletedTelemetryCount = 0;
    if (Array.isArray(rows)) {
      for (const row of rows) {
        const docName = row?.document?.name;
        if (!docName || typeof docName !== "string") continue;
        const delUrl = `${this.firestoreBaseUrl}/${docName.replace(/^\/+/, "")}`;
        const delRes = await this.authedFetch(delUrl, { method: "DELETE" });
        if (delRes.ok) {
          deletedTelemetryCount += 1;
        } else if (delRes.status !== 404) {
          throw new Error(`Firestore deleteDeviceData record delete failed (HTTP ${delRes.status}).`);
        }
      }
    }

    const keyDelRes = await this.authedFetch(this.documentUrl("device_keys", deviceKeyId), {
      method: "DELETE"
    });
    if (!keyDelRes.ok && keyDelRes.status !== 404) {
      throw new Error(`Firestore deleteDeviceData key delete failed (HTTP ${keyDelRes.status}).`);
    }

    return {
      deletedTelemetryCount,
      deletedDecisionCount: 0,
      deviceKeyRevoked: keyDelRes.status !== 404
    };
  }
}

function encodeTelemetryFields(deviceKeyId, r) {
  return {
    deviceKeyId: { stringValue: String(deviceKeyId) },
    recordTimestampMillis: { integerValue: String(Math.round(r.recordTimestampMillis)) },
    downloadMbps: { doubleValue: r.downloadMbps },
    uploadMbps: { doubleValue: r.uploadMbps },
    pingMs: { doubleValue: r.pingMs },
    jitterMs: { doubleValue: r.jitterMs },
    loadedDownloadPingMs: { doubleValue: r.loadedDownloadPingMs },
    loadedUploadPingMs: { doubleValue: r.loadedUploadPingMs },
    bufferbloatGrade: { stringValue: r.bufferbloatGrade },
    networkType: { stringValue: r.networkType },
    redactedNetworkLabel: { stringValue: r.redactedNetworkLabel },
    serverRegion: { stringValue: r.serverRegion },
    dataUsedMb: { doubleValue: r.dataUsedMb },
    isBackground: { booleanValue: r.isBackground }
  };
}

function decodeTelemetryFields(f) {
  return {
    recordTimestampMillis: Number(f.recordTimestampMillis?.integerValue ?? 0),
    downloadMbps: Number(f.downloadMbps?.doubleValue ?? f.downloadMbps?.integerValue ?? 0),
    uploadMbps: Number(f.uploadMbps?.doubleValue ?? f.uploadMbps?.integerValue ?? 0),
    pingMs: Number(f.pingMs?.doubleValue ?? f.pingMs?.integerValue ?? 0),
    jitterMs: Number(f.jitterMs?.doubleValue ?? f.jitterMs?.integerValue ?? 0),
    loadedDownloadPingMs: Number(f.loadedDownloadPingMs?.doubleValue ?? f.loadedDownloadPingMs?.integerValue ?? 0),
    loadedUploadPingMs: Number(f.loadedUploadPingMs?.doubleValue ?? f.loadedUploadPingMs?.integerValue ?? 0),
    bufferbloatGrade: String(f.bufferbloatGrade?.stringValue ?? "UNKNOWN"),
    networkType: String(f.networkType?.stringValue ?? "UNKNOWN"),
    redactedNetworkLabel: String(f.redactedNetworkLabel?.stringValue ?? "Redacted"),
    serverRegion: String(f.serverRegion?.stringValue ?? "AUTO"),
    dataUsedMb: Number(f.dataUsedMb?.doubleValue ?? f.dataUsedMb?.integerValue ?? 0),
    isBackground: Boolean(f.isBackground?.booleanValue)
  };
}
