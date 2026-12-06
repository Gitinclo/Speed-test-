import crypto from "node:crypto";
import { assertSafePublicHttpsUrl, constantTimeEqualHex, hmacSha256Hex, redactText, sha256Hex } from "./security.mjs";

export const REPLAY_WINDOW_MS = 5 * 60 * 1000;
export const GENESIS_AUDIT_HASH = "0".repeat(64);
const VAULT_HKDF_INFO = "pulsenet-integration-vault-v1";

export const ALLOWED_INTEGRATION_SCOPES = new Set([
  "telemetry:read",
  "telemetry:write",
  "webhooks:manage",
  "audit:read",
  "usage:read"
]);

export const ALLOWED_WEBHOOK_EVENTS = new Set([
  "speedtest.completed",
  "sla.breach.detected",
  "diagnostics.completed",
  "quota.threshold.reached"
]);

export const INTEGRATION_TIER_POLICIES = Object.freeze({
  STARTER: Object.freeze({
    tier: "STARTER",
    maxWebhooks: 1,
    maxApiKeys: 1,
    maxKeyTtlHours: 24,
    monthlyEventAllowance: 250,
    rateLimitPerMinute: 30,
    overagePer100EventsMinor: 0,
    allowOverageBilling: false,
    supportsCmekAndResidency: false,
    allowedScopes: new Set(["telemetry:read", "usage:read"])
  }),
  PRO: Object.freeze({
    tier: "PRO",
    maxWebhooks: 10,
    maxApiKeys: 5,
    maxKeyTtlHours: 24 * 30,
    monthlyEventAllowance: 10_000,
    rateLimitPerMinute: 180,
    overagePer100EventsMinor: 15,
    allowOverageBilling: true,
    supportsCmekAndResidency: false,
    allowedScopes: new Set(["telemetry:read", "telemetry:write", "webhooks:manage", "audit:read", "usage:read"])
  }),
  ENTERPRISE: Object.freeze({
    tier: "ENTERPRISE",
    maxWebhooks: 50,
    maxApiKeys: 25,
    maxKeyTtlHours: 24 * 90,
    monthlyEventAllowance: 100_000,
    rateLimitPerMinute: 1_200,
    overagePer100EventsMinor: 10,
    allowOverageBilling: true,
    supportsCmekAndResidency: true,
    allowedScopes: new Set(["telemetry:read", "telemetry:write", "webhooks:manage", "audit:read", "usage:read"])
  })
});

export function resolveIntegrationTier(rawTier) {
  const upper = String(rawTier ?? "STARTER").trim().toUpperCase();
  if (upper.includes("LIFETIME")) return INTEGRATION_TIER_POLICIES.STARTER;
  if (upper === "ENTERPRISE" || upper === "ENTERPRISE_MONTHLY") return INTEGRATION_TIER_POLICIES.ENTERPRISE;
  if (upper === "PRO" || upper === "PRO_MONTHLY" || upper === "PRO_ANNUAL") return INTEGRATION_TIER_POLICIES.PRO;
  return INTEGRATION_TIER_POLICIES.STARTER;
}

export function currentUtcMonthKey(nowMs = Date.now()) {
  const d = new Date(nowMs);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, "0");
  return `${y}-${m}`;
}

export function signWebhookEnvelope({
  deliveryId,
  idempotencyKey,
  tenantId,
  eventType,
  payloadJson,
  signingSecret,
  timestampMillis = Date.now()
}) {
  const canonical = `${timestampMillis}.${idempotencyKey}.${tenantId}.${eventType}.${payloadJson}`;
  const signatureHex = hmacSha256Hex(canonical, signingSecret);
  return {
    deliveryId,
    idempotencyKey,
    tenantId,
    eventType,
    timestampMillis,
    payloadJson,
    signatureHeader: `t=${timestampMillis},v1=${signatureHex}`,
    signatureHex
  };
}

