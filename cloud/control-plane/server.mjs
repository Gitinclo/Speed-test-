import crypto from "node:crypto";
import http from "node:http";
import https from "node:https";
import { pathToFileURL } from "node:url";
import {
  ENVELOPE_VERSION,
  PREFERRED_HYBRID_PQC_GROUPS,
  buildCryptoPostureReport,
  decryptTelemetryEnvelope,
  encryptTelemetryEnvelope
} from "./lib/envelopeCrypto.mjs";
import {
  evaluateCalibratedRubric,
  evaluateWithGeminiDecisionsApi
} from "./lib/decisionEngine.mjs";
import { FirestoreRestControlPlaneStore } from "./lib/firestoreStore.mjs";
import { TenantIntegrationsEngine } from "./lib/integrationsEngine.mjs";
import { createStructuredLogger } from "./lib/logger.mjs";
import { GoogleOidcVerifier } from "./lib/oidc.mjs";
import { PostgresControlPlaneStore } from "./lib/postgresStore.mjs";
import {
  SlidingWindowRateLimiter,
  constantTimeEqualHex,
  hmacSha256Hex,
  isValidDeviceKeyId,
  parseDeviceKeyBase64,
  sha256Hex,
  verifySignedDeviceRequest
} from "./lib/security.mjs";
import {
  BoundedResponseCache,
  buildEdgeDiagnosticsProfile,
  clientAcceptsGzip,
  computeEtag,
  etagMatches
} from "./lib/responseCache.mjs";
import { ALLOWED_SUBSCRIPTION_IDS, ControlPlaneStore } from "./lib/store.mjs";

const MAX_BATCH_RECORDS = 50;
const DEFAULT_ALLOWED_PACKAGE_NAME = "com.aistudio.pulsenet.kxwrmq";
const STATIC_NOT_FOUND_BODY = Buffer.from(JSON.stringify({ error: "Not found" }), "utf8");
const STATIC_INTERNAL_ERROR_BODY = Buffer.from(
  JSON.stringify({ error: "Internal control-plane error." }),
  "utf8"
);

export function createControlPlaneStore({
  projectId = process.env.GCP_PROJECT_ID ?? "",
  firestoreCollectionPrefix = process.env.FIRESTORE_COLLECTION_PREFIX ?? "",
  firestoreDatabaseId = process.env.FIRESTORE_DATABASE_ID ?? "(default)",
  postgresQuery = null,
  initialDeviceKeys = null,
  tokenProvider,
  fetchImpl,
  nowProvider
} = {}) {
  if (typeof postgresQuery === "function") {
    return new PostgresControlPlaneStore({ query: postgresQuery, nowProvider });
  }
  const cleanProject = String(projectId ?? "").trim();
  const cleanPrefix = String(firestoreCollectionPrefix ?? "").trim();
  if (cleanProject && cleanPrefix) {
    return new FirestoreRestControlPlaneStore({
      projectId: cleanProject,
      collectionPrefix: cleanPrefix,
      databaseId: firestoreDatabaseId,
      tokenProvider,
      fetchImpl
    });
  }
  return new ControlPlaneStore({ initialDeviceKeys });
}

export function validateStartupSecrets({
  strictStartupConfig,
  billingSigningSecret,
  deviceProvisionToken,
  oidcAudience,
  rtdnWebhookToken
}) {
  if (!strictStartupConfig) {
    return;
  }
  const missing = [];
  if (!billingSigningSecret || billingSigningSecret.trim().length < 32) {
    missing.push("PULSENET_BILLING_SIGNING_SECRET (>= 32 chars from Secret Manager)");
  }
  if (!deviceProvisionToken || deviceProvisionToken.trim().length < 16) {
    missing.push("PULSENET_DEVICE_PROVISION_TOKEN (>= 16 chars from Secret Manager)");
  }
  if (!oidcAudience && !rtdnWebhookToken) {
    missing.push("PLAY_RTDN_OIDC_AUDIENCE (preferred) or PLAY_RTDN_WEBHOOK_TOKEN");
  }
  if (missing.length > 0) {
    throw new Error(
      `Fail-closed startup aborted: missing required production secrets/config: ${missing.join("; ")}`
    );
  }
}

