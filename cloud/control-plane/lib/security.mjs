import crypto from "node:crypto";
import net from "node:net";

const EMAIL_RE = /[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}/g;
const IPV4_RE = /\b(?:\d{1,3}\.){3}\d{1,3}\b/g;

export function sha256Hex(value) {
  return crypto.createHash("sha256").update(String(value), "utf8").digest("hex");
}

export function hmacSha256Hex(message, secret) {
  return crypto.createHmac("sha256", secret).update(String(message), "utf8").digest("hex");
}

export function constantTimeEqualHex(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length === 0 || a.length !== b.length) {
    return false;
  }
  const bufA = Buffer.from(a, "utf8");
  const bufB = Buffer.from(b, "utf8");
  return bufA.length === bufB.length && crypto.timingSafeEqual(bufA, bufB);
}

/**
 * Scrubs accidental emails or raw IPv4 literals from telemetry labels before storage.
 */
export function redactText(input) {
  if (typeof input !== "string") return "";
  return input
    .replace(EMAIL_RE, "[REDACTED_EMAIL]")
    .replace(IPV4_RE, "[REDACTED_IP]")
    .slice(0, 160);
}

/**
 * Validates that a supplied webhook/callback URL uses HTTPS and targets a public host.
 */
export function assertSafePublicHttpsUrl(rawUrl) {
  if (typeof rawUrl !== "string" || rawUrl.trim().length === 0) {
    return { ok: false, reason: "URL is required." };
  }
  let parsed;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    return { ok: false, reason: "Malformed URL syntax." };
  }
  if (parsed.protocol !== "https:") {
    return { ok: false, reason: "Only https:// URLs are permitted." };
  }
  if (parsed.username || parsed.password) {
    return { ok: false, reason: "Embedded credentials are not allowed." };
  }
  const host = parsed.hostname.toLowerCase().replace(/^\[|\]$/g, "");
  if (
    host === "localhost" ||
    host === "metadata.google.internal" ||
    host.endsWith(".local") ||
    host.endsWith(".internal") ||
    host.endsWith(".localhost")
  ) {
    return { ok: false, reason: `Restricted internal hostname blocked: ${host}` };
  }
  const ipKind = net.isIP(host);
  if (ipKind === 4 && isRestrictedIpv4(host)) {
    return { ok: false, reason: `Private or reserved IPv4 target blocked: ${host}` };
  }
  if (ipKind === 6 && isRestrictedIpv6(host)) {
    return { ok: false, reason: `Private or reserved IPv6 target blocked: ${host}` };
  }
  return { ok: true, normalizedUrl: parsed.toString() };
}

function isRestrictedIpv4(ip) {
  const parts = ip.split(".").map(Number);
  if (parts.length !== 4 || parts.some((n) => Number.isNaN(n) || n < 0 || n > 255)) return true;
  const [a, b] = parts;
  if (a === 0 || a === 10 || a === 127) return true;
  if (a === 169 && b === 254) return true;
  if (a === 172 && b >= 16 && b <= 31) return true;
  if (a === 192 && b === 168) return true;
  if (a === 100 && b >= 64 && b <= 127) return true; // CGNAT 100.64/10
  if (a >= 224) return true; // Multicast / reserved
  return false;
}

function isRestrictedIpv6(ip) {
  const lower = ip.toLowerCase();
  return (
    lower === "::1" ||
    lower === "::" ||
    lower.startsWith("fc") ||
    lower.startsWith("fd") ||
    lower.startsWith("fe80:") ||
    lower.startsWith("ff") ||
    lower.startsWith("::ffff:")
  );
}

/**
 * Sliding-window per-device rate limiter mirroring PulseNet's client-side quota guardrails.
 */
export class SlidingWindowRateLimiter {
  constructor({ maxRequests = 120, windowMs = 86_400_000, maxTrackedKeys = 50_000 } = {}) {
    this.maxRequests = maxRequests;
    this.windowMs = windowMs;
    this.maxTrackedKeys = maxTrackedKeys;
    this.buckets = new Map();
  }

  consume(key, nowMs = Date.now()) {
    const cutoff = nowMs - this.windowMs;
    const prev = this.buckets.get(key) ?? [];
    const active = prev.filter((ts) => ts > cutoff);
    if (active.length >= this.maxRequests) {
      const oldest = active[0];
      const retryAfterSeconds = Math.max(1, Math.ceil((oldest + this.windowMs - nowMs) / 1000));
      this.buckets.set(key, active);
      return {
        allowed: false,
        remaining: 0,
        retryAfterSeconds
      };
    }
    active.push(nowMs);
    this.buckets.set(key, active);
    if (this.buckets.size > this.maxTrackedKeys) {
      for (const [bucketKey, timestamps] of this.buckets.entries()) {
        const recent = timestamps.filter((ts) => ts > cutoff);
        if (recent.length === 0) {
          this.buckets.delete(bucketKey);
        } else {
          this.buckets.set(bucketKey, recent);
        }
      }
    }
    return {
      allowed: true,
      remaining: Math.max(0, this.maxRequests - active.length),
      retryAfterSeconds: 0
    };
  }

  remaining(key, nowMs = Date.now()) {
    const cutoff = nowMs - this.windowMs;
    const active = (this.buckets.get(key) ?? []).filter((ts) => ts > cutoff);
    return Math.max(0, this.maxRequests - active.length);
  }
}

const KEY_ID_RE = /^[A-Za-z0-9_-]{8,64}$/;

export function isValidDeviceKeyId(keyId) {
  return typeof keyId === "string" && KEY_ID_RE.test(keyId.trim());
}