export function verifyWebhookEnvelope({
  signatureHeader,
  idempotencyKey,
  tenantId,
  eventType,
  payloadJson,
  signingSecret,
  seenIdempotencyKeys = new Set(),
  nowMs = Date.now(),
  maxSkewMs = REPLAY_WINDOW_MS
}) {
  const cleanIdem = String(idempotencyKey ?? "").trim();
  if (!cleanIdem) {
    return { valid: false, reason: "Missing webhook idempotency key." };
  }
  if (seenIdempotencyKeys.has(cleanIdem)) {
    return { valid: false, reason: "Replay detected: duplicate webhook idempotency key." };
  }
  const parts = {};
  for (const segment of String(signatureHeader ?? "").split(",")) {
    const idx = segment.indexOf("=");
    if (idx > 0) {
      parts[segment.slice(0, idx).trim()] = segment.slice(idx + 1).trim();
    }
  }
  const ts = Number(parts.t);
  const presentedSig = String(parts.v1 ?? "").toLowerCase();
  if (!Number.isFinite(ts) || ts <= 0) {
    return { valid: false, reason: "Malformed signature timestamp." };
  }
  if (!/^[a-f0-9]{64}$/.test(presentedSig)) {
    return { valid: false, reason: "Malformed HMAC-SHA256 signature digest." };
  }
  if (Math.abs(nowMs - ts) > maxSkewMs) {
    return { valid: false, reason: "Webhook timestamp outside 5-minute replay window." };
  }
  const canonical = `${ts}.${cleanIdem}.${tenantId}.${eventType}.${payloadJson}`;
  const expectedSig = hmacSha256Hex(canonical, signingSecret);
  if (!constantTimeEqualHex(presentedSig, expectedSig)) {
    return { valid: false, reason: "HMAC-SHA256 signature mismatch." };
  }
  return { valid: true, reason: "HMAC-SHA256 signature and replay window verified." };
}

function deriveTenantVaultKey(vaultMasterSecret, tenantId) {
  const ikm = Buffer.isBuffer(vaultMasterSecret)
    ? vaultMasterSecret
    : Buffer.from(String(vaultMasterSecret), "utf8");
  const salt = Buffer.from(String(tenantId), "utf8");
  const info = Buffer.from(VAULT_HKDF_INFO, "utf8");
  return Buffer.from(crypto.hkdfSync("sha256", ikm, salt, info, 32));
}

function encryptVaultSecret(vaultMasterSecret, tenantId, resourceId, plaintext) {
  const key = deriveTenantVaultKey(vaultMasterSecret, tenantId);
  const iv = crypto.randomBytes(12);
  const aad = Buffer.from(`vault|${tenantId}|${resourceId}`, "utf8");
  const cipher = crypto.createCipheriv("aes-256-gcm", key, iv, { authTagLength: 16 });
  cipher.setAAD(aad);
  const ct = Buffer.concat([cipher.update(Buffer.from(String(plaintext), "utf8")), cipher.final()]);
  const tag = cipher.getAuthTag();
  return {
    version: "aes-256-gcm-hkdf-v1",
    ivBase64: iv.toString("base64"),
    ciphertextBase64: ct.toString("base64"),
    authTagBase64: tag.toString("base64")
  };
}

function decryptVaultSecret(vaultMasterSecret, tenantId, resourceId, envelope) {
  const key = deriveTenantVaultKey(vaultMasterSecret, tenantId);
  const iv = Buffer.from(envelope.ivBase64, "base64");
  const ct = Buffer.from(envelope.ciphertextBase64, "base64");
  const tag = Buffer.from(envelope.authTagBase64, "base64");
  const aad = Buffer.from(`vault|${tenantId}|${resourceId}`, "utf8");
  const decipher = crypto.createDecipheriv("aes-256-gcm", key, iv, { authTagLength: 16 });
  decipher.setAAD(aad);
  decipher.setAuthTag(tag);
  const pt = Buffer.concat([decipher.update(ct), decipher.final()]);
  return pt.toString("utf8");
}

function computeAuditHash(prevHash, entry) {
  const canonical = [
    prevHash,
    entry.tenantId,
    entry.action,
    entry.actor,
    entry.resourceId,
    entry.verdict,
    entry.redactedDetail,
    String(entry.timestampMillis)
  ].join("|");
  return sha256Hex(canonical);
}

/**
 * Tenant-isolated Integrations & Monetization Engine for PulseNet's Cloud Control Plane.
 * Enforces zero plaintext API keys, AES-256-GCM encrypted webhook secrets, tier-gated quotas,
 * monthly usage metering, replay-protected webhooks, and hash-chained compliance audit logs.
 */