export function createControlPlaneServer(options = {}) {
  const region = options.region ?? process.env.GCP_REGION ?? "asia-south1";
  const maxBodyBytes = Number(options.maxBodyBytes ?? process.env.PULSENET_MAX_BODY_BYTES ?? 65_536);
  const maxWindowRequests = Number(options.maxWindowRequests ?? process.env.PULSENET_MAX_WINDOW_REQUESTS ?? 120);
  const windowSeconds = Number(options.windowSeconds ?? process.env.PULSENET_WINDOW_SECONDS ?? 86_400);
  const replayWindowMs = Number(options.replayWindowMs ?? process.env.PULSENET_REPLAY_WINDOW_MS ?? 300_000);
  const strictStartupConfig =
    options.strictStartupConfig !== undefined
      ? Boolean(options.strictStartupConfig)
      : (process.env.NODE_ENV ?? "").toLowerCase() === "production";

  const configuredBillingSecret =
    options.billingSigningSecret ?? process.env.PULSENET_BILLING_SIGNING_SECRET ?? "";
  const rtdnWebhookToken = options.rtdnWebhookToken ?? process.env.PLAY_RTDN_WEBHOOK_TOKEN ?? "";
  const deviceProvisionToken =
    options.deviceProvisionToken ?? process.env.PULSENET_DEVICE_PROVISION_TOKEN ?? "";
  const oidcAudience = options.oidcAudience ?? process.env.PLAY_RTDN_OIDC_AUDIENCE ?? "";
  const oidcEmail = options.oidcEmail ?? process.env.PLAY_RTDN_OIDC_EMAIL ?? "";
  const allowedPackageName =
    options.allowedPackageName ??
    process.env.PULSENET_ALLOWED_PACKAGE_NAME ??
    DEFAULT_ALLOWED_PACKAGE_NAME;
  const allowedSubscriptionIds = options.allowedSubscriptionIds ?? ALLOWED_SUBSCRIPTION_IDS;

  validateStartupSecrets({
    strictStartupConfig,
    billingSigningSecret: configuredBillingSecret,
    deviceProvisionToken,
    oidcAudience,
    rtdnWebhookToken
  });

  // In non-production local/test runs only, generate a deterministic-length dev secret if unset.
  const billingSigningSecret =
    configuredBillingSecret || crypto.randomBytes(32).toString("hex");

  const requireRegisteredDeviceKeys =
    options.requireRegisteredDeviceKeys !== undefined
      ? Boolean(options.requireRegisteredDeviceKeys)
      : (process.env.PULSENET_REQUIRE_REGISTERED_KEYS ?? "true").toLowerCase() !== "false";

  const requirePayloadEncryption =
    options.requirePayloadEncryption !== undefined
      ? Boolean(options.requirePayloadEncryption)
      : (process.env.PULSENET_REQUIRE_PAYLOAD_ENCRYPTION ?? "false").toLowerCase() === "true";

  const tlsCertPem = options.tlsCertPem ?? process.env.PULSENET_TLS_CERT_PEM ?? "";
  const tlsKeyPem = options.tlsKeyPem ?? process.env.PULSENET_TLS_KEY_PEM ?? "";
  const tlsMinVersion = options.tlsMinVersion ?? process.env.PULSENET_TLS_MIN_VERSION ?? "TLSv1.3";
  const tlsEcdhCurves =
    options.tlsEcdhCurves ??
    process.env.PULSENET_TLS_ECDH_CURVES ??
    PREFERRED_HYBRID_PQC_GROUPS.join(":");
  const nativeTlsEnabled = Boolean(tlsCertPem && tlsKeyPem);

  const nowProvider = options.nowProvider ?? (() => Date.now());
  const logger =
    options.logger ??
    createStructuredLogger({
      service: "pulsenet-control-plane",
      silent: Boolean(options.silentLogs)
    });

  const geminiApiKey = options.geminiApiKey ?? process.env.GEMINI_API_KEY ?? "";
  const decisionsFetchImpl = options.decisionsFetchImpl ?? options.fetchImpl ?? globalThis.fetch;

  const store =
    options.store ??
    createControlPlaneStore({
      projectId: options.projectId,
      firestoreCollectionPrefix: options.firestoreCollectionPrefix,
      postgresQuery: options.postgresQuery ?? null,
      initialDeviceKeys: options.registeredDeviceKeys ?? null,
      tokenProvider: options.tokenProvider,
      fetchImpl: options.fetchImpl,
      nowProvider
    });

  const oidcVerifier =
    options.oidcVerifier ??
    new GoogleOidcVerifier({
      expectedAudience: oidcAudience,
      expectedEmail: oidcEmail,
      jwksProvider: options.jwksProvider ?? null,
      fetchImpl: options.fetchImpl ?? globalThis.fetch,
      nowProvider
    });

  const rateLimiter =
    options.rateLimiter ??
    new SlidingWindowRateLimiter({
      maxRequests: maxWindowRequests,
      windowMs: windowSeconds * 1000
    });

  const responseCache =
    options.responseCache ??
    new BoundedResponseCache({
      maxEntries: Number(options.cacheMaxEntries ?? process.env.PULSENET_CACHE_MAX_ENTRIES ?? 64),
      maxBytes: Number(options.cacheMaxBytes ?? process.env.PULSENET_CACHE_MAX_BYTES ?? 262_144)
    });

  const integrationsEngine =
    options.integrationsEngine ??
    new TenantIntegrationsEngine({
      vaultMasterSecret: options.integrationVaultSecret ?? billingSigningSecret,
      nowProvider
    });

  const storageBackend =
    store instanceof PostgresControlPlaneStore
      ? "postgresql"
      : store instanceof FirestoreRestControlPlaneStore
        ? "firestore-rest"
        : "in-memory";
  const rtdnAuthMode = oidcVerifier.isConfigured()
    ? "google-oidc-jwt"
    : rtdnWebhookToken
      ? "static-bearer"
      : "unconfigured";

  let activeConnections = 0;
  let peakConnections = 0;

  const getRuntimeFootprint = () => {
    const mem = process.memoryUsage();
    return {
      region,
      storageBackend,
      rtdnAuthMode,
      activeConnections,
      peakConnections,
      memory: {
        rssBytes: mem.rss,
        heapUsedBytes: mem.heapUsed,
        heapTotalBytes: mem.heapTotal,
        externalBytes: mem.external
      },
      httpTuning: {
        keepAliveTimeoutMs: server.keepAliveTimeout,
        headersTimeoutMs: server.headersTimeout,
        requestTimeoutMs: server.requestTimeout,
        maxRequestsPerSocket: server.maxRequestsPerSocket,
        maxConnections: server.maxConnections
      },
      rateLimiter: typeof rateLimiter.stats === "function" ? rateLimiter.stats() : null,
      responseCache: typeof responseCache.stats === "function" ? responseCache.stats() : null
    };
  };

  const getCryptoPosture = () =>
    buildCryptoPostureReport({
      region,
      requirePayloadEncryption,
      strictKeyRegistration: requireRegisteredDeviceKeys,
      nativeTlsEnabled,
      tlsMinVersion,
      tlsEcdhCurves
    });

  const getEdgeDiagnosticsProfile = () =>
    buildEdgeDiagnosticsProfile({
      region,
      storageBackend,
      nativeTlsEnabled,
      cacheTtlSeconds: 30
    });

  const requestHandler = async (req, res) => {
    const requestId = crypto.randomUUID();
    const reqUrl = new URL(req.url ?? "/", nativeTlsEnabled ? "https://localhost" : "http://localhost");
    const path = reqUrl.pathname;
    const method = (req.method ?? "GET").toUpperCase();

    try {
      if (method === "GET" && path === "/healthz") {
        return sendJson(res, 200, requestId, {
          status: "ok",
          service: "pulsenet-control-plane",
          region,
          storageBackend,
          rtdnAuthMode,
          strictKeyRegistration: requireRegisteredDeviceKeys,
          payloadEncryptionMode: requirePayloadEncryption ? "strict-required" : "hybrid-with-fallback",
          activeConnections,
          speedTestEdgeRouting: "Cloudflare Edge ($0 Origin Egress)"
        });
      }

      if (method === "GET" && path === "/v1/security/crypto-posture") {
        return sendCachedPublicJson(
          req,
          res,
          requestId,
          responseCache,
          "public:crypto-posture",
          nowProvider(),
          30_000,
          getCryptoPosture
        );
      }

      if ((method === "GET" || method === "HEAD") && path === "/v1/diagnostics/edge-profile") {
        return sendCachedPublicJson(
          req,
          res,
          requestId,
          responseCache,
          "public:edge-profile",
          nowProvider(),
          30_000,
          getEdgeDiagnosticsProfile,
          { headOnly: method === "HEAD" }
        );
      }

      if (method === "GET" && path === "/v1/runtime/footprint") {
        return sendJson(res, 200, requestId, getRuntimeFootprint());
      }

      if (method === "GET" && path === "/v1/quota/status") {
        const keyId = String(req.headers["x-pulsenet-key-id"] ?? "anonymous").trim();
        const remaining = rateLimiter.remaining(keyId, nowProvider());
        return sendJson(res, 200, requestId, {
          region: `${region} (Mumbai)`,
          remainingWindowRequests: remaining,
          maxWindowRequests,
          maxBatchRecords: MAX_BATCH_RECORDS,
          speedTestEdgeRouting: "Cloudflare Edge ($0 Origin Egress)"
        });
      }

      if (method === "POST" && path === "/v1/devices/register") {
        if (!deviceProvisionToken) {
          return sendJson(res, 503, requestId, {
            error: "Device provisioning token is not configured on the server."
          });
        }
        const authHeader = String(req.headers["authorization"] ?? "");
        const presentedToken = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
        if (!constantTimeEqualHex(sha256Hex(presentedToken), sha256Hex(deviceProvisionToken))) {
          logger.warn("device_register_unauthorized", { requestId, path });
          return sendJson(res, 401, requestId, { error: "Unauthorized device provisioning token." });
        }

        const bodyResult = await readBodyWithLimit(req, maxBodyBytes);
        if (!bodyResult.ok) {
          return sendJson(res, bodyResult.status, requestId, { error: bodyResult.reason });
        }

        let body;
        try {
          body = JSON.parse(bodyResult.body);
        } catch {
          return sendJson(res, 400, requestId, { error: "Invalid JSON request body." });
        }

        const keyId = String(body.keyId ?? "").trim();
        if (!isValidDeviceKeyId(keyId)) {
          return sendJson(res, 400, requestId, {
            error: "Malformed keyId (expected 8-64 alphanumeric/hyphen/underscore chars)."
          });
        }
        const keyBytes = parseDeviceKeyBase64(body.deviceKeyBase64);
        if (!keyBytes) {
          return sendJson(res, 400, requestId, {
            error: "Invalid deviceKeyBase64 (expected base64-encoded 32-byte key)."
          });
        }

        await store.saveDeviceKey(keyId, keyBytes);
        logger.info("device_registered", { requestId, keyId, storageBackend });
        return sendJson(res, 201, requestId, {
          registered: true,
          keyId,
          keyLengthBytes: keyBytes.length,
          region: `${region} (Mumbai)`
        });
      }

      if (method === "DELETE" && path === "/v1/devices/data") {
        const keyIdHeader = String(req.headers["x-pulsenet-key-id"] ?? "").trim();
        const quota = rateLimiter.consume(keyIdHeader || "unknown", nowProvider());
        if (!quota.allowed) {
          res.setHeader("Retry-After", String(quota.retryAfterSeconds));
          return sendJson(res, 429, requestId, {
            error: "Per-device control-plane rate limit exceeded.",
            retryAfterSeconds: quota.retryAfterSeconds
          });
        }

        const auth = await verifySignedDeviceRequest({
          headers: req.headers,
          method,
          path,
          rawBody: "",
          store,
          requireRegisteredDeviceKeys,
          replayWindowMs,
          nowMs: nowProvider()
        });
        if (!auth.ok) {
          logger.warn("device_data_delete_rejected", { requestId, status: auth.status, reason: auth.reason });
          return sendJson(res, auth.status, requestId, { error: auth.reason });
        }

        if (typeof store.deleteDeviceData !== "function") {
          return sendJson(res, 501, requestId, {
            error: "Configured storage backend does not support device data deletion."
          });
        }

        const receipt = await store.deleteDeviceData(auth.keyId);
        logger.info("device_data_deleted", {
          requestId,
          keyId: auth.keyId,
          deletedTelemetryCount: receipt.deletedTelemetryCount,
          deletedDecisionCount: receipt.deletedDecisionCount,
          deviceKeyRevoked: receipt.deviceKeyRevoked
        });
        return sendJson(res, 200, requestId, {
          deleted: true,
          keyId: auth.keyId,
          deletedTelemetryCount: receipt.deletedTelemetryCount,
          deletedDecisionCount: receipt.deletedDecisionCount,
          deviceKeyRevoked: receipt.deviceKeyRevoked,
          deletedAtIso: new Date(nowProvider()).toISOString(),
          region: `${region} (Mumbai)`
        });
      }

      if (method === "GET" && path === "/v1/sync/telemetry") {
        const keyIdHeader = String(req.headers["x-pulsenet-key-id"] ?? "").trim();
        const quota = rateLimiter.consume(keyIdHeader || "unknown", nowProvider());
        if (!quota.allowed) {
          res.setHeader("Retry-After", String(quota.retryAfterSeconds));
          return sendJson(res, 429, requestId, {
            error: "Per-device control-plane rate limit exceeded.",
            retryAfterSeconds: quota.retryAfterSeconds
          });
        }

        const auth = await verifySignedDeviceRequest({
          headers: req.headers,
          method,
          path,
          rawBody: "",
          store,
          requireRegisteredDeviceKeys,
          replayWindowMs,
          nowMs: nowProvider()
        });
        if (!auth.ok) {
          logger.warn("telemetry_read_rejected", { requestId, status: auth.status, reason: auth.reason });
          return sendJson(res, auth.status, requestId, { error: auth.reason });
        }

        const since = Math.max(0, Number(reqUrl.searchParams.get("since") ?? "0") || 0);
        const limit = Math.max(1, Math.min(200, Number(reqUrl.searchParams.get("limit") ?? "50") || 50));
        const records = await store.queryTelemetrySince(auth.keyId, since, limit);
        const acceptEncryption = String(req.headers["x-pulsenet-accept-encryption"] ?? "").trim();
        const deviceKeyBytes = await store.getDeviceKey(auth.keyId);
        if (acceptEncryption === ENVELOPE_VERSION && deviceKeyBytes) {
          const encryptedEnvelope = encryptTelemetryEnvelope({
            plaintextJson: JSON.stringify(records),
            masterDeviceKeyBytes: deviceKeyBytes,
            keyId: auth.keyId,
            timestampMs: auth.timestampMs,
            nonce: auth.nonce,
            method,
            path
          });
          return sendJson(res, 200, requestId, {
            region: `${region} (Mumbai)`,
            records: [],
            encryptedEnvelope,
            payloadEncrypted: true,
            remainingWindowQuota: quota.remaining
          });
        }
        // Private per-device ETag computed strictly from records (never shared across devices,
        // and never compressing encrypted AEAD envelopes to avoid compression side channels).
        const recordsEtag = computeEtag(Buffer.from(JSON.stringify(records), "utf8"));
        if (acceptEncryption !== ENVELOPE_VERSION && etagMatches(req.headers["if-none-match"], recordsEtag)) {
          responseCache.record304(Buffer.byteLength(JSON.stringify(records), "utf8"));
          res.writeHead(304, {
            ETag: recordsEtag,
            "Cache-Control": "private, no-cache",
            Vary: "X-PulseNet-Accept-Encryption",
            "Strict-Transport-Security": "max-age=63072000; includeSubDomains; preload",
            "X-Content-Type-Options": "nosniff",
            "X-Frame-Options": "DENY",
            "Referrer-Policy": "no-referrer",
            "X-PulseNet-Crypto-Policy": `tls1.3-hybrid-pqc; aead=${ENVELOPE_VERSION}`,
            "X-Request-Id": requestId
          });
          res.end();
          return;
        }
        return sendJson(res, 200, requestId, {
          region: `${region} (Mumbai)`,
          records,
          payloadEncrypted: false,
          remainingWindowQuota: quota.remaining
        }, {
          ETag: recordsEtag,
          "Cache-Control": "private, no-cache",
          Vary: "X-PulseNet-Accept-Encryption"
        });
      }

      if (method === "POST" && (path === "/v1/sync/telemetry" || path === "/v1/billing/verify")) {
        const bodyResult = await readBodyWithLimit(req, maxBodyBytes);
        if (!bodyResult.ok) {
          return sendJson(res, bodyResult.status, requestId, { error: bodyResult.reason });
        }
        const rawBody = bodyResult.body;

        const keyIdHeader = String(req.headers["x-pulsenet-key-id"] ?? "").trim();
        const quota = rateLimiter.consume(keyIdHeader || "unknown", nowProvider());
        if (!quota.allowed) {
          res.setHeader("Retry-After", String(quota.retryAfterSeconds));
          return sendJson(res, 429, requestId, {
            error: "Per-device control-plane rate limit exceeded.",
            retryAfterSeconds: quota.retryAfterSeconds
          });
        }

        const auth = await verifySignedDeviceRequest({
          headers: req.headers,
          method,
          path,
          rawBody,
          store,
          requireRegisteredDeviceKeys,
          replayWindowMs,
          nowMs: nowProvider()
        });
        if (!auth.ok) {
          logger.warn("signed_post_rejected", { requestId, path, status: auth.status, reason: auth.reason });
          return sendJson(res, auth.status, requestId, { error: auth.reason });
        }

        let body;
        try {
          body = JSON.parse(rawBody);
        } catch {
          return sendJson(res, 400, requestId, { error: "Invalid JSON request body." });
        }

        if (path === "/v1/sync/telemetry") {
          let recordsToIngest = body.records;
          let payloadEncrypted = false;

          if (body.encryptedEnvelope) {
            const deviceKeyBytes = await store.getDeviceKey(auth.keyId);
            if (!deviceKeyBytes) {
              return sendJson(res, 401, requestId, {
                error: "Device key must be registered on the control plane to decrypt AES-256-GCM envelopes."
              });
            }
            const decrypted = decryptTelemetryEnvelope({
              envelope: body.encryptedEnvelope,
              masterDeviceKeyBytes: deviceKeyBytes,
              keyId: auth.keyId,
              timestampMs: auth.timestampMs,
              nonce: auth.nonce,
              method,
              path
            });
            if (!decrypted.ok) {
              logger.warn("telemetry_envelope_decrypt_failed", {
                requestId,
                keyId: auth.keyId,
                reason: decrypted.reason
              });
              return sendJson(res, 400, requestId, { error: decrypted.reason });
            }
            try {
              recordsToIngest = JSON.parse(decrypted.plaintextJson);
            } catch {
              return sendJson(res, 400, requestId, {
                error: "Decrypted telemetry envelope did not contain valid JSON."
              });
            }
            payloadEncrypted = true;
          } else if (requirePayloadEncryption) {
            return sendJson(res, 400, requestId, {
              error: `Encrypted ${ENVELOPE_VERSION} telemetry envelope is required by server policy.`
            });
          }

          if (!Array.isArray(recordsToIngest)) {
            return sendJson(res, 400, requestId, { error: "Expected 'records' array." });
          }
          if (recordsToIngest.length > MAX_BATCH_RECORDS) {
            return sendJson(res, 400, requestId, {
              error: `Batch exceeds maximum of ${MAX_BATCH_RECORDS} records.`
            });
          }
          let result;
          try {
            result = await store.ingestTelemetryBatch(auth.keyId, recordsToIngest);
          } catch (err) {
            if (String(err?.message ?? "").includes("maximum serialized complexity")) {
              return sendJson(res, 400, requestId, { error: err.message });
            }
            throw err;
          }
          return sendJson(res, 200, requestId, {
            acceptedCount: result.acceptedCount,
            deduplicatedCount: result.deduplicatedCount,
            serverWatermarkMillis: result.serverWatermarkMillis,
            region: `${region} (Mumbai)`,
            remainingWindowQuota: quota.remaining,
            payloadEncrypted
          });
        }

        // POST /v1/billing/verify
        const purchaseTokenHash = String(body.purchaseTokenHash ?? "").trim();
        const presentedTier = String(body.currentTier ?? "").trim().toUpperCase();
        const authoritative = await store.getAuthoritativeEntitlement(purchaseTokenHash);
        const now = nowProvider();
        const eventId = authoritative?.lastMessageId ?? `verify_${crypto.randomBytes(6).toString("hex")}`;
        const legacyLifetimeReset = Boolean(authoritative?.legacyLifetimeReset);
        const authoritativeTier = legacyLifetimeReset ? "FREE" : (authoritative?.authoritativeTier ?? "FREE");
        const authoritativeStatus = legacyLifetimeReset ? "FREE" : (authoritative?.authoritativeStatus ?? "FREE");
        const expiresAtMillis = legacyLifetimeReset ? null : (authoritative?.expiresAtMillis ?? null);
        const verified = Boolean(authoritative) && !legacyLifetimeReset;
        const canonicalReply = `${verified}|${authoritativeTier}|${authoritativeStatus}|${expiresAtMillis ?? 0}|${eventId}|${now}`;
        const serverSignatureHex = hmacSha256Hex(canonicalReply, billingSigningSecret);

        let message;
        if (legacyLifetimeReset) {
          message = "Legacy lifetime entitlement has been permanently revoked and reset to FREE.";
        } else if (!verified && presentedTier.includes("LIFETIME")) {
          message = "Lifetime Pass is permanently unsupported; entitlement reset to FREE.";
        } else if (verified) {
          message = `Authoritative Play entitlement confirmed (${authoritativeTier} / ${authoritativeStatus}).`;
        } else {
          message = "No server-side Play RTDN record found for this purchase token hash yet.";
        }

        return sendJson(res, 200, requestId, {
          verified,
          authoritativeTier,
          authoritativeStatus,
          expiresAtMillis,
          serverEventId: eventId,
          serverTimestampMillis: now,
          serverSignatureHex,
          region: `${region} (Mumbai)`,
          message
        });
      }

      if (method === "POST" && path === "/v1/billing/rtdn") {
        const authHeader = String(req.headers["authorization"] ?? "");
        const presentedToken = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";

        if (oidcVerifier.isConfigured()) {
          const oidcResult = await oidcVerifier.verifyBearerToken(presentedToken);
          if (!oidcResult.ok) {
            logger.warn("rtdn_oidc_rejected", { requestId, status: oidcResult.status, reason: oidcResult.reason });
            return sendJson(res, oidcResult.status, requestId, { error: oidcResult.reason });
          }
        } else if (rtdnWebhookToken) {
          if (!constantTimeEqualHex(sha256Hex(presentedToken), sha256Hex(rtdnWebhookToken))) {
            logger.warn("rtdn_bearer_rejected", { requestId });
            return sendJson(res, 401, requestId, { error: "Unauthorized Pub/Sub RTDN push token." });
          }
        } else {
          return sendJson(res, 503, requestId, {
            error: "RTDN authentication (OIDC audience or bearer token) is not configured on the server."
          });
        }

        const bodyResult = await readBodyWithLimit(req, maxBodyBytes);
        if (!bodyResult.ok) {
          return sendJson(res, bodyResult.status, requestId, { error: bodyResult.reason });
        }

        let envelope;
        try {
          envelope = JSON.parse(bodyResult.body);
        } catch {
          return sendJson(res, 400, requestId, { error: "Malformed Pub/Sub JSON envelope." });
        }

        const msg = envelope?.message;
        if (!msg?.data || !msg?.messageId) {
          return sendJson(res, 400, requestId, {
            error: "Missing Pub/Sub message.data or message.messageId."
          });
        }

        let rtdn;
        try {
          rtdn = JSON.parse(Buffer.from(String(msg.data), "base64").toString("utf8"));
        } catch {
          return sendJson(res, 400, requestId, { error: "Malformed base64 RTDN notification data." });
        }

        const rtdnPackageName = String(rtdn?.packageName ?? "").trim();
        if (allowedPackageName && rtdnPackageName !== allowedPackageName) {
          logger.warn("rtdn_package_mismatch", { requestId, presentedPackage: rtdnPackageName || "missing" });
          return sendJson(res, 400, requestId, {
            error: `RTDN packageName mismatch (expected ${allowedPackageName}).`
          });
        }

        if (rtdn?.oneTimeProductNotification) {
          logger.warn("rtdn_onetime_rejected", { requestId });
          return sendJson(res, 400, requestId, {
            error: "One-time / lifetime products are permanently unsupported."
          });
        }

        const sub = rtdn?.subscriptionNotification;
        if (!sub?.purchaseToken || !sub?.notificationType) {
          return sendJson(res, 200, requestId, {
            ignored: true,
            reason: "Non-subscription RTDN notification."
          });
        }

        const subscriptionId = String(sub.subscriptionId ?? "").trim();
        if (!allowedSubscriptionIds.has(subscriptionId) || subscriptionId.toLowerCase().includes("lifetime")) {
          logger.warn("rtdn_sku_rejected", { requestId, subscriptionId: subscriptionId || "missing" });
          return sendJson(res, 400, requestId, {
            error: `Unrecognized or unsupported Play subscriptionId: ${subscriptionId || "(empty)"}`
          });
        }

        const tokenHash = `tok#${sha256Hex(String(sub.purchaseToken)).slice(0, 12)}`;
        const outcome = await store.applyPlayRtdn({
          messageId: String(msg.messageId),
          purchaseTokenHash: tokenHash,
          notificationType: Number(sub.notificationType),
          subscriptionId,
          eventTimeMillis: Number(rtdn.eventTimeMillis) || nowProvider(),
          expiresAtMillis: sub.expiryTimeMillis ? Number(sub.expiryTimeMillis) : null
        });
        logger.info("rtdn_processed", {
          requestId,
          messageId: String(msg.messageId),
          applied: Boolean(outcome.applied),
          duplicate: Boolean(outcome.duplicate)
        });
        return sendJson(res, 200, requestId, outcome);
      }

      if (method === "POST" && path === "/v1/decisions/evaluate") {
        const bodyResult = await readBodyWithLimit(req, maxBodyBytes);
        if (!bodyResult.ok) {
          return sendJson(res, bodyResult.status, requestId, { error: bodyResult.reason });
        }
        const rawBody = bodyResult.body;

        const keyIdHeader = String(req.headers["x-pulsenet-key-id"] ?? "").trim();
        const quota = rateLimiter.consume(keyIdHeader || "unknown", nowProvider());
        if (!quota.allowed) {
          res.setHeader("Retry-After", String(quota.retryAfterSeconds));
          return sendJson(res, 429, requestId, {
            error: "Per-device control-plane rate limit exceeded.",
            retryAfterSeconds: quota.retryAfterSeconds
          });
        }

        const auth = await verifySignedDeviceRequest({
          headers: req.headers,
          method,
          path,
          rawBody,
          store,
          requireRegisteredDeviceKeys,
          replayWindowMs,
          nowMs: nowProvider()
        });
        if (!auth.ok) {
          logger.warn("decision_evaluate_rejected", { requestId, status: auth.status, reason: auth.reason });
          return sendJson(res, auth.status, requestId, { error: auth.reason });
        }

        let body;
        try {
          body = JSON.parse(rawBody);
        } catch {
          return sendJson(res, 400, requestId, { error: "Invalid JSON request body." });
        }

        const rawRecord = body?.record;
        if (!rawRecord || typeof rawRecord !== "object") {
          return sendJson(res, 400, requestId, { error: "Missing 'record' telemetry payload." });
        }

        const promisedDownloadMbps = Number(body.promisedDownloadMbps ?? 100) || 100;
        const slaThresholdPercent = Number(body.slaThresholdPercent ?? 70) || 70;
        const requireAi = Boolean(body.requireAi);
        const useGemini = Boolean(geminiApiKey) && body.useAi !== false;

        let evaluation;
        if (useGemini || requireAi) {
          const aiResult = await evaluateWithGeminiDecisionsApi({
            rawRecord,
            promisedDownloadMbps,
            slaThresholdPercent,
            apiKey: geminiApiKey,
            fetchImpl: decisionsFetchImpl,
            nowMs: nowProvider()
          });
          if (!aiResult.ok) {
            return sendJson(res, aiResult.status, requestId, { error: aiResult.error });
          }
          evaluation = aiResult.evaluation;
        } else {
          try {
            evaluation = evaluateCalibratedRubric(rawRecord, {
              promisedDownloadMbps,
              slaThresholdPercent,
              nowMs: nowProvider()
            });
          } catch (err) {
            return sendJson(res, 400, requestId, { error: err.message });
          }
        }

        if (typeof store.saveDecisionEvaluation === "function") {
          await store.saveDecisionEvaluation(auth.keyId, evaluation);
        }

        return sendJson(res, 200, requestId, {
          region: `${region} (Mumbai)`,
          storageBackend,
          evaluation,
          remainingWindowQuota: quota.remaining
        });
      }

      if (method === "GET" && path === "/v1/decisions") {
        const keyIdHeader = String(req.headers["x-pulsenet-key-id"] ?? "").trim();
        const quota = rateLimiter.consume(keyIdHeader || "unknown", nowProvider());
        if (!quota.allowed) {
          res.setHeader("Retry-After", String(quota.retryAfterSeconds));
          return sendJson(res, 429, requestId, {
            error: "Per-device control-plane rate limit exceeded.",
            retryAfterSeconds: quota.retryAfterSeconds
          });
        }

        const auth = await verifySignedDeviceRequest({
          headers: req.headers,
          method,
          path,
          rawBody: "",
          store,
          requireRegisteredDeviceKeys,
          replayWindowMs,
          nowMs: nowProvider()
        });
        if (!auth.ok) {
          logger.warn("decision_query_rejected", { requestId, status: auth.status, reason: auth.reason });
          return sendJson(res, auth.status, requestId, { error: auth.reason });
        }

        const verdictFilter = String(reqUrl.searchParams.get("verdictFilter") ?? "ALL");
        const sortBy = String(reqUrl.searchParams.get("sortBy") ?? "NEWEST");
        const limit = Math.max(1, Math.min(200, Number(reqUrl.searchParams.get("limit") ?? "50") || 50));
        const evaluations =
          typeof store.queryDecisionEvaluations === "function"
            ? await store.queryDecisionEvaluations(auth.keyId, { verdictFilter, sortBy, limit })
            : [];

        return sendJson(res, 200, requestId, {
          region: `${region} (Mumbai)`,
          storageBackend,
          verdictFilter: verdictFilter.toUpperCase(),
          sortBy: sortBy.toUpperCase(),
          evaluations,
          remainingWindowQuota: quota.remaining
        });
      }

      if (path.startsWith("/v1/integrations/")) {
        const requiredScope = (() => {
          if (path === "/v1/integrations/usage") return "usage:read";
          if (path === "/v1/integrations/audit") return "audit:read";
          if (path.startsWith("/v1/integrations/webhooks")) return "webhooks:manage";
          if (path.startsWith("/v1/integrations/keys")) return "webhooks:manage";
          return "telemetry:read";
        })();

        let rawBody = "";
        if (method === "POST" || method === "PUT" || method === "PATCH") {
          const bodyResult = await readBodyWithLimit(req, maxBodyBytes);
          if (!bodyResult.ok) {
            return sendJson(res, bodyResult.status, requestId, { error: bodyResult.reason });
          }
          rawBody = bodyResult.body;
        }

        // Authenticate via either short-lived scoped API key OR signed device HMAC
        const authHeader = String(req.headers["authorization"] ?? "");
        let tenantId = null;
        let authKind = null;
        if (authHeader.startsWith("Bearer ")) {
          const bearerCheck = integrationsEngine.authorizeBearerKey(authHeader.slice(7).trim(), requiredScope);
          if (!bearerCheck.ok) {
            return sendJson(res, bearerCheck.status, requestId, { error: bearerCheck.error });
          }
          tenantId = bearerCheck.tenantId;
          authKind = "scoped_api_key";
        } else {
          const deviceAuth = await verifySignedDeviceRequest({
            method,
            path,
            headers: req.headers,
            rawBody,
            store,
            nowMs: nowProvider(),
            requireRegisteredDeviceKeys
          });
          if (!deviceAuth.ok) {
            return sendJson(res, deviceAuth.status, requestId, { error: deviceAuth.reason });
          }
          tenantId = `tenant_${deviceAuth.keyId}`;
          authKind = "device_hmac";
        }

        const quota = rateLimiter.consume(tenantId, nowProvider());
        if (!quota.allowed) {
          res.setHeader("Retry-After", String(quota.retryAfterSeconds));
          return sendJson(res, 429, requestId, {
            error: "Rate limit exceeded for tenant integration endpoint.",
            retryAfterSeconds: quota.retryAfterSeconds
          });
        }

        let body = {};
        if (rawBody.length > 0) {
          try {
            body = JSON.parse(rawBody);
          } catch {
            return sendJson(res, 400, requestId, { error: "Malformed JSON payload." });
          }
        }

        if (method === "GET" && path === "/v1/integrations/usage") {
          return sendJson(res, 200, requestId, {
            ...integrationsEngine.getUsageSnapshot(tenantId),
            authKind
          });
        }

        if (method === "GET" && path === "/v1/integrations/audit") {
          return sendJson(res, 200, requestId, integrationsEngine.getAuditTrail(tenantId));
        }

        if (method === "GET" && path === "/v1/integrations/keys") {
          return sendJson(res, 200, requestId, {
            tenantId,
            keys: integrationsEngine.listKeys(tenantId)
          });
        }

        if (method === "POST" && path === "/v1/integrations/keys") {
          if (authKind !== "device_hmac") {
            return sendJson(res, 403, requestId, {
              error: "Only tenant owner HMAC auth may mint new scoped API keys."
            });
          }
          const outcome = integrationsEngine.issueScopedKey(tenantId, {
            label: body.label,
            scopes: body.scopes,
            ttlHours: body.ttlHours,
            planTier: body.planTier
          });
          return sendJson(res, outcome.status, requestId, outcome.ok ? outcome.data : { error: outcome.error });
        }

        if (method === "DELETE" && path.startsWith("/v1/integrations/keys/")) {
          const keyId = decodeURIComponent(path.slice("/v1/integrations/keys/".length)).trim();
          const outcome = integrationsEngine.revokeKey(tenantId, keyId);
          return sendJson(res, outcome.status, requestId, outcome.ok ? outcome.data : { error: outcome.error });
        }

        if (method === "GET" && path === "/v1/integrations/webhooks") {
          return sendJson(res, 200, requestId, {
            tenantId,
            webhooks: integrationsEngine.listWebhooks(tenantId)
          });
        }

        if (method === "POST" && path === "/v1/integrations/webhooks") {
          const outcome = integrationsEngine.createWebhook(tenantId, {
            name: body.name,
            targetUrl: body.targetUrl,
            events: body.events,
            redactPii: body.redactPii ?? true,
            planTier: body.planTier
          });
          return sendJson(res, outcome.status, requestId, outcome.ok ? outcome.data : { error: outcome.error });
        }

        if (method === "POST" && path === "/v1/integrations/webhooks/verify") {
          const outcome = integrationsEngine.verifySignedWebhookForTenant(tenantId, {
            webhookId: body.webhookId,
            signatureHeader: body.signatureHeader,
            idempotencyKey: body.idempotencyKey,
            eventType: body.eventType,
            payloadJson: body.payloadJson
          });
          return sendJson(res, outcome.status, requestId, outcome.data ?? { error: outcome.error });
        }

        if (method === "POST" && path.startsWith("/v1/integrations/webhooks/") && path.endsWith("/test")) {
          const webhookId = decodeURIComponent(
            path.slice("/v1/integrations/webhooks/".length, -"/test".length)
          ).trim();
          const outcome = integrationsEngine.testSignWebhook(tenantId, webhookId);
          return sendJson(res, outcome.status, requestId, outcome.ok ? outcome.data : { error: outcome.error });
        }

        if (method === "DELETE" && path.startsWith("/v1/integrations/webhooks/")) {
          const webhookId = decodeURIComponent(path.slice("/v1/integrations/webhooks/".length)).trim();
          const outcome = integrationsEngine.deleteWebhook(tenantId, webhookId);
          return sendJson(res, outcome.status, requestId, outcome.ok ? outcome.data : { error: outcome.error });
        }
      }

      return sendBuffer(res, 404, requestId, STATIC_NOT_FOUND_BODY);
    } catch (err) {
      logger.error("control_plane_unhandled_error", {
        requestId,
        method,
        path,
        errorName: err?.name ?? "Error",
        errorMessage: err?.message ?? "Internal control-plane error."
      });
      if (!res.headersSent) {
        return sendBuffer(res, 500, requestId, STATIC_INTERNAL_ERROR_BODY);
      }
    }
  };

  let server;
  if (nativeTlsEnabled) {
    const tlsOptions = {
      cert: tlsCertPem,
      key: tlsKeyPem,
      minVersion: tlsMinVersion,
      ciphers: "TLS_AES_256_GCM_SHA384:TLS_CHACHA20_POLY1305_SHA256:TLS_AES_128_GCM_SHA256",
      ecdhCurve: tlsEcdhCurves
    };
    try {
      server = https.createServer(tlsOptions, requestHandler);
    } catch {
      // Safe fallback if local OpenSSL build does not yet recognize ML-KEM group tokens
      server = https.createServer({ ...tlsOptions, ecdhCurve: "X25519:P-256:P-384" }, requestHandler);
    }
  } else {
    server = http.createServer(requestHandler);
  }

  // High-density HTTP keep-alive & slow-client protection aligned with Cloud Run concurrency
  server.keepAliveTimeout = Number(options.keepAliveTimeoutMs ?? process.env.PULSENET_KEEPALIVE_TIMEOUT_MS ?? 15_000);
  server.headersTimeout = Number(options.headersTimeoutMs ?? process.env.PULSENET_HEADERS_TIMEOUT_MS ?? 10_000);
  server.requestTimeout = Number(options.requestTimeoutMs ?? process.env.PULSENET_REQUEST_TIMEOUT_MS ?? 30_000);
  server.maxRequestsPerSocket = Number(options.maxRequestsPerSocket ?? process.env.PULSENET_MAX_REQUESTS_PER_SOCKET ?? 1_000);
  server.maxConnections = Number(options.maxConnections ?? process.env.PULSENET_MAX_CONNECTIONS ?? 2_048);

  server.on("connection", (socket) => {
    socket.setNoDelay(true);
    activeConnections += 1;
    if (activeConnections > peakConnections) {
      peakConnections = activeConnections;
    }
    socket.once("close", () => {
      activeConnections = Math.max(0, activeConnections - 1);
    });
  });

  return {
    server,
    store,
    rateLimiter,
    responseCache,
    billingSigningSecret,
    storageBackend,
    rtdnAuthMode,
    requireRegisteredDeviceKeys,
    requirePayloadEncryption,
    nativeTlsEnabled,
    getRuntimeFootprint,
    getCryptoPosture,
    getEdgeDiagnosticsProfile
  };
}

