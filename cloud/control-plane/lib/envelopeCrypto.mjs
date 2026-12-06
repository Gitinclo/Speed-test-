import crypto from "node:crypto";

export const ENVELOPE_VERSION = "aes-256-gcm-hkdf-v1";
export const HKDF_INFO_TELEMETRY_AEAD = "pulsenet-telemetry-aead-v1";
export const PREFERRED_HYBRID_PQC_GROUPS = ["X25519MLKEM768", "X25519", "P-256", "P-384"];

const IV_LENGTH_BYTES = 12;
const AUTH_TAG_LENGTH_BYTES = 16;
const DERIVED_KEY_LENGTH_BYTES = 32;

/**
 * Derives a domain-separated 256-bit AES-GCM subkey from the 32-byte per-device master secret
 * using RFC 5869 HKDF-SHA256. Bit-for-bit identical to Android `PayloadEnvelopeCipher`.
 */
export function deriveTelemetryAeadKey(masterDeviceKeyBytes, keyId) {
  const keyBuf = Buffer.isBuffer(masterDeviceKeyBytes)
    ? masterDeviceKeyBytes
    : Buffer.from(masterDeviceKeyBytes);
  if (keyBuf.length !== 32) {
    throw new Error("Master device key must be exactly 32 bytes.");
  }
  const salt = Buffer.from(String(keyId ?? "").trim(), "utf8");
  const info = Buffer.from(HKDF_INFO_TELEMETRY_AEAD, "utf8");
  return Buffer.from(crypto.hkdfSync("sha256", keyBuf, salt, info, DERIVED_KEY_LENGTH_BYTES));
}

/**
 * Builds canonical Associated Authenticated Data (AAD) binding ciphertext strictly to
 * device identity, timestamp, replay nonce, HTTP method, and API path.
 */
export function buildTelemetryAad({ keyId, timestampMs, nonce, method, path }) {
  const canonical = `v1|${String(keyId ?? "").trim()}|${Number(timestampMs)}|${String(nonce ?? "").trim()}|${String(method ?? "").trim().toUpperCase()}|${String(path ?? "").trim()}`;
  return Buffer.from(canonical, "utf8");
}

export function encryptTelemetryEnvelope({
  plaintextJson,
  masterDeviceKeyBytes,
  keyId,
  timestampMs,
  nonce,
  method,
  path,
  ivOverride = null
}) {
  const aeadKey = deriveTelemetryAeadKey(masterDeviceKeyBytes, keyId);
  const iv = ivOverride ? Buffer.from(ivOverride) : crypto.randomBytes(IV_LENGTH_BYTES);
  if (iv.length !== IV_LENGTH_BYTES) {
    throw new Error("GCM IV must be 12 bytes.");
  }
  const aad = buildTelemetryAad({ keyId, timestampMs, nonce, method, path });
  const cipher = crypto.createCipheriv("aes-256-gcm", aeadKey, iv, {
    authTagLength: AUTH_TAG_LENGTH_BYTES
  });
  cipher.setAAD(aad);
  const ciphertext = Buffer.concat([
    cipher.update(Buffer.from(String(plaintextJson), "utf8")),
    cipher.final()
  ]);
  const authTag = cipher.getAuthTag();
  return {
    version: ENVELOPE_VERSION,
    ivBase64: iv.toString("base64"),
    ciphertextBase64: ciphertext.toString("base64"),
    authTagBase64: authTag.toString("base64")
  };
}

export function decryptTelemetryEnvelope({
  envelope,
  masterDeviceKeyBytes,
  keyId,
  timestampMs,
  nonce,
  method,
  path
}) {
  if (!envelope || typeof envelope !== "object") {
    return { ok: false, reason: "Missing encryptedEnvelope object." };
  }
  if (envelope.version !== ENVELOPE_VERSION) {
    return { ok: false, reason: `Unsupported envelope version: ${String(envelope.version ?? "")}` };
  }
  if (
    typeof envelope.ivBase64 !== "string" ||
    typeof envelope.ciphertextBase64 !== "string" ||
    typeof envelope.authTagBase64 !== "string"
  ) {
    return { ok: false, reason: "Malformed encryptedEnvelope fields." };
  }

  let iv;
  let ciphertext;
  let authTag;
  try {
    iv = Buffer.from(envelope.ivBase64, "base64");
    ciphertext = Buffer.from(envelope.ciphertextBase64, "base64");
    authTag = Buffer.from(envelope.authTagBase64, "base64");
  } catch {
    return { ok: false, reason: "Invalid base64 encoding in encryptedEnvelope." };
  }

  if (iv.length !== IV_LENGTH_BYTES || authTag.length !== AUTH_TAG_LENGTH_BYTES) {
    return { ok: false, reason: "Invalid AES-256-GCM IV or authentication tag length." };
  }

  try {
    const aeadKey = deriveTelemetryAeadKey(masterDeviceKeyBytes, keyId);
    const aad = buildTelemetryAad({ keyId, timestampMs, nonce, method, path });
    const decipher = crypto.createDecipheriv("aes-256-gcm", aeadKey, iv, {
      authTagLength: AUTH_TAG_LENGTH_BYTES
    });
    decipher.setAAD(aad);
    decipher.setAuthTag(authTag);
    const plaintext = Buffer.concat([decipher.update(ciphertext), decipher.final()]);
    return { ok: true, plaintextJson: plaintext.toString("utf8") };
  } catch {
    return { ok: false, reason: "AES-256-GCM envelope decryption or authentication tag verification failed." };
  }
}

/**
 * Inspects local OpenSSL / Node.js runtime capabilities and advertises PulseNet's
 * hybrid TLS 1.3 + Post-Quantum + AES-256-GCM control-plane security posture.
 */
export function buildCryptoPostureReport({
  region = "asia-south1",
  requirePayloadEncryption = false,
  strictKeyRegistration = true,
  nativeTlsEnabled = false,
  tlsMinVersion = "TLSv1.3",
  tlsEcdhCurves = PREFERRED_HYBRID_PQC_GROUPS.join(":")
} = {}) {
  const opensslCurves = typeof crypto.getCurves === "function" ? crypto.getCurves() : [];
  const runtimeSupportsMlKem = opensslCurves.some((c) => /mlkem|kyber/i.test(c));
  const configuredGroups = String(tlsEcdhCurves)
    .split(":")
    .map((s) => s.trim())
    .filter(Boolean);

  return {
    region: `${region} (Mumbai)`,
    negotiatedTlsPolicy: nativeTlsEnabled
      ? `Native ${tlsMinVersion} (Hybrid PQC prioritized)`
      : "Google Frontend TLS 1.3 + Hybrid PQC Edge Termination (Cloud Run)",
    tlsMinVersion,
    preferredKeyExchangeGroups: configuredGroups.length > 0 ? configuredGroups : PREFERRED_HYBRID_PQC_GROUPS,
    runtimeOpenSslVersion: process.versions.openssl ?? "unknown",
    runtimeNodeVersion: process.versions.node ?? "unknown",
    runtimeOpenSslMlKemAvailable: runtimeSupportsMlKem,
    edgeGoogleFrontendPqcSupported: true,
    payloadEncryption: {
      algorithm: ENVELOPE_VERSION,
      cipher: "AES-256-GCM",
      kdf: "HKDF-SHA256",
      postGroverSecurityBits: 128,
      mode: requirePayloadEncryption ? "strict-required" : "hybrid-with-fallback"
    },
    strictKeyRegistration
  };
}