export class TenantIntegrationsEngine {
  constructor({ vaultMasterSecret, nowProvider = () => Date.now() } = {}) {
    this.vaultMasterSecret = vaultMasterSecret || crypto.randomBytes(32).toString("hex");
    this.nowProvider = nowProvider;
    this.keysByHash = new Map(); // sha256 -> ScopedKeyRecord
    this.keysById = new Map();   // keyId -> ScopedKeyRecord
    this.webhooksById = new Map(); // webhookId -> WebhookRecord (encrypted secret envelope)
    this.usageByTenant = new Map(); // tenantId -> { monthKey, webhookDeliveries, apiCalls, syncedRecords, overageOptInEnabled }
    this.tierByTenant = new Map(); // tenantId -> STARTER | PRO | ENTERPRISE
    this.auditByTenant = new Map(); // tenantId -> Array<AuditEntry>
    this.seenWebhookIdempotencyKeys = new Set();
  }

  setTenantTier(tenantId, rawTier) {
    const policy = resolveIntegrationTier(rawTier);
    this.tierByTenant.set(tenantId, policy.tier);
    return policy;
  }

  getTenantPolicy(tenantId) {
    const stored = this.tierByTenant.get(tenantId) ?? "STARTER";
    return resolveIntegrationTier(stored);
  }

  getUsageSnapshot(tenantId, nowMs = this.nowProvider()) {
    const policy = this.getTenantPolicy(tenantId);
    const monthKey = currentUtcMonthKey(nowMs);
    let state = this.usageByTenant.get(tenantId);
    if (!state || state.monthKey !== monthKey) {
      state = {
        monthKey,
        webhookDeliveries: 0,
        apiCalls: 0,
        syncedRecords: 0,
        overageOptInEnabled: state?.overageOptInEnabled ?? false
      };
      this.usageByTenant.set(tenantId, state);
    }
    const totalMeteredEvents = state.webhookDeliveries + state.apiCalls + state.syncedRecords;
    const allowance = policy.monthlyEventAllowance;
    const percentUsed = allowance > 0 ? Math.floor((totalMeteredEvents * 100) / allowance) : 100;
    const overageEvents = Math.max(0, totalMeteredEvents - allowance);
    const overageBlocks = overageEvents > 0 ? Math.ceil(overageEvents / 100) : 0;
    const estimatedOverageMinor = policy.allowOverageBilling ? overageBlocks * policy.overagePer100EventsMinor : 0;

    return {
      tenantId,
      monthKey,
      planTier: policy.tier,
      webhookDeliveries: state.webhookDeliveries,
      apiCalls: state.apiCalls,
      syncedRecords: state.syncedRecords,
      totalMeteredEvents,
      monthlyEventAllowance: allowance,
      percentUsed,
      softWarningReached: percentUsed >= 80 && totalMeteredEvents < allowance,
      quotaExceeded: totalMeteredEvents >= allowance,
      overageOptInEnabled: Boolean(state.overageOptInEnabled && policy.allowOverageBilling),
      overageEvents,
      estimatedOverageMinor,
      currencyCode: "USD"
    };
  }

  consumeMeteredEvent(tenantId, { webhooks = 0, apiCalls = 0, syncedRecords = 0 } = {}, nowMs = this.nowProvider()) {
    const policy = this.getTenantPolicy(tenantId);
    const snapshot = this.getUsageSnapshot(tenantId, nowMs);
    const delta = webhooks + apiCalls + syncedRecords;
    const nextTotal = snapshot.totalMeteredEvents + delta;
    if (nextTotal > policy.monthlyEventAllowance && !(policy.allowOverageBilling && snapshot.overageOptInEnabled)) {
      this.appendAudit(tenantId, {
        action: "METERED_QUOTA_BLOCKED",
        actor: tenantId,
        resourceId: snapshot.monthKey,
        verdict: "QUOTA_BLOCKED",
        detail: `Monthly quota reached (${snapshot.totalMeteredEvents}/${policy.monthlyEventAllowance}) on ${policy.tier}`,
        timestampMillis: nowMs
      });
      return {
        ok: false,
        status: 429,
        error: `Monthly metered quota exhausted (${snapshot.totalMeteredEvents}/${policy.monthlyEventAllowance}). Upgrade tier or enable overage.`
      };
    }
    const state = this.usageByTenant.get(tenantId);
    state.webhookDeliveries += webhooks;
    state.apiCalls += apiCalls;
    state.syncedRecords += syncedRecords;
    return { ok: true, usage: this.getUsageSnapshot(tenantId, nowMs) };
  }