export function readBodyWithLimit(req, maxBytes) {
  return new Promise((resolve) => {
    const chunks = [];
    let total = 0;
    let settled = false;

    const finish = (result) => {
      if (settled) return;
      settled = true;
      req.removeListener("data", onData);
      req.removeListener("end", onEnd);
      req.removeListener("error", onError);
      req.removeListener("aborted", onAborted);
      resolve(result);
    };

    const onData = (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        req.pause();
        finish({
          ok: false,
          status: 413,
          reason: `Payload exceeds maximum size of ${maxBytes} bytes.`
        });
        return;
      }
      chunks.push(chunk);
    };

    const onEnd = () => {
      finish({ ok: true, body: Buffer.concat(chunks).toString("utf8") });
    };

    const onError = () => {
      finish({ ok: false, status: 400, reason: "Request stream error while reading payload." });
    };

    const onAborted = () => {
      finish({ ok: false, status: 400, reason: "Request stream was aborted before completion." });
    };

    req.on("data", onData);
    req.on("end", onEnd);
    req.on("error", onError);
    req.on("aborted", onAborted);
  });
}

function sendCachedPublicJson(
  req,
  res,
  requestId,
  cache,
  cacheKey,
  nowMs,
  ttlMs,
  payloadBuilder,
  { headOnly = false } = {}
) {
  const { entry, cacheStatus } = cache.getOrCompute(cacheKey, nowMs, ttlMs, payloadBuilder);
  const ttlSec = Math.max(1, Math.floor(ttlMs / 1_000));
  const commonHeaders = {
    "Content-Type": "application/json; charset=utf-8",
    ETag: entry.etag,
    "Cache-Control": `public, max-age=${ttlSec}, stale-while-revalidate=${ttlSec * 2}`,
    Vary: "Accept-Encoding",
    "X-PulseNet-Cache": cacheStatus,
    "Strict-Transport-Security": "max-age=63072000; includeSubDomains; preload",
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Referrer-Policy": "no-referrer",
    "X-PulseNet-Crypto-Policy": `tls1.3-hybrid-pqc; aead=${ENVELOPE_VERSION}`,
    "X-Request-Id": requestId
  };

  if (etagMatches(req.headers["if-none-match"], entry.etag)) {
    cache.record304(entry.raw.byteLength);
    res.writeHead(304, commonHeaders);
    res.end();
    return;
  }

  const useGzip = Boolean(entry.gzip) && clientAcceptsGzip(req.headers["accept-encoding"]);
  const outBuf = useGzip ? entry.gzip : entry.raw;
  if (useGzip) {
    cache.recordGzipSavings(entry.raw.byteLength, outBuf.byteLength);
    commonHeaders["Content-Encoding"] = "gzip";
  }
  commonHeaders["Content-Length"] = outBuf.byteLength;
  res.writeHead(200, commonHeaders);
  res.end(headOnly ? undefined : outBuf);
}

