import crypto from "node:crypto";

const GOOGLE_JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
const ALLOWED_GOOGLE_ISSUERS = new Set(["https://accounts.google.com", "accounts.google.com"]);

function decodeBase64UrlJson(segment) {
  if (typeof segment !== "string" || !/^[A-Za-z0-9_-]+$/.test(segment)) {
    throw new Error("Malformed JWT base64url segment.");
  }
  const decoded = Buffer.from(segment, "base64url").toString("utf8");
  return JSON.parse(decoded);
}

/**
 * Zero-dependency Google Pub/Sub Push OIDC RS256 JWT verifier using Node.js native crypto.
 */
export class GoogleOidcVerifier {
  constructor({
    expectedAudience,
    expectedEmail = "",
    jwksUrl = GOOGLE_JWKS_URL,
    cacheTtlMs = 3_600_000,
    clockSkewSeconds = 60,
    fetchImpl = globalThis.fetch,
    jwksProvider = null,
    nowProvider = () => Date.now()
  } = {}) {
    this.expectedAudience = String(expectedAudience ?? "").trim();
    this.expectedEmail = String(expectedEmail ?? "").trim().toLowerCase();
    this.jwksUrl = jwksUrl;
    this.cacheTtlMs = cacheTtlMs;
    this.clockSkewSeconds = clockSkewSeconds;
    this.fetchImpl = fetchImpl;
    this.jwksProvider = jwksProvider;
    this.nowProvider = nowProvider;
    this.cachedKeys = new Map();
    this.cacheExpiresAt = 0;
  }

  isConfigured() {
    return this.expectedAudience.length > 0;
  }

  async loadJwks(forceRefresh = false) {
    const now = this.nowProvider();
    if (!forceRefresh && this.cachedKeys.size > 0 && now < this.cacheExpiresAt) {
      return this.cachedKeys;
    }

    let jwksPayload;
    if (typeof this.jwksProvider === "function") {
      jwksPayload = await this.jwksProvider();
    } else {
      const res = await this.fetchImpl(this.jwksUrl, {
        method: "GET",
        headers: { Accept: "application/json" }
      });
      if (!res.ok) {
        throw new Error(`Failed to fetch Google OIDC JWKS (HTTP ${res.status}).`);
      }
      jwksPayload = await res.json();
    }

    const keys = Array.isArray(jwksPayload?.keys) ? jwksPayload.keys : [];
    const nextMap = new Map();
    for (const jwk of keys) {
      if (jwk?.kid && jwk?.kty === "RSA") {
        nextMap.set(String(jwk.kid), jwk);
      }
    }
    this.cachedKeys = nextMap;
    this.cacheExpiresAt = now + this.cacheTtlMs;
    return this.cachedKeys;
  }

  async verifyBearerToken(rawJwt) {
    if (!this.isConfigured()) {
      return { ok: false, status: 503, reason: "OIDC audience is not configured on the server." };
    }
    if (typeof rawJwt !== "string" || rawJwt.trim().length === 0) {
      return { ok: false, status: 401, reason: "Missing Pub/Sub OIDC Bearer token." };
    }
    const parts = rawJwt.trim().split(".");
    if (parts.length !== 3) {
      return { ok: false, status: 401, reason: "Malformed OIDC JWT structure." };
    }

    const [encodedHeader, encodedPayload, encodedSig] = parts;
    let header;
    let payload;
    try {
      header = decodeBase64UrlJson(encodedHeader);
      payload = decodeBase64UrlJson(encodedPayload);
    } catch {
      return { ok: false, status: 401, reason: "Unable to parse OIDC JWT header or payload." };
    }

    if (header?.alg !== "RS256" || !header?.kid) {
      return { ok: false, status: 401, reason: "Unsupported OIDC JWT algorithm or missing kid." };
    }

    if (!ALLOWED_GOOGLE_ISSUERS.has(String(payload?.iss ?? ""))) {
      return { ok: false, status: 401, reason: "Untrusted OIDC token issuer." };
    }

    const aud = payload?.aud;
    const audMatches = Array.isArray(aud)
      ? aud.includes(this.expectedAudience)
      : aud === this.expectedAudience;
    if (!audMatches) {
      return { ok: false, status: 401, reason: "OIDC audience mismatch." };
    }

    const nowSec = Math.floor(this.nowProvider() / 1000);
    const exp = Number(payload?.exp);
    if (!Number.isFinite(exp) || nowSec > exp + this.clockSkewSeconds) {
      return { ok: false, status: 401, reason: "OIDC token has expired." };
    }
    if (payload?.nbf !== undefined) {
      const nbf = Number(payload.nbf);
      if (!Number.isFinite(nbf) || nowSec + this.clockSkewSeconds < nbf) {
        return { ok: false, status: 401, reason: "OIDC token is not yet valid." };
      }
    }

    if (this.expectedEmail) {
      const tokenEmail = String(payload?.email ?? "").trim().toLowerCase();
      if (tokenEmail !== this.expectedEmail || payload?.email_verified !== true) {
        return { ok: false, status: 401, reason: "OIDC push service account email mismatch." };
      }
    }

    let jwk;
    try {
      let keys = await this.loadJwks(false);
      jwk = keys.get(String(header.kid));
      if (!jwk) {
        keys = await this.loadJwks(true);
        jwk = keys.get(String(header.kid));
      }
    } catch (err) {
      return { ok: false, status: 503, reason: err?.message || "OIDC JWKS lookup failed." };
    }

    if (!jwk) {
      return { ok: false, status: 401, reason: "Unknown OIDC signing key id (kid)." };
    }

    try {
      const publicKey = crypto.createPublicKey({ key: jwk, format: "jwk" });
      const signingInput = Buffer.from(`${encodedHeader}.${encodedPayload}`, "ascii");
      const signature = Buffer.from(encodedSig, "base64url");
      const valid = crypto.verify("RSA-SHA256", signingInput, publicKey, signature);
      if (!valid) {
        return { ok: false, status: 401, reason: "OIDC JWT signature verification failed." };
      }
      return {
        ok: true,
        subject: String(payload?.sub ?? ""),
        email: String(payload?.email ?? "")
      };
    } catch {
      return { ok: false, status: 401, reason: "Failed to verify OIDC JWT signature." };
    }
  }
}