  issueScopedKey(tenantId, { label, scopes, ttlHours = 24, planTier } = {}) {
    const nowMs = this.nowProvider();
    if (planTier) this.setTenantTier(tenantId, planTier);
    const policy = this.getTenantPolicy(tenantId);

    const cleanLabel = String(label ?? "").trim().slice(0, 48);
    if (!cleanLabel) {
      return { ok: false, status: 400, error: "Key label is required." };
    }
    const requestedScopes = Array.isArray(scopes) ? scopes.map((s) => String(s).trim()) : [];
    if (requestedScopes.length === 0) {
      return { ok: false, status: 400, error: "At least one scope is required." };
    }
    for (const s of requestedScopes) {
      if (!ALLOWED_INTEGRATION_SCOPES.has(s) || !policy.allowedScopes.has(s)) {
        this.appendAudit(tenantId, {
          action: "API_KEY_SCOPE_DENIED",
          actor: tenantId,
          resourceId: cleanLabel,
          verdict: "SCOPE_DENIED",
          detail: `Scope '${s}' not permitted on ${policy.tier}`,
          timestampMillis: nowMs
        });
        return { ok: false, status: 403, error: `Scope '${s}' is not allowed on tier ${policy.tier}.` };
      }
    }

    const activeCount = this.listKeys(tenantId, nowMs).filter((k) => k.active).length;
    if (activeCount >= policy.maxApiKeys) {
      this.appendAudit(tenantId, {
        action: "API_KEY_QUOTA_BLOCKED",
        actor: tenantId,
        resourceId: cleanLabel,
        verdict: "QUOTA_BLOCKED",
        detail: `Active API key limit reached (${activeCount}/${policy.maxApiKeys})`,
        timestampMillis: nowMs
      });
      return {
        ok: false,
        status: 403,
        error: `Tier ${policy.tier} allows at most ${policy.maxApiKeys} active scoped API key(s).`
      };
    }

    const boundedTtl = Math.max(1, Math.min(policy.maxKeyTtlHours, Math.round(Number(ttlHours) || 24)));
    const plainSecretKey = `pn_live_${crypto.randomBytes(24).toString("hex")}`;
    const keyPrefix = plainSecretKey.slice(0, 16);
    const keyHashSha256 = sha256Hex(plainSecretKey);
    const keyId = `key_${crypto.randomBytes(4).toString("hex")}`;

    const record = {
      keyId,
      tenantId,
      label: cleanLabel,
      keyPrefix,
      keyHashSha256,
      scopes: Array.from(new Set(requestedScopes)),
      createdAtMillis: nowMs,
      expiresAtMillis: nowMs + boundedTtl * 60 * 60 * 1000,
      lastUsedAtMillis: null,
      revokedAtMillis: null
    };
    this.keysByHash.set(keyHashSha256, record);
    this.keysById.set(keyId, record);

    this.appendAudit(tenantId, {
      action: "API_KEY_ISSUED",
      actor: tenantId,
      resourceId: keyPrefix,
      verdict: "ALLOWED",
      detail: `Issued scoped key '${cleanLabel}' (${record.scopes.join(",")}) TTL=${boundedTtl}h`,
      timestampMillis: nowMs
    });

    return {
      ok: true,
      status: 201,
      data: {
        key: this.#publicKeyView(record, nowMs),
        plainSecretKey
      }
    };
  }

