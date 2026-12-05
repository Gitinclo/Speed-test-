/**
 * Zero-dependency Firestore REST v1 persistence adapter for PulseNet's Spend Kill-Switch
 * velocity state. Survives Cloud Run Function cold starts and multi-instance scaling
 * without pulling in third-party npm packages.
 */

const DEFAULT_FIRESTORE_API_BASE = "https://firestore.googleapis.com/v1";

export function buildVelocityDocumentId(projectId, intervalStart) {
  const safeProject = String(projectId ?? "unknown")
    .trim()
    .replace(/[^A-Za-z0-9_-]/g, "_")
    .slice(0, 64);
  const safeInterval = String(intervalStart || "current")
    .trim()
    .replace(/[^A-Za-z0-9_-]/g, "_")
    .slice(0, 48);
  return `${safeProject}__${safeInterval}`;
}

export class FirestoreRestAlertHistoryStore {
  constructor({
    projectId,
    collection = "pulsenet_killswitch_state",
    tokenProvider,
    fetchImpl = globalThis.fetch,
    databaseId = "(default)",
    firestoreBaseUrl = DEFAULT_FIRESTORE_API_BASE
  }) {
    if (!projectId || typeof projectId !== "string") {
      throw new Error("FirestoreRestAlertHistoryStore requires a non-empty projectId.");
    }
    if (typeof tokenProvider !== "function") {
      throw new Error("FirestoreRestAlertHistoryStore requires an async tokenProvider function.");
    }
    if (typeof fetchImpl !== "function") {
      throw new Error("FirestoreRestAlertHistoryStore requires a fetch implementation.");
    }
    this.projectId = projectId;
    this.collection = collection;
    this.tokenProvider = tokenProvider;
    this.fetchImpl = fetchImpl;
    this.databaseId = databaseId;
    this.firestoreBaseUrl = firestoreBaseUrl.replace(/\/+$/, "");
  }

  documentUrl(projectId, intervalStart) {
    const docId = buildVelocityDocumentId(projectId, intervalStart);
    return `${this.firestoreBaseUrl}/projects/${encodeURIComponent(this.projectId)}/databases/${encodeURIComponent(this.databaseId)}/documents/${encodeURIComponent(this.collection)}/${encodeURIComponent(docId)}`;
  }

  async getLastAlert(projectId, intervalStart) {
    const token = await this.tokenProvider();
    const res = await this.fetchImpl(this.documentUrl(projectId, intervalStart), {
      method: "GET",
      headers: {
        Authorization: `Bearer ${token}`,
        Accept: "application/json"
      }
    });
    if (res.status === 404) {
      return null;
    }
    if (!res.ok) {
      throw new Error(`Firestore GET velocity alert failed (HTTP ${res.status}).`);
    }
    const doc = await res.json();
    const fields = doc?.fields;
    if (!fields) {
      return null;
    }
    const threshold = readNumericField(fields.threshold);
    const costAmount = readNumericField(fields.costAmount);
    const timestampMs = readNumericField(fields.timestampMs);
    if (!Number.isFinite(threshold) || !Number.isFinite(timestampMs)) {
      return null;
    }
    return {
      threshold,
      costAmount: Number.isFinite(costAmount) ? costAmount : 0,
      timestampMs
    };
  }

  async recordAlert(projectId, intervalStart, entry) {
    const token = await this.tokenProvider();
    const url =
      `${this.documentUrl(projectId, intervalStart)}` +
      "?updateMask.fieldPaths=threshold" +
      "&updateMask.fieldPaths=costAmount" +
      "&updateMask.fieldPaths=timestampMs" +
      "&updateMask.fieldPaths=updatedAtIso";
    const body = JSON.stringify({
      fields: {
        threshold: { doubleValue: Number(entry.threshold) },
        costAmount: { doubleValue: Number(entry.costAmount) },
        timestampMs: { integerValue: String(Math.round(Number(entry.timestampMs))) },
        updatedAtIso: { stringValue: new Date(Number(entry.timestampMs)).toISOString() }
      }
    });
    const res = await this.fetchImpl(url, {
      method: "PATCH",
      headers: {
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
        Accept: "application/json"
      },
      body
    });
    if (!res.ok) {
      throw new Error(`Firestore PATCH velocity alert failed (HTTP ${res.status}).`);
    }
  }
}

function readNumericField(field) {
  if (!field || typeof field !== "object") return Number.NaN;
  if (field.doubleValue !== undefined) return Number(field.doubleValue);
  if (field.integerValue !== undefined) return Number(field.integerValue);
  return Number.NaN;
}
