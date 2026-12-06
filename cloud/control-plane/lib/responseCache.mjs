import crypto from "node:crypto";
import zlib from "node:zlib";

export const DEFAULT_CACHE_MAX_ENTRIES = 64;
export const DEFAULT_CACHE_MAX_BYTES = 256 * 1024; // 256 KiB strict ceiling
export const DEFAULT_GZIP_MIN_BYTES = 256;

export function computeEtag(buffer) {
  const digest = crypto.createHash("sha256").update(buffer).digest("base64url").slice(0, 24);
  return `"${digest}"`;
}

export function etagMatches(ifNoneMatchHeader, currentEtag) {
  if (!ifNoneMatchHeader || !currentEtag) return false;
  const raw = String(ifNoneMatchHeader).trim();
  if (raw === "*") return true;
  const normalizedTarget = normalizeEtag(currentEtag);
  return raw
    .split(",")
    .map((part) => normalizeEtag(part))
    .some((candidate) => candidate.length > 0 && candidate === normalizedTarget);
}

function normalizeEtag(value) {
  let s = String(value ?? "").trim();
  if (s.startsWith("W/") || s.startsWith("w/")) {
    s = s.slice(2).trim();
  }
  return s;
}

export function clientAcceptsGzip(acceptEncodingHeader) {
  if (!acceptEncodingHeader) return false;
  const tokens = String(acceptEncodingHeader)
    .toLowerCase()
    .split(",")
    .map((part) => part.trim())
    .filter(Boolean);

  for (const token of tokens) {
    const [encoding, ...params] = token.split(";").map((s) => s.trim());
    if (encoding === "gzip" || encoding === "x-gzip") {
      const qParam = params.find((p) => p.startsWith("q="));
      if (!qParam) return true;
      const qVal = Number(qParam.slice(2));
      return Number.isFinite(qVal) && qVal > 0;
    }
  }
  return false;
}

/**
 * Memory-bounded LRU response cache for read-only public metadata/diagnostics routes.
 * Pre-computes strong SHA-256 ETags and lazily caches gzip buffers while enforcing a
 * strict byte and entry ceiling to match PulseNet's low-memory single-core posture.
 */
export class BoundedResponseCache {
  constructor({
    maxEntries = DEFAULT_CACHE_MAX_ENTRIES,
    maxBytes = DEFAULT_CACHE_MAX_BYTES,
    gzipMinBytes = DEFAULT_GZIP_MIN_BYTES
  } = {}) {
    this.maxEntries = Math.max(1, Number(maxEntries) || DEFAULT_CACHE_MAX_ENTRIES);
    this.maxBytes = Math.max(1_024, Number(maxBytes) || DEFAULT_CACHE_MAX_BYTES);
    this.gzipMinBytes = Math.max(64, Number(gzipMinBytes) || DEFAULT_GZIP_MIN_BYTES);
    this.entries = new Map(); // key -> { raw, gzip, etag, expiresAtMs, byteSize }
    this.currentBytes = 0;

    this.hits = 0;
    this.misses = 0;
    this.notModified304Count = 0;
    this.evictions = 0;
    this.bytesSavedByGzip = 0;
    this.bytesSavedBy304 = 0;
  }

  getOrCompute(key, nowMs, ttlMs, payloadBuilder) {
    const existing = this.entries.get(key);
    if (existing && existing.expiresAtMs > nowMs) {
      // Refresh LRU recency
      this.entries.delete(key);
      this.entries.set(key, existing);
      this.hits += 1;
      return { entry: existing, cacheStatus: "HIT" };
    }
    if (existing) {
      this._deleteKey(key);
    }

    this.misses += 1;
    const payload = payloadBuilder();
    const raw = Buffer.from(JSON.stringify(payload), "utf8");
    const etag = computeEtag(raw);
    const gzip =
      raw.byteLength >= this.gzipMinBytes
        ? (() => {
            const compressed = zlib.gzipSync(raw, { level: zlib.constants.Z_BEST_SPEED });
            return compressed.byteLength < raw.byteLength ? compressed : null;
          })()
        : null;

    const byteSize = raw.byteLength + (gzip ? gzip.byteLength : 0);
    const entry = {
      raw,
      gzip,
      etag,
      expiresAtMs: nowMs + Math.max(1_000, ttlMs),
      byteSize
    };

    if (byteSize <= this.maxBytes) {
      this._evictToFit(byteSize);
      this.entries.set(key, entry);
      this.currentBytes += byteSize;
    }

    return { entry, cacheStatus: "MISS" };
  }

  record304(savedBytes) {
    this.notModified304Count += 1;
    this.bytesSavedBy304 += Math.max(0, Number(savedBytes) || 0);
  }

  recordGzipSavings(rawBytes, compressedBytes) {
    const delta = Math.max(0, (Number(rawBytes) || 0) - (Number(compressedBytes) || 0));
    this.bytesSavedByGzip += delta;
  }

  clear() {
    this.entries.clear();
    this.currentBytes = 0;
  }

  stats() {
    const totalLookups = this.hits + this.misses;
    return {
      entries: this.entries.size,
      maxEntries: this.maxEntries,
      currentBytes: this.currentBytes,
      maxBytes: this.maxBytes,
      hits: this.hits,
      misses: this.misses,
      hitRatio: totalLookups > 0 ? Number((this.hits / totalLookups).toFixed(4)) : 0,
      notModified304Count: this.notModified304Count,
      evictions: this.evictions,
      bytesSavedByGzip: this.bytesSavedByGzip,
      bytesSavedBy304: this.bytesSavedBy304
    };
  }

  _deleteKey(key) {
    const entry = this.entries.get(key);
    if (!entry) return;
    this.entries.delete(key);
    this.currentBytes = Math.max(0, this.currentBytes - entry.byteSize);
  }

  _evictToFit(incomingBytes) {
    while (
      this.entries.size > 0 &&
      (this.entries.size >= this.maxEntries || this.currentBytes + incomingBytes > this.maxBytes)
    ) {
      const oldestKey = this.entries.keys().next().value;
      if (oldestKey === undefined) break;
      this._deleteKey(oldestKey);
      this.evictions += 1;
    }
  }
}

export function buildEdgeDiagnosticsProfile({
  region,
  storageBackend,
  nativeTlsEnabled,
  cacheTtlSeconds = 30
}) {
  return {
    service: "pulsenet-control-plane",
    region,
    storageBackend,
    protocolCapabilities: {
      http2Supported: true,
      http3EdgeRecommended: true,
      altSvcHint: 'h3=":443"; ma=86400',
      nativeTlsEnabled: Boolean(nativeTlsEnabled),
      compressionSupported: ["gzip", "identity"],
      conditionalCaching: ["ETag", "If-None-Match", "304 Not Modified"]
    },
    cachingPolicy: {
      publicMetadataTtlSeconds: cacheTtlSeconds,
      staleWhileRevalidateSeconds: cacheTtlSeconds * 2,
      telemetryPrivacyCacheControl: "private, no-cache",
      compressEncryptedEnvelopes: false
    },
    speedTestEdgeRouting: "Cloudflare Edge ($0 Origin Egress)"
  };
}