  listKeys(tenantId, nowMs = this.nowProvider()) {
    const results = [];
    for (const rec of this.keysById.values()) {
      if (rec.tenantId === tenantId) {
        results.push(this.#publicKeyView(rec, nowMs));
      }
    }
    return results;
  }

  revokeKey(tenantId, keyId) {
    const nowMs = this.nowProvider();
    const rec = this.keysById.get(keyId);
    if (!rec) {
      return { ok: false, status: 404, error: "Scoped API key not found." };
    }
    if (rec.tenantId !== tenantId) {
      this.appendAudit(tenantId, {
        action: "API_KEY_CROSS_TENANT_BLOCKED",
        actor: tenantId,
        resourceId: keyId,
        verdict: "TENANT_DENIED",
        detail: "Blocked cross-tenant API key revocation",
        timestampMillis: nowMs
      });
      return { ok: false, status: 403, error: "Tenant isolation denied access to this API key." };
    }
    rec.revokedAtMillis = nowMs;
    this.appendAudit(tenantId, {
      action: "API_KEY_REVOKED",
      actor: tenantId,
      resourceId: rec.keyPrefix,
      verdict: "KEY_REVOKED",
      detail: `Revoked scoped key '${rec.label}'`,
      timestampMillis: nowMs
    });
    return { ok: true, status: 200, data: this.#publicKeyView(rec, nowMs) };
  }

  authorizeBearerKey(rawBearerToken, requiredScope) {
    const nowMs = this.nowProvider();
    const presented = String(rawBearerToken ?? "").trim();
    if (!presented.startsWith("pn_live_")) {
      return { ok: false, status: 401, error: "Invalid scoped API key format." };
    }
    const presentedHash = sha256Hex(presented);
    const rec = this.keysByHash.get(presentedHash);
    if (!rec || !constantTimeEqualHex(rec.keyHashSha256, presentedHash)) {
      return { ok: false, status: 401, error: "Unrecognized scoped API key." };
    }
    if (rec.revokedAtMillis !== null) {
      return { ok: false, status: 401, error: "Scoped API key has been revoked." };
    }
    if (nowMs >= rec.expiresAtMillis) {
      return { ok: false, status: 401, error: "Short-lived scoped API key has expired." };
    }
    if (requiredScope && !rec.scopes.includes(requiredScope)) {
      this.appendAudit(rec.tenantId, {
        action: "API_KEY_SCOPE_DENIED",
        actor: rec.keyPrefix,
        resourceId: requiredScope,
        verdict: "SCOPE_DENIED",
        detail: `Missing required scope '${requiredScope}'`,
        timestampMillis: nowMs
      });
      return { ok: false, status: 403, error: `Scoped API key lacks required scope '${requiredScope}'.` };
    }
    rec.lastUsedAtMillis = nowMs;
    return { ok: true, tenantId: rec.tenantId, keyId: rec.keyId, keyPrefix: rec.keyPrefix, scopes: rec.scopes };
  }

  createWebhook(tenantId, { name, targetUrl, events, redactPii = true, planTier } = {}) {
    const nowMs = this.nowProvider();
    if (planTier) this.setTenantTier(tenantId, planTier);
    const policy = this.getTenantPolicy(tenantId);

    const cleanName = String(name ?? "").trim().slice(0, 48);
    if (!cleanName) {
      return { ok: false, status: 400, error: "Webhook name is required." };
    }
    const urlCheck = assertSafePublicHttpsUrl(String(targetUrl ?? ""));
    if (!urlCheck.ok) {
      return { ok: false, status: 400, error: urlCheck.reason ?? "Invalid webhook HTTPS URL." };
    }
    const validatedUrl = urlCheck.normalizedUrl;

    const normalizedEvents = (Array.isArray(events) && events.length > 0 ? events : ["speedtest.completed"])
      .map((e) => String(e).trim())
      .filter((e) => ALLOWED_WEBHOOK_EVENTS.has(e));
    if (normalizedEvents.length === 0) {
      return { ok: false, status: 400, error: "Provide at least one valid webhook event type." };
    }

    const tenantWebhooks = this.listWebhooks(tenantId);
    if (tenantWebhooks.length >= policy.maxWebhooks) {
      this.appendAudit(tenantId, {
        action: "WEBHOOK_QUOTA_BLOCKED",
        actor: tenantId,
        resourceId: cleanName,
        verdict: "QUOTA_BLOCKED",
        detail: `Webhook limit reached (${tenantWebhooks.length}/${policy.maxWebhooks}) on ${policy.tier}`,
        timestampMillis: nowMs
      });
      return {
        ok: false,
        status: 403,
        error: `Tier ${policy.tier} allows at most ${policy.maxWebhooks} webhook(s).`
      };
    }

    const webhookId = `wh_${crypto.randomBytes(4).toString("hex")}`;
    const plainSigningSecret = `whsec_${crypto.randomBytes(24).toString("hex")}`;
    const encryptedSecretEnvelope = encryptVaultSecret(this.vaultMasterSecret, tenantId, webhookId, plainSigningSecret);
    const secretFingerprint = sha256Hex(plainSigningSecret).slice(0, 10);

    const record = {
      webhookId,
      tenantId,
      name: cleanName,
      targetUrl: validatedUrl,
      events: Array.from(new Set(normalizedEvents)),
      encryptedSecretEnvelope,
      secretFingerprint,
      redactPii: Boolean(redactPii),
      enabled: true,
      createdAtMillis: nowMs,
      lastDeliveryStatus: "Not tested yet",
      lastDeliveryAtMillis: null
    };
    this.webhooksById.set(webhookId, record);

    this.appendAudit(tenantId, {
      action: "WEBHOOK_CREATED",
      actor: tenantId,
      resourceId: webhookId,
      verdict: "ALLOWED",
      detail: `Created encrypted webhook '${cleanName}' (${record.events.join(",")})`,
      timestampMillis: nowMs
    });

    return {
      ok: true,
      status: 201,
      data: {
        webhook: this.#publicWebhookView(record),
        plainSigningSecret
      }
    };
  }

  listWebhooks(tenantId) {
    const out = [];
    for (const rec of this.webhooksById.values()) {
      if (rec.tenantId === tenantId) {
        out.push(this.#publicWebhookView(rec));
      }
    }
    return out;
  }

  deleteWebhook(tenantId, webhookId) {
    const nowMs = this.nowProvider();
    const rec = this.webhooksById.get(webhookId);
    if (!rec) {
      return { ok: false, status: 404, error: "Webhook not found." };
    }
    if (rec.tenantId !== tenantId) {
      this.appendAudit(tenantId, {
        action: "WEBHOOK_CROSS_TENANT_BLOCKED",
        actor: tenantId,
        resourceId: webhookId,
        verdict: "TENANT_DENIED",
        detail: "Blocked cross-tenant webhook deletion",
        timestampMillis: nowMs
      });
      return { ok: false, status: 403, error: "Tenant isolation denied access to this webhook." };
    }
    this.webhooksById.delete(webhookId);
    this.appendAudit(tenantId, {
      action: "WEBHOOK_DELETED",
      actor: tenantId,
      resourceId: webhookId,
      verdict: "KEY_REVOKED",
      detail: `Deleted webhook '${rec.name}' and purged encrypted secret`,
      timestampMillis: nowMs
    });
    return { ok: true, status: 200, data: { deleted: true, webhookId } };
  }

  testSignWebhook(tenantId, webhookId) {
    const nowMs = this.nowProvider();
    const rec = this.webhooksById.get(webhookId);
    if (!rec) {
      return { ok: false, status: 404, error: "Webhook not found." };
    }
    if (rec.tenantId !== tenantId) {
      this.appendAudit(tenantId, {
        action: "WEBHOOK_CROSS_TENANT_BLOCKED",
        actor: tenantId,
        resourceId: webhookId,
        verdict: "TENANT_DENIED",
        detail: "Blocked cross-tenant webhook trigger",
        timestampMillis: nowMs
      });
      return { ok: false, status: 403, error: "Tenant isolation denied access to this webhook." };
    }

    const meter = this.consumeMeteredEvent(tenantId, { webhooks: 1 }, nowMs);
    if (!meter.ok) return meter;

    const secret = decryptVaultSecret(this.vaultMasterSecret, tenantId, webhookId, rec.encryptedSecretEnvelope);
    const eventType = rec.events[0] ?? "speedtest.completed";
    const deliveryId = `dlv_${crypto.randomBytes(5).toString("hex")}`;
    const idempotencyKey = `idem_${crypto.randomBytes(6).toString("hex")}`;
    const payloadJson = JSON.stringify({
      event: eventType,
      tenantId,
      deliveryId,
      timestampMillis: nowMs,
      downloadMbps: 312.4,
      uploadMbps: 148.9,
      pingMs: 11.2,
      piiRedacted: rec.redactPii
    });

    const envelope = signWebhookEnvelope({
      deliveryId,
      idempotencyKey,
      tenantId,
      eventType,
      payloadJson,
      signingSecret: secret,
      timestampMillis: nowMs
    });

    rec.lastDeliveryStatus = "HMAC-SHA256 Signed";
    rec.lastDeliveryAtMillis = nowMs;

    this.appendAudit(tenantId, {
      action: "WEBHOOK_SIGNED_DELIVERY",
      actor: tenantId,
      resourceId: webhookId,
      verdict: "SIGNATURE_VERIFIED",
      detail: `Signed ${eventType} delivery ${deliveryId} sig=${envelope.signatureHex.slice(0, 12)}`,
      timestampMillis: nowMs
    });

    return {
      ok: true,
      status: 200,
      data: {
        webhookId,
        envelope,
        usage: meter.usage
      }
    };
  }

  verifySignedWebhookForTenant(tenantId, { webhookId, signatureHeader, idempotencyKey, eventType, payloadJson }) {
    const nowMs = this.nowProvider();
    const rec = this.webhooksById.get(webhookId);
    if (!rec || rec.tenantId !== tenantId) {
      return { ok: false, status: 404, error: "Webhook not found for tenant." };
    }
    const secret = decryptVaultSecret(this.vaultMasterSecret, tenantId, webhookId, rec.encryptedSecretEnvelope);
    const result = verifyWebhookEnvelope({
      signatureHeader,
      idempotencyKey,
      tenantId,
      eventType,
      payloadJson,
      signingSecret: secret,
      seenIdempotencyKeys: this.seenWebhookIdempotencyKeys,
      nowMs
    });
    if (result.valid) {
      this.seenWebhookIdempotencyKeys.add(String(idempotencyKey));
    } else {
      this.appendAudit(tenantId, {
        action: "WEBHOOK_VERIFICATION_REJECTED",
        actor: tenantId,
        resourceId: webhookId,
        verdict: "SIGNATURE_REJECTED",
        detail: result.reason,
        timestampMillis: nowMs
      });
    }
    return {
      ok: result.valid,
      status: result.valid ? 200 : 400,
      data: result
    };
  }

  appendAudit(tenantId, { action, actor, resourceId, verdict, detail, timestampMillis = this.nowProvider() }) {
    let entries = this.auditByTenant.get(tenantId);
    if (!entries) {
      entries = [];
      this.auditByTenant.set(tenantId, entries);
    }
    const prevEntryHash = entries.length > 0 ? entries[entries.length - 1].entryHash : GENESIS_AUDIT_HASH;
    const redactedDetail = redactText(String(detail ?? "")).slice(0, 240);
    const base = {
      id: entries.length + 1,
      tenantId,
      action: String(action),
      actor: String(actor),
      resourceId: String(resourceId),
      verdict: String(verdict),
      redactedDetail,
      timestampMillis,
      prevEntryHash
    };
    const entryHash = computeAuditHash(prevEntryHash, base);
    const full = { ...base, entryHash };
    entries.push(full);
    return full;
  }

  getAuditTrail(tenantId) {
    const entries = this.auditByTenant.get(tenantId) ?? [];
    let expectedPrev = GENESIS_AUDIT_HASH;
    let chainVerified = true;
    for (const entry of entries) {
      if (entry.prevEntryHash !== expectedPrev || computeAuditHash(entry.prevEntryHash, entry) !== entry.entryHash) {
        chainVerified = false;
        break;
      }
      expectedPrev = entry.entryHash;
    }
    return {
      tenantId,
      chainVerified,
      count: entries.length,
      entries: [...entries].reverse()
    };
  }

  #publicKeyView(rec, nowMs) {
    const revoked = rec.revokedAtMillis !== null;
    const expired = nowMs >= rec.expiresAtMillis;
    return {
      keyId: rec.keyId,
      tenantId: rec.tenantId,
      label: rec.label,
      keyPrefix: rec.keyPrefix,
      keyHashPreview: rec.keyHashSha256.slice(0, 12),
      scopes: rec.scopes,
      createdAtMillis: rec.createdAtMillis,
      expiresAtMillis: rec.expiresAtMillis,
      lastUsedAtMillis: rec.lastUsedAtMillis,
      revokedAtMillis: rec.revokedAtMillis,
      active: !revoked && !expired
    };
  }

  #publicWebhookView(rec) {
    return {
      webhookId: rec.webhookId,
      tenantId: rec.tenantId,
      name: rec.name,
      targetUrl: rec.targetUrl,
      events: rec.events,
      secretFingerprint: rec.secretFingerprint,
      vaultAlgorithm: rec.encryptedSecretEnvelope.version,
      redactPii: rec.redactPii,
      enabled: rec.enabled,
      createdAtMillis: rec.createdAtMillis,
      lastDeliveryStatus: rec.lastDeliveryStatus,
      lastDeliveryAtMillis: rec.lastDeliveryAtMillis
    };
  }
}
