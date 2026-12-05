import crypto from "node:crypto";
import http from "node:http";
import { pathToFileURL } from "node:url";
import {
  SlidingWindowRateLimiter,
  constantTimeEqualHex,
  hmacSha256Hex,
  isValidDeviceKeyId,
  parseDeviceKeyBase64,
  sha256Hex,
  verifySignedDeviceHeaders
} from "./lib/security.mjs";
import { ControlPlaneStore } from "./lib/store.mjs";

const MAX_BATCH_RECORDS = 50;

export function createControlPlaneServer(options = {}) {
  const region = options.region ?? process.env.GCP_REGION ?? "asia-south1";
  const maxBodyBytes = Number(options.maxBodyBytes ?? process.env.PULSENET_MAX_BODY_BYTES ?? 65_536);
  const maxWindowRequests = Number(options.maxWindowRequests ?? process.env.PULSENET_MAX_WINDOW_REQUESTS ?? 120);
  const windowSeconds = Number(options.windowSeconds ?? process.env.PULSENET_WINDOW_SECONDS ?? 86_400);
  const replayWindowMs = Number(options.replayWindowMs ?? process.env.PULSENET_REPLAY_WINDOW_MS ?? 300_000);
  const billingSigningSecret =
    options.billingSigningSecret ??
    process.env.PULSENET_BILLING_SIGNING_SECRET ??
    crypto.randomBytes(32).toString("hex");
  const rtdnWebhookToken = options.rtdnWebhookToken ?? process.env.PLAY_RTDN_WEBHOOK_TOKEN ?? "";
  const deviceProvisionToken =
    options.deviceProvisionToken ?? process.env.PULSENET_DEVICE_PROVISION_TOKEN ?? "";
  const requireRegisteredDeviceKeys =
    options.requireRegisteredDeviceKeys !== undefined
      ? Boolean(options.requireRegisteredDeviceKeys)
      : (process.env.PULSENET_REQUIRE_REGISTERED_KEYS ?? "true").toLowerCase() !== "false";
  const registeredDeviceKeys = options.registeredDeviceKeys ?? new Map();
  const store = options.store ?? new ControlPlaneStore();
  const rateLimiter = options.rateLimiter ?? new SlidingWindowRateLimiter({
    maxRequests: maxWindowRequests,
    windowMs: windowSeconds * 1000
  });
  const seenNonces = new Map();
  const nowProvider = options.nowProvider ?? (() => Date.now());

  const server = http.createServer(async (req, res) => {
    const reqUrl = new URL(req.url ?? "/", "http://localhost");
    const path = reqUrl.pathname;
    const method = (req.method ?? "GET").toUpperCase();

    try {
      if (method === "GET" && path === "/healthz") {
        return sendJson(res, 200, {
          status: "ok",
          service: "pulsenet-control-plane",
          region,
          strictKeyRegistration: requireRegisteredDeviceKeys,
          speedTestEdgeRouting: "Cloudflare Edge ($0 Origin Egress)"
        });
      }

      if (method === "GET" && path === "/v1/quota/status") {
        const keyId = String(req.headers["x-pulsenet-key-id"] ?? "anonymous").trim();
        const remaining = rateLimiter.remaining(keyId, nowProvider());
        return sendJson(res, 200, {
          region: `${region} (Mumbai)`,
          remainingWindowRequests: remaining,
          maxWindowRequests,
          maxBatchRecords: MAX_BATCH_RECORDS,
          speedTestEdgeRouting: "Cloudflare Edge ($0 Origin Egress)"
        });
      }

      if (method === "POST" && path === "/v1/devices/register") {
        if (!deviceProvisionToken) {
          return sendJson(res, 503, { error: "Device provisioning token is not configured on the server." });
        }
        const authHeader = String(req.headers["authorization"] ?? "");
        const presentedToken = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
        if (!constantTimeEqualHex(sha256Hex(presentedToken), sha256Hex(deviceProvisionToken))) {
          return sendJson(res, 401, { error: "Unauthorized device provisioning token." });
        }

        const rawBody = await readBodyWithLimit(req, maxBodyBytes);
        if (rawBody === null) {
          return sendJson(res, 413, { error: `Payload exceeds maximum size of ${maxBodyBytes} bytes.` });
        }
        let body;
        try {
          body = JSON.parse(rawBody);
        } catch {
          return sendJson(res, 400, { error: "Invalid JSON request body." });
        }

        const keyId = String(body.keyId ?? "").trim();
        if (!isValidDeviceKeyId(keyId)) {
          return sendJson(res, 400, { error: "Malformed keyId (expected 8-64 alphanumeric/hyphen/underscore chars)." });
        }
        const keyBytes = parseDeviceKeyBase64(body.deviceKeyBase64);
        if (!keyBytes) {
          return sendJson(res, 400, { error: "Invalid deviceKeyBase64 (expected base64-encoded 32-byte key)." });
        }

        registeredDeviceKeys.set(keyId, keyBytes);
        return sendJson(res, 201, {
          registered: true,
          keyId,
          keyLengthBytes: keyBytes.length,
          region: `${region} (Mumbai)`
        });
      }

      if (method === "GET" && path === "/v1/sync/telemetry") {
        const keyIdHeader = String(req.headers["x-pulsenet-key-id"] ?? "").trim();
        const quota = rateLimiter.consume(keyIdHeader || "unknown", nowProvider());
        if (!quota.allowed) {
          res.setHeader("Retry-After", String(quota.retryAfterSeconds));
          return sendJson(res, 429, {
            error: "Per-device control-plane rate limit exceeded.",
            retryAfterSeconds: quota.retryAfterSeconds
          });
        }

        const auth = verifySignedDeviceHeaders({
          headers: req.headers,
          method,
          path,
          rawBody: "",
          seenNonces,
          registeredDeviceKeyBytes: registeredDeviceKeys.get(keyIdHeader) ?? null,
          requireRegisteredDeviceKeys,
          replayWindowMs,
          nowMs: nowProvider()
        });
        if (!auth.ok) {
          return sendJson(res, auth.status, { error: auth.reason });
        }

        const since = Number(reqUrl.searchParams.get("since") ?? "0") || 0;
        const limit = Number(reqUrl.searchParams.get("limit") ?? "50") || 50;
        const records = store.queryTelemetrySince(auth.keyId, since, limit);
        return sendJson(res, 200, {
          region: `${region} (Mumbai)`,
          records,
          remainingWindowQuota: quota.remaining
        });
      }

      if (method === "POST" && (path === "/v1/sync/telemetry" || path === "/v1/billing/verify")) {
        const rawBody = await readBodyWithLimit(req, maxBodyBytes);
        if (rawBody === null) {
          return sendJson(res, 413, { error: `Payload exceeds maximum size of ${maxBodyBytes} bytes.` });
        }

        const keyIdHeader = String(req.headers["x-pulsenet-key-id"] ?? "").trim();
        const quota = rateLimiter.consume(keyIdHeader || "unknown", nowProvider());
        if (!quota.allowed) {
          res.setHeader("Retry-After", String(quota.retryAfterSeconds));
          return sendJson(res, 429, {
            error: "Per-device control-plane rate limit exceeded.",
            retryAfterSeconds: quota.retryAfterSeconds
          });
        }

        const auth = verifySignedDeviceHeaders({
          headers: req.headers,
          method,
          path,
          rawBody,
          seenNonces,
          registeredDeviceKeyBytes: registeredDeviceKeys.get(keyIdHeader) ?? null,
          requireRegisteredDeviceKeys,
          replayWindowMs,
          nowMs: nowProvider()
        });
        if (!auth.ok) {
          return sendJson(res, auth.status, { error: auth.reason });
        }

        let body;
        try {
          body = JSON.parse(rawBody);
        } catch {
          return sendJson(res, 400, { error: "Invalid JSON request body." });
        }

        if (path === "/v1/sync/telemetry") {
          if (!Array.isArray(body.records)) {
            return sendJson(res, 400, { error: "Expected 'records' array." });
          }
          if (body.records.length > MAX_BATCH_RECORDS) {
            return sendJson(res, 400, { error: `Batch exceeds maximum of ${MAX_BATCH_RECORDS} records.` });
          }
          const result = store.ingestTelemetryBatch(auth.keyId, body.records);
          return sendJson(res, 200, {
            acceptedCount: result.acceptedCount,
            deduplicatedCount: result.deduplicatedCount,
            serverWatermarkMillis: result.serverWatermarkMillis,
            region: `${region} (Mumbai)`,
            remainingWindowQuota: quota.remaining
          });
        }

        // POST /v1/billing/verify
        const purchaseTokenHash = String(body.purchaseTokenHash ?? "").trim();
        const authoritative = store.getAuthoritativeEntitlement(purchaseTokenHash);
        const now = nowProvider();
        const eventId = authoritative?.lastMessageId ?? `verify_${crypto.randomBytes(6).toString("hex")}`;
        const authoritativeTier = authoritative?.authoritativeTier ?? "FREE";
        const authoritativeStatus = authoritative?.authoritativeStatus ?? "FREE";
        const expiresAtMillis = authoritative?.expiresAtMillis ?? null;
        const verified = Boolean(authoritative);
        const canonicalReply = `${verified}|${authoritativeTier}|${authoritativeStatus}|${expiresAtMillis ?? 0}|${eventId}|${now}`;
        const serverSignatureHex = hmacSha256Hex(canonicalReply, billingSigningSecret);

        return sendJson(res, 200, {
          verified,
          authoritativeTier,
          authoritativeStatus,
          expiresAtMillis,
          serverEventId: eventId,
          serverTimestampMillis: now,
          serverSignatureHex,
          region: `${region} (Mumbai)`,
          message: verified
            ? `Authoritative Play entitlement confirmed (${authoritativeTier} / ${authoritativeStatus}).`
            : "No server-side Play RTDN record found for this purchase token hash yet."
        });
      }

      if (method === "POST" && path === "/v1/billing/rtdn") {
        if (!rtdnWebhookToken) {
          return sendJson(res, 503, { error: "RTDN webhook verification token is not configured on the server." });
        }
        const authHeader = String(req.headers["authorization"] ?? "");
        const presentedToken = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
        if (!constantTimeEqualHex(sha256Hex(presentedToken), sha256Hex(rtdnWebhookToken))) {
          return sendJson(res, 401, { error: "Unauthorized Pub/Sub RTDN push token." });
        }

        const rawBody = await readBodyWithLimit(req, maxBodyBytes);
        if (rawBody === null) {
          return sendJson(res, 413, { error: "RTDN payload too large." });
        }
        let envelope;
        try {
          envelope = JSON.parse(rawBody);
        } catch {
          return sendJson(res, 400, { error: "Malformed Pub/Sub JSON envelope." });
        }

        const msg = envelope?.message;
        if (!msg?.data || !msg?.messageId) {
          return sendJson(res, 400, { error: "Missing Pub/Sub message.data or message.messageId." });
        }

        let rtdn;
        try {
          rtdn = JSON.parse(Buffer.from(String(msg.data), "base64").toString("utf8"));
        } catch {
          return sendJson(res, 400, { error: "Malformed base64 RTDN notification data." });
        }

        const sub = rtdn?.subscriptionNotification;
        if (!sub?.purchaseToken || !sub?.notificationType) {
          return sendJson(res, 200, { ignored: true, reason: "Non-subscription RTDN notification." });
        }

        const tokenHash = `tok#${sha256Hex(String(sub.purchaseToken)).slice(0, 12)}`;
        const outcome = store.applyPlayRtdn({
          messageId: String(msg.messageId),
          purchaseTokenHash: tokenHash,
          notificationType: Number(sub.notificationType),
          subscriptionId: String(sub.subscriptionId ?? "pulsenet_pro_annual"),
          eventTimeMillis: Number(rtdn.eventTimeMillis) || nowProvider(),
          expiresAtMillis: sub.expiryTimeMillis ? Number(sub.expiryTimeMillis) : null
        });
        return sendJson(res, 200, outcome);
      }

      return sendJson(res, 404, { error: "Not found" });
    } catch {
      return sendJson(res, 500, { error: "Internal control-plane error." });
    }
  });

  return {
    server,
    store,
    rateLimiter,
    billingSigningSecret,
    registeredDeviceKeys,
    requireRegisteredDeviceKeys
  };
}

function readBodyWithLimit(req, maxBytes) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    let exceeded = false;
    req.on("data", (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        exceeded = true;
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      if (exceeded) return resolve(null);
      resolve(Buffer.concat(chunks).toString("utf8"));
    });
    req.on("error", reject);
  });
}

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    "X-Content-Type-Options": "nosniff",
    "Content-Length": Buffer.byteLength(body, "utf8")
  });
  res.end(body);
}

const isDirectEntry =
  process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;

if (isDirectEntry) {
  const port = Number(process.env.PORT ?? 8080);
  const { server } = createControlPlaneServer();
  server.listen(port, "0.0.0.0", () => {
    console.log(
      JSON.stringify({
        event: "pulsenet_control_plane_started",
        port,
        region: process.env.GCP_REGION ?? "asia-south1"
      })
    );
  });
}