function sendBuffer(res, statusCode, requestId, buffer, extraHeaders = null) {
  const headers = {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "Strict-Transport-Security": "max-age=63072000; includeSubDomains; preload",
    "X-Content-Type-Options": "nosniff",
    "X-Frame-Options": "DENY",
    "Referrer-Policy": "no-referrer",
    "X-PulseNet-Crypto-Policy": `tls1.3-hybrid-pqc; aead=${ENVELOPE_VERSION}`,
    "X-Request-Id": requestId,
    ...(extraHeaders ?? {}),
    "Content-Length": buffer.byteLength
  };
  res.writeHead(statusCode, headers);
  res.end(buffer);
}

function sendJson(res, statusCode, requestId, payload, extraHeaders = null) {
  const body = Buffer.from(JSON.stringify(payload), "utf8");
  sendBuffer(res, statusCode, requestId, body, extraHeaders);
}

const isDirectEntry =
  process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;

if (isDirectEntry) {
  const port = Number(process.env.PORT ?? 8080);
  const logger = createStructuredLogger({ service: "pulsenet-control-plane" });
  const { server, storageBackend, rtdnAuthMode } = createControlPlaneServer({ logger });
  server.listen(port, "0.0.0.0", () => {
    logger.info("pulsenet_control_plane_started", {
      port,
      region: process.env.GCP_REGION ?? "asia-south1",
      storageBackend,
      rtdnAuthMode
    });
  });
}