/**
 * Decodes a base64-encoded 256-bit (32-byte) per-device HMAC key.
 */
export function parseDeviceKeyBase64(rawBase64) {
  if (typeof rawBase64 !== "string" || rawBase64.trim().length === 0) {
    return null;
  }
  const normalized = rawBase64.trim();
  if (!/^[A-Za-z0-9+/=]+$/.test(normalized)) {
    return null;
  }
  const decoded = Buffer.from(normalized, "base64");
  if (decoded.length !== 32) {
    return null;
  }
  return decoded;
}

/**
 * Validates signed device headers (`X-PulseNet-Key-Id`, `X-PulseNet-Timestamp`,
 * `X-PulseNet-Nonce`, `X-PulseNet-Body-Sha256`, `X-PulseNet-Signature`) with replay protection.
 */
export function verifySignedDeviceHeaders({
  headers,
  method,
  path,
  rawBody,
  seenNonces,
  registeredDeviceKeyBytes = null,
  requireRegisteredDeviceKeys = true,
  replayWindowMs = 300_000,
  nowMs = Date.now()
}) {
  const checked = validateSignatureAndEnvelope({
    headers,
    method,
    path,
    rawBody,
    registeredDeviceKeyBytes,
    requireRegisteredDeviceKeys,
    replayWindowMs,
    nowMs
  });
  if (!checked.ok) return checked;

  const nonceKey = `${checked.keyId}:${checked.nonce}`;
  if (seenNonces.has(nonceKey)) {
    return { ok: false, status: 409, reason: "Duplicate nonce replay detected." };
  }

  seenNonces.set(nonceKey, nowMs);
  if (seenNonces.size > 10_000) {
    for (const [k, seenAt] of seenNonces.entries()) {
      if (nowMs - seenAt > replayWindowMs * 2) {
        seenNonces.delete(k);
      }
    }
  }
  return checked;
}

/**
 * Async version of `verifySignedDeviceHeaders` backed by a durable/shared store
 * (`getDeviceKey` + atomic `claimReplayNonce`).
 */
export async function verifySignedDeviceRequest({
  headers,
  method,
  path,
  rawBody,
  store,
  requireRegisteredDeviceKeys = true,
  replayWindowMs = 300_000,
  nowMs = Date.now()
}) {
  const keyId = String(headers["x-pulsenet-key-id"] ?? "").trim();
  if (!isValidDeviceKeyId(keyId)) {
    return { ok: false, status: 401, reason: "Missing or malformed X-PulseNet-Key-Id header." };
  }
  const registeredDeviceKeyBytes = await store.getDeviceKey(keyId);
  const checked = validateSignatureAndEnvelope({
    headers,
    method,
    path,
    rawBody,
    registeredDeviceKeyBytes,
    requireRegisteredDeviceKeys,
    replayWindowMs,
    nowMs
  });
  if (!checked.ok) return checked;

  const nonceResult = await store.claimReplayNonce(
    checked.keyId,
    checked.nonce,
    nowMs,
    replayWindowMs * 2
  );
  if (!nonceResult.ok) {
    return { ok: false, status: 409, reason: "Duplicate nonce replay detected." };
  }
  return checked;
}

function validateSignatureAndEnvelope({
  headers,
  method,
  path,
  rawBody,
  registeredDeviceKeyBytes,
  requireRegisteredDeviceKeys,
  replayWindowMs,
  nowMs
}) {
  const keyId = String(headers["x-pulsenet-key-id"] ?? "").trim();
  const tsRaw = String(headers["x-pulsenet-timestamp"] ?? "").trim();
  const nonce = String(headers["x-pulsenet-nonce"] ?? "").trim();
  const bodyShaHeader = String(headers["x-pulsenet-body-sha256"] ?? "").trim().toLowerCase();
  const signature = String(headers["x-pulsenet-signature"] ?? "").trim().toLowerCase();

  if (!isValidDeviceKeyId(keyId)) {
    return { ok: false, status: 401, reason: "Missing or malformed X-PulseNet-Key-Id header." };
  }
  const timestampMs = Number(tsRaw);
  if (!Number.isFinite(timestampMs) || Math.abs(nowMs - timestampMs) > replayWindowMs) {
    return { ok: false, status: 401, reason: "Request timestamp outside allowed replay window." };
  }
  if (!nonce || nonce.length < 8 || nonce.length > 128) {
    return { ok: false, status: 401, reason: "Missing or invalid X-PulseNet-Nonce header." };
  }
  const actualBodySha = sha256Hex(rawBody);
  if (!constantTimeEqualHex(actualBodySha, bodyShaHeader)) {
    return { ok: false, status: 401, reason: "Request body SHA-256 mismatch." };
  }
  if (!/^[a-f0-9]{64}$/.test(signature)) {
    return { ok: false, status: 401, reason: "Malformed HMAC-SHA256 signature header." };
  }
  if (requireRegisteredDeviceKeys && !registeredDeviceKeyBytes) {
    return { ok: false, status: 401, reason: "Device keyId is not registered on the control plane." };
  }
  if (registeredDeviceKeyBytes) {
    const canonical = `${method}|${path}|${timestampMs}|${nonce}|${actualBodySha}`;
    const canonicalHash = sha256Hex(canonical);
    const expectedSig = hmacSha256Hex(`${canonicalHash}|${timestampMs}`, registeredDeviceKeyBytes);
    if (!constantTimeEqualHex(expectedSig, signature)) {
      return { ok: false, status: 401, reason: "HMAC-SHA256 signature verification failed." };
    }
  }
  return { ok: true, keyId, timestampMs, nonce };
}
