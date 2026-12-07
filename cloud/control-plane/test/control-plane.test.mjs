import test from "node:test";
import assert from "node:assert/strict";
import crypto from "node:crypto";
import { createControlPlaneServer } from "../server.mjs";
import { FirestoreRestControlPlaneStore } from "../lib/firestoreStore.mjs";
import { ControlPlaneStore } from "../lib/store.mjs";
import { createStructuredLogger } from "../lib/logger.mjs";
import { assertSafePublicHttpsUrl, hmacSha256Hex, sha256Hex } from "../lib/security.mjs";

async function startTestServer(options = {}) {
  const ctx = createControlPlaneServer({ silentLogs: true, ...options });
  await new Promise((resolve) => ctx.server.listen(0, "127.0.0.1", resolve));
  const { port } = ctx.server.address();
  return {
    ...ctx,
    baseUrl: `http://127.0.0.1:${port}`,
    close: () => new Promise((resolve) => ctx.server.close(resolve))
  };
}

function buildSignedHeaders({ method, path, rawBody, keyId, keyBytes, timestampMs, nonce }) {
  const bodySha = sha256Hex(rawBody);
  const canonical = `${method}|${path}|${timestampMs}|${nonce}|${bodySha}`;
  const canonicalHash = sha256Hex(canonical);
  const signature = hmacSha256Hex(`${canonicalHash}|${timestampMs}`, keyBytes);
  return {
    "Content-Type": "application/json",
    "X-PulseNet-Key-Id": keyId,
    "X-PulseNet-Timestamp": String(timestampMs),
    "X-PulseNet-Nonce": nonce,
    "X-PulseNet-Body-Sha256": bodySha,
    "X-PulseNet-Signature": signature
  };
}

function signRs256Jwt({ privateKey, kid, payload }) {
  const headerB64 = Buffer.from(JSON.stringify({ alg: "RS256", typ: "JWT", kid })).toString("base64url");
  const payloadB64 = Buffer.from(JSON.stringify(payload)).toString("base64url");
  const signingInput = Buffer.from(`${headerB64}.${payloadB64}`, "ascii");
  const sig = crypto.sign("RSA-SHA256", signingInput, privateKey).toString("base64url");
  return `${headerB64}.${payloadB64}.${sig}`;
}

function createMockFirestoreBackend() {
  const docs = new Map(); // path -> doc object
  let failNext = false;

  const fetchImpl = async (url, init = {}) => {
    if (failNext) {
      failNext = false;
      return { status: 503, ok: false, async json() { return { error: { code: 503 } }; } };
    }
    const parsed = new URL(url);
    const method = (init.method ?? "GET").toUpperCase();

    if (method === "POST" && parsed.pathname.endsWith(":runQuery")) {
      const q = JSON.parse(init.body).structuredQuery;
      const collectionId = q.from[0].collectionId;
      const filters = q.where.compositeFilter.filters;
      const targetDevice = filters[0].fieldFilter.value.stringValue;
      const sinceMs = Number(filters[1].fieldFilter.value.integerValue);
      const limit = Number(q.limit ?? 50);

      const prefix = `/v1/projects/pulsenet-test/databases/(default)/documents/${collectionId}/`;
      const matched = [];
      for (const [key, doc] of docs.entries()) {
        if (!key.startsWith(prefix)) continue;
        const f = doc.fields;
        if (
          f?.deviceKeyId?.stringValue === targetDevice &&
          Number(f?.recordTimestampMillis?.integerValue ?? 0) > sinceMs
        ) {
          matched.push({ document: doc });
        }
      }
      matched.sort(
        (a, b) =>
          Number(a.document.fields.recordTimestampMillis.integerValue) -
          Number(b.document.fields.recordTimestampMillis.integerValue)
      );
      return { status: 200, ok: true, async json() { return matched.slice(0, limit); } };
    }

    if (method === "POST") {
      const docId = parsed.searchParams.get("documentId");
      const fullPath = `${parsed.pathname}/${encodeURIComponent(docId)}`;
      if (docs.has(fullPath)) {
        return { status: 409, ok: false, async json() { return { error: { code: 409 } }; } };
      }
      const doc = JSON.parse(init.body);
      docs.set(fullPath, doc);
      return { status: 200, ok: true, async json() { return doc; } };
    }

    if (method === "PATCH") {
      const doc = JSON.parse(init.body);
      docs.set(parsed.pathname, doc);
      return { status: 200, ok: true, async json() { return doc; } };
    }

    if (method === "GET") {
      if (!docs.has(parsed.pathname)) {
        return { status: 404, ok: false, async json() { return { error: { code: 404 } }; } };
      }
      return { status: 200, ok: true, async json() { return docs.get(parsed.pathname); } };
    }

    return { status: 405, ok: false, async json() { return {}; } };
  };

  return {
    fetchImpl,
    docs,
    triggerNextFailure() {
      failNext = true;
    }
  };
}

test("assertSafePublicHttpsUrl blocks HTTP, loopback, RFC1918, CGNAT, and metadata hosts", () => {
  assert.equal(assertSafePublicHttpsUrl("http://example.com").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://127.0.0.1/hook").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://169.254.169.254/latest").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://10.0.0.5/api").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://100.64.0.1/api").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://metadata.google.internal").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://pulsenet-api-asia-south1.run.app").ok, true);
});

test("fail-closed startup aborts in production when required secrets are missing", () => {
  assert.throws(
    () => createControlPlaneServer({ strictStartupConfig: true }),
    /Fail-closed startup aborted/
  );

  const ok = createControlPlaneServer({
    strictStartupConfig: true,
    billingSigningSecret: "0123456789abcdef0123456789abcdef",
    deviceProvisionToken: "provision-secret-token-12345",
    oidcAudience: "https://pulsenet-control-plane.run.app/v1/billing/rtdn",
    silentLogs: true
  });
  assert.equal(ok.rtdnAuthMode, "google-oidc-jwt");
});

test("telemetry sync enforces HMAC, redacts PII, deduplicates records, and blocks nonce replay", async () => {
  const keyId = "devkey123456";
  const keyBytes = Buffer.alloc(32, 0x33);
  const srv = await startTestServer({
    registeredDeviceKeys: new Map([[keyId, keyBytes]]),
    maxWindowRequests: 5
  });

  try {
    const rawBody = JSON.stringify({
      deviceKeyId: keyId,
      records: [
        {
          recordTimestampMillis: 1733300001000,
          downloadMbps: 420.5,
          uploadMbps: 210.1,
          pingMs: 12.4,
          jitterMs: 1.5,
          networkType: "Wi-Fi",
          redactedNetworkLabel: "admin@example.com 192.168.1.10",
          serverRegion: "ASIA_SOUTH",
          dataUsedMb: 84.0
        }
      ]
    });

    const ts = Date.now();
    const headers = buildSignedHeaders({
      method: "POST",
      path: "/v1/sync/telemetry",
      rawBody,
      keyId,
      keyBytes,
      timestampMs: ts,
      nonce: "nonce-unique-0001"
    });

    const resp1 = await fetch(`${srv.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers,
      body: rawBody
    });
    assert.equal(resp1.status, 200);
    const json1 = await resp1.json();
    assert.equal(json1.acceptedCount, 1);
    assert.equal(json1.deduplicatedCount, 0);

    // Nonce replay must be rejected with 409
    const replay = await fetch(`${srv.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers,
      body: rawBody
    });
    assert.equal(replay.status, 409);

    // Stored record must have PII scrubbed
    const stored = await srv.store.queryTelemetrySince(keyId, 0, 10);
    assert.equal(stored.length, 1);
    assert.ok(!stored[0].redactedNetworkLabel.includes("admin@example.com"));
    assert.ok(!stored[0].redactedNetworkLabel.includes("192.168.1.10"));
  } finally {
    await srv.close();
  }
});

test("POST/GET /v1/sync/telemetry supports AES-256-GCM HKDF envelopes, rejects tampered/AAD-mismatched ciphertexts, and enforces strict mode", async () => {
  const {
    ENVELOPE_VERSION,
    encryptTelemetryEnvelope,
    decryptTelemetryEnvelope
  } = await import("../lib/envelopeCrypto.mjs");

  const deviceKey = Buffer.alloc(32, 0x42);
  const keyId = sha256Hex(deviceKey).slice(0, 12);
  const srv = await startTestServer({
    requireRegisteredDeviceKeys: true,
    requirePayloadEncryption: true,
    registeredDeviceKeys: new Map([[keyId, deviceKey]])
  });

  try {
    const now = Date.now();
    const path = "/v1/sync/telemetry";

    // 1. Plaintext POST must be rejected when PULSENET_REQUIRE_PAYLOAD_ENCRYPTION=true
    const plaintextNonce = "nonce_plain_001";
    const plaintextBody = JSON.stringify({
      deviceKeyId: keyId,
      clientTimestampMillis: now,
      idempotencyNonce: plaintextNonce,
      records: [
        {
          recordTimestampMillis: now - 1_000,
          downloadMbps: 300.5,
          uploadMbps: 120.2,
          pingMs: 11.4,
          jitterMs: 1.2,
          networkType: "WIFI",
          redactedNetworkLabel: "Wi-Fi (Redacted)",
          serverRegion: "BOM",
          dataUsedMb: 42.0
        }
      ]
    });
    const plainResp = await fetch(`${srv.baseUrl}${path}`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path,
        rawBody: plaintextBody,
        keyId,
        keyBytes: deviceKey,
        timestampMs: now,
        nonce: plaintextNonce
      }),
      body: plaintextBody
    });
    assert.equal(plainResp.status, 400);

    // 2. Valid AES-256-GCM encrypted envelope succeeds
    const encNonce = "nonce_aead_001";
    const records = [
      {
        recordTimestampMillis: now - 500,
        downloadMbps: 615.8,
        uploadMbps: 240.4,
        pingMs: 8.9,
        jitterMs: 0.9,
        networkType: "WIFI",
        redactedNetworkLabel: "HomeFiber",
        serverRegion: "BOM",
        dataUsedMb: 64.0
      }
    ];
    const envelope = encryptTelemetryEnvelope({
      plaintextJson: JSON.stringify(records),
      masterDeviceKeyBytes: deviceKey,
      keyId,
      timestampMs: now,
      nonce: encNonce,
      method: "POST",
      path
    });
    const encBody = JSON.stringify({
      deviceKeyId: keyId,
      clientTimestampMillis: now,
      idempotencyNonce: encNonce,
      records: [],
      encryptedEnvelope: envelope
    });
    const encResp = await fetch(`${srv.baseUrl}${path}`, {
      method: "POST",
      headers: {
        "X-PulseNet-Payload-Encryption": ENVELOPE_VERSION,
        ...buildSignedHeaders({
          method: "POST",
          path,
          rawBody: encBody,
          keyId,
          keyBytes: deviceKey,
          timestampMs: now,
          nonce: encNonce
        })
      },
      body: encBody
    });
    assert.equal(encResp.status, 200);
    const encResult = await encResp.json();
    assert.equal(encResult.acceptedCount, 1);
    assert.equal(encResult.payloadEncrypted, true);

    // 3. Replaying valid envelope with different nonce (AAD mismatch) must fail closed
    const wrongNonce = "nonce_aead_002";
    const mismatchBody = JSON.stringify({
      deviceKeyId: keyId,
      clientTimestampMillis: now,
      idempotencyNonce: wrongNonce,
      records: [],
      encryptedEnvelope: envelope
    });
    const mismatchResp = await fetch(`${srv.baseUrl}${path}`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path,
        rawBody: mismatchBody,
        keyId,
        keyBytes: deviceKey,
        timestampMs: now,
        nonce: wrongNonce
      }),
      body: mismatchBody
    });
    assert.equal(mismatchResp.status, 400);

    // 4. GET /v1/sync/telemetry with X-PulseNet-Accept-Encryption returns decryptable AES-256-GCM envelope
    const getNonce = "nonce_get_aead_001";
    const getResp = await fetch(`${srv.baseUrl}${path}?since=0&limit=10`, {
      method: "GET",
      headers: {
        "X-PulseNet-Accept-Encryption": ENVELOPE_VERSION,
        ...buildSignedHeaders({
          method: "GET",
          path,
          rawBody: "",
          keyId,
          keyBytes: deviceKey,
          timestampMs: now,
          nonce: getNonce
        })
      }
    });
    assert.equal(getResp.status, 200);
    const getPayload = await getResp.json();
    assert.equal(getPayload.payloadEncrypted, true);
    assert.equal(getPayload.records.length, 0);
    assert.equal(getPayload.encryptedEnvelope.version, ENVELOPE_VERSION);

    const decrypted = decryptTelemetryEnvelope({
      envelope: getPayload.encryptedEnvelope,
      masterDeviceKeyBytes: deviceKey,
      keyId,
      timestampMs: now,
      nonce: getNonce,
      method: "GET",
      path
    });
    assert.equal(decrypted.ok, true);
    const parsedRecords = JSON.parse(decrypted.plaintextJson);
    assert.equal(parsedRecords.length, 1);
    assert.equal(parsedRecords[0].downloadMbps, 615.8);
  } finally {
    await srv.close();
  }
});

test("GET /v1/security/crypto-posture advertises hybrid TLS 1.3 PQC posture and security headers", async () => {
  const srv = await startTestServer({
    requirePayloadEncryption: false
  });
  try {
    const resp = await fetch(`${srv.baseUrl}/v1/security/crypto-posture`);
    assert.equal(resp.status, 200);
    assert.match(resp.headers.get("strict-transport-security") ?? "", /max-age=63072000/);
    assert.match(resp.headers.get("x-pulsenet-crypto-policy") ?? "", /tls1\.3-hybrid-pqc/);

    const posture = await resp.json();
    assert.equal(posture.tlsMinVersion, "TLSv1.3");
    assert.ok(posture.preferredKeyExchangeGroups.includes("X25519MLKEM768"));
    assert.equal(posture.payloadEncryption.cipher, "AES-256-GCM");
    assert.equal(posture.payloadEncryption.kdf, "HKDF-SHA256");
    assert.equal(posture.payloadEncryption.postGroverSecurityBits, 128);
    assert.equal(posture.payloadEncryption.mode, "hybrid-with-fallback");
  } finally {
    await srv.close();
  }
});


test("Play RTDN webhook enforces bearer auth, validates packageName & SKU, deduplicates messageId, and backs /v1/billing/verify", async () => {
  const rtdnToken = "test-rtdn-secret-token";
  const keyId = "devkey999888";
  const keyBytes = Buffer.alloc(32, 0x55);
  const srv = await startTestServer({
    rtdnWebhookToken: rtdnToken,
    registeredDeviceKeys: new Map([[keyId, keyBytes]])
  });

  try {
    const purchaseToken = "play-token-xyz-987654";
    const makeEnvelope = (overrides = {}, messageId = "pubsub-msg-001") =>
      JSON.stringify({
        message: {
          messageId,
          data: Buffer.from(
            JSON.stringify({
              packageName: "com.aistudio.pulsenet.kxwrmq",
              eventTimeMillis: 1733300050000,
              subscriptionNotification: {
                notificationType: 4, // PURCHASED -> ACTIVE
                purchaseToken,
                subscriptionId: "pulsenet_pro_annual",
                expiryTimeMillis: 1764836050000
              },
              ...overrides
            })
          ).toString("base64")
        }
      });

    // Unauthorized request must fail
    const unauth = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: makeEnvelope()
    });
    assert.equal(unauth.status, 401);

    // Wrong Android packageName must be rejected (400)
    const wrongPkg = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${rtdnToken}` },
      body: makeEnvelope({ packageName: "com.attacker.spoof" }, "pubsub-msg-badpkg")
    });
    assert.equal(wrongPkg.status, 400);

    // Unrecognized subscription SKU must be rejected (400)
    const wrongSku = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${rtdnToken}` },
      body: makeEnvelope(
        {
          subscriptionNotification: {
            notificationType: 4,
            purchaseToken,
            subscriptionId: "unknown_sku_free_hack"
          }
        },
        "pubsub-msg-badsku"
      )
    });
    assert.equal(wrongSku.status, 400);

    // Authorized RTDN applies ACTIVE entitlement
    const okRtdn = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${rtdnToken}`
      },
      body: makeEnvelope()
    });
    assert.equal(okRtdn.status, 200);
    const rtdnJson = await okRtdn.json();
    assert.equal(rtdnJson.applied, true);
    assert.equal(rtdnJson.entitlement.authoritativeStatus, "ACTIVE");

    // Duplicate messageId delivery is ignored idempotently
    const dupRtdn = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${rtdnToken}`
      },
      body: makeEnvelope()
    });
    assert.equal(dupRtdn.status, 200);
    const dupJson = await dupRtdn.json();
    assert.equal(dupJson.applied, false);
    assert.equal(dupJson.duplicate, true);

    // Verify endpoint returns HMAC-signed authoritative ACTIVE decision
    const tokenHash = `tok#${sha256Hex(purchaseToken).slice(0, 12)}`;
    const verifyBody = JSON.stringify({
      deviceKeyId: keyId,
      packageName: "com.aistudio.pulsenet.kxwrmq",
      currentTier: "FREE",
      currentStatus: "FREE",
      purchaseTokenHash: tokenHash
    });
    const verifyHeaders = buildSignedHeaders({
      method: "POST",
      path: "/v1/billing/verify",
      rawBody: verifyBody,
      keyId,
      keyBytes,
      timestampMs: Date.now(),
      nonce: "nonce-verify-0001"
    });
    const verifyResp = await fetch(`${srv.baseUrl}/v1/billing/verify`, {
      method: "POST",
      headers: verifyHeaders,
      body: verifyBody
    });
    assert.equal(verifyResp.status, 200);
    const verifyJson = await verifyResp.json();
    assert.equal(verifyJson.verified, true);
    assert.equal(verifyJson.authoritativeTier, "PRO_ANNUAL");
    assert.equal(verifyJson.authoritativeStatus, "ACTIVE");
    assert.match(verifyJson.serverSignatureHex, /^[a-f0-9]{64}$/);
  } finally {
    await srv.close();
  }
});

test("POST /v1/billing/rtdn verifies Google Pub/Sub RS256 OIDC JWT (valid, expired, wrong aud, wrong email, tampered)", async () => {
  const { privateKey, publicKey } = crypto.generateKeyPairSync("rsa", { modulusLength: 2048 });
  const publicJwk = { ...publicKey.export({ format: "jwk" }), kid: "google-test-kid-1", use: "sig", alg: "RS256" };
  const expectedAudience = "https://pulsenet-control-plane-asia-south1.run.app/v1/billing/rtdn";
  const expectedEmail = "pulsenet-rtdn-push@pulsenet-prod.iam.gserviceaccount.com";
  const fixedNowMs = 1_765_000_000_000;
  const fixedNowSec = Math.floor(fixedNowMs / 1000);

  const srv = await startTestServer({
    oidcAudience: expectedAudience,
    oidcEmail: expectedEmail,
    jwksProvider: async () => ({ keys: [publicJwk] }),
    nowProvider: () => fixedNowMs
  });

  try {
    const envelope = JSON.stringify({
      message: {
        messageId: "oidc-msg-001",
        data: Buffer.from(
          JSON.stringify({
            packageName: "com.aistudio.pulsenet.kxwrmq",
            eventTimeMillis: fixedNowMs,
            subscriptionNotification: {
              notificationType: 2, // RENEWED -> ACTIVE
              purchaseToken: "oidc-play-token-123",
              subscriptionId: "pulsenet_pro_monthly"
            }
          })
        ).toString("base64")
      }
    });

    // Wrong audience -> 401
    const wrongAudJwt = signRs256Jwt({
      privateKey,
      kid: "google-test-kid-1",
      payload: {
        iss: "https://accounts.google.com",
        aud: "https://other.example/rtdn",
        exp: fixedNowSec + 300,
        email: expectedEmail,
        email_verified: true
      }
    });
    const resWrongAud = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${wrongAudJwt}` },
      body: envelope
    });
    assert.equal(resWrongAud.status, 401);

    // Expired JWT -> 401
    const expiredJwt = signRs256Jwt({
      privateKey,
      kid: "google-test-kid-1",
      payload: {
        iss: "https://accounts.google.com",
        aud: expectedAudience,
        exp: fixedNowSec - 600,
        email: expectedEmail,
        email_verified: true
      }
    });
    const resExpired = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${expiredJwt}` },
      body: envelope
    });
    assert.equal(resExpired.status, 401);

    // Wrong email -> 401
    const wrongEmailJwt = signRs256Jwt({
      privateKey,
      kid: "google-test-kid-1",
      payload: {
        iss: "https://accounts.google.com",
        aud: expectedAudience,
        exp: fixedNowSec + 300,
        email: "attacker@other-project.iam.gserviceaccount.com",
        email_verified: true
      }
    });
    const resWrongEmail = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${wrongEmailJwt}` },
      body: envelope
    });
    assert.equal(resWrongEmail.status, 401);

    // Valid RS256 OIDC JWT -> 200 OK
    const validJwt = signRs256Jwt({
      privateKey,
      kid: "google-test-kid-1",
      payload: {
        iss: "https://accounts.google.com",
        aud: expectedAudience,
        exp: fixedNowSec + 300,
        sub: "100200300",
        email: expectedEmail,
        email_verified: true
      }
    });

    // Tampered signature -> 401
    const tamperedJwt = `${validJwt.slice(0, -4)}AAAA`;
    const resTampered = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${tamperedJwt}` },
      body: envelope
    });
    assert.equal(resTampered.status, 401);

    const resOk = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${validJwt}` },
      body: envelope
    });
    assert.equal(resOk.status, 200);
    const bodyOk = await resOk.json();
    assert.equal(bodyOk.applied, true);
    assert.equal(bodyOk.entitlement.authoritativeTier, "PRO_MONTHLY");
  } finally {
    await srv.close();
  }
});

test("strict mode rejects unregistered keys, supports bearer-protected /v1/devices/register, and enforces HMAC on GET /v1/sync/telemetry", async () => {
  const provisionToken = "provision-secret-token-001";
  const keyId = "device_alpha_001";
  const keyBytes = Buffer.alloc(32, 0x7a);
  const srv = await startTestServer({
    deviceProvisionToken: provisionToken,
    maxWindowRequests: 10
  });

  try {
    assert.equal(srv.requireRegisteredDeviceKeys, true);

    const payload = JSON.stringify({
      deviceKeyId: keyId,
      records: [
        {
          recordTimestampMillis: 1733300100000,
          downloadMbps: 185.4,
          uploadMbps: 92.2,
          pingMs: 16.1,
          jitterMs: 2.3,
          networkType: "5G",
          redactedNetworkLabel: "5G NR",
          serverRegion: "BOM",
          dataUsedMb: 42.5
        }
      ]
    });

    // 1. Unregistered key must be rejected with 401 in strict mode
    const unregResp = await fetch(`${srv.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/sync/telemetry",
        rawBody: payload,
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "nonce-unreg-0001"
      }),
      body: payload
    });
    assert.equal(unregResp.status, 401);

    // 2. Device registration rejects missing/wrong bearer token and invalid key lengths
    const badAuthReg = await fetch(`${srv.baseUrl}/v1/devices/register`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: "Bearer wrong-token" },
      body: JSON.stringify({ keyId, deviceKeyBase64: keyBytes.toString("base64") })
    });
    assert.equal(badAuthReg.status, 401);

    const shortKeyReg = await fetch(`${srv.baseUrl}/v1/devices/register`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${provisionToken}` },
      body: JSON.stringify({ keyId, deviceKeyBase64: Buffer.alloc(16, 1).toString("base64") })
    });
    assert.equal(shortKeyReg.status, 400);

    // 3. Authorized provisioning registers the 256-bit key
    const okReg = await fetch(`${srv.baseUrl}/v1/devices/register`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${provisionToken}` },
      body: JSON.stringify({ keyId, deviceKeyBase64: keyBytes.toString("base64") })
    });
    assert.equal(okReg.status, 201);
    const regJson = await okReg.json();
    assert.equal(regJson.registered, true);
    assert.equal(regJson.keyLengthBytes, 32);

    // 4. Signed POST succeeds after registration
    const postResp = await fetch(`${srv.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/sync/telemetry",
        rawBody: payload,
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "nonce-reg-post-0001"
      }),
      body: payload
    });
    assert.equal(postResp.status, 200);

    // 5. Unsigned GET /v1/sync/telemetry with only X-PulseNet-Key-Id is blocked (401)
    const unsignedGet = await fetch(`${srv.baseUrl}/v1/sync/telemetry`, {
      method: "GET",
      headers: { "X-PulseNet-Key-Id": keyId }
    });
    assert.equal(unsignedGet.status, 401);

    // 6. GET /v1/sync/telemetry with wrong HMAC key is blocked (401)
    const forgedGet = await fetch(`${srv.baseUrl}/v1/sync/telemetry`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path: "/v1/sync/telemetry",
        rawBody: "",
        keyId,
        keyBytes: Buffer.alloc(32, 0x99),
        timestampMs: Date.now(),
        nonce: "nonce-forged-get-0001"
      })
    });
    assert.equal(forgedGet.status, 401);

    // 7. Properly signed GET /v1/sync/telemetry succeeds (200) and returns synced record
    const signedGet = await fetch(`${srv.baseUrl}/v1/sync/telemetry?since=0&limit=10`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path: "/v1/sync/telemetry",
        rawBody: "",
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "nonce-signed-get-0001"
      })
    });
    assert.equal(signedGet.status, 200);
    const getJson = await signedGet.json();
    assert.equal(getJson.records.length, 1);
    assert.equal(getJson.records[0].downloadMbps, 185.4);
  } finally {
    await srv.close();
  }
});

test("FirestoreRestControlPlaneStore shares keys, telemetry, entitlements, and atomic replay nonces across two Cloud Run replicas", async () => {
  const backend = createMockFirestoreBackend();
  const provisionToken = "multi-replica-provision-secret";
  const rtdnToken = "multi-replica-rtdn-secret";
  const sharedBillingSecret = "abcdef0123456789abcdef0123456789";

  const makeReplicaStore = () =>
    new FirestoreRestControlPlaneStore({
      projectId: "pulsenet-test",
      collectionPrefix: "pulsenet",
      tokenProvider: async () => "mock-gcp-metadata-token",
      fetchImpl: backend.fetchImpl
    });

  const loggedLines = [];
  const logger = createStructuredLogger({
    service: "pulsenet-test",
    sink: (line) => loggedLines.push(line)
  });

  const replicaA = await startTestServer({
    store: makeReplicaStore(),
    deviceProvisionToken: provisionToken,
    rtdnWebhookToken: rtdnToken,
    billingSigningSecret: sharedBillingSecret,
    logger
  });
  const replicaB = await startTestServer({
    store: makeReplicaStore(),
    deviceProvisionToken: provisionToken,
    rtdnWebhookToken: rtdnToken,
    billingSigningSecret: sharedBillingSecret,
    logger
  });

  try {
    const health = await (await fetch(`${replicaA.baseUrl}/healthz`)).json();
    assert.equal(health.storageBackend, "firestore-rest");

    const keyId = "replica_device_01";
    const keyBytes = Buffer.alloc(32, 0x4b);

    // Register key on Replica A
    const reg = await fetch(`${replicaA.baseUrl}/v1/devices/register`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${provisionToken}` },
      body: JSON.stringify({ keyId, deviceKeyBase64: keyBytes.toString("base64") })
    });
    assert.equal(reg.status, 201);

    // Upload telemetry to Replica B using key registered on Replica A
    const syncBody = JSON.stringify({
      deviceKeyId: keyId,
      records: [
        {
          recordTimestampMillis: 1733300500000,
          downloadMbps: 512.8,
          uploadMbps: 245.6,
          pingMs: 9.2,
          jitterMs: 0.9,
          networkType: "Wi-Fi",
          redactedNetworkLabel: "Fiber_Office",
          serverRegion: "BOM",
          dataUsedMb: 92.4
        }
      ]
    });
    const sharedSyncHeaders = buildSignedHeaders({
      method: "POST",
      path: "/v1/sync/telemetry",
      rawBody: syncBody,
      keyId,
      keyBytes,
      timestampMs: Date.now(),
      nonce: "cross-replica-nonce-001"
    });
    const syncResp = await fetch(`${replicaB.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers: sharedSyncHeaders,
      body: syncBody
    });
    assert.equal(syncResp.status, 200);
    assert.equal((await syncResp.json()).acceptedCount, 1);

    // Replaying the exact same signed request against Replica A must be blocked with 409!
    const crossReplicaReplay = await fetch(`${replicaA.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers: sharedSyncHeaders,
      body: syncBody
    });
    assert.equal(crossReplicaReplay.status, 409);

    // Query telemetry from Replica A -> sees record written on Replica B
    const readResp = await fetch(`${replicaA.baseUrl}/v1/sync/telemetry?since=0&limit=10`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path: "/v1/sync/telemetry",
        rawBody: "",
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "cross-replica-read-001"
      })
    });
    assert.equal(readResp.status, 200);
    const readJson = await readResp.json();
    assert.equal(readJson.records.length, 1);
    assert.equal(readJson.records[0].downloadMbps, 512.8);

    // Ingest RTDN on Replica A, verify on Replica B, and confirm duplicate RTDN ignored on Replica B
    const rtdnEnvelope = JSON.stringify({
      message: {
        messageId: "rtdn-replica-msg-1",
        data: Buffer.from(
          JSON.stringify({
            packageName: "com.aistudio.pulsenet.kxwrmq",
            eventTimeMillis: 1733300600000,
            subscriptionNotification: {
              notificationType: 4,
              purchaseToken: "multi-replica-play-token",
              subscriptionId: "pulsenet_pro_annual"
            }
          })
        ).toString("base64")
      }
    });
    const rtdnA = await fetch(`${replicaA.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${rtdnToken}` },
      body: rtdnEnvelope
    });
    assert.equal(rtdnA.status, 200);
    assert.equal((await rtdnA.json()).applied, true);

    const dupB = await fetch(`${replicaB.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${rtdnToken}` },
      body: rtdnEnvelope
    });
    assert.equal(dupB.status, 200);
    assert.equal((await dupB.json()).duplicate, true);

    const verifyBody = JSON.stringify({
      deviceKeyId: keyId,
      purchaseTokenHash: `tok#${sha256Hex("multi-replica-play-token").slice(0, 12)}`
    });
    const verifyB = await fetch(`${replicaB.baseUrl}/v1/billing/verify`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/billing/verify",
        rawBody: verifyBody,
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "replica-b-verify-001"
      }),
      body: verifyBody
    });
    assert.equal(verifyB.status, 200);
    const verifyJson = await verifyB.json();
    assert.equal(verifyJson.verified, true);
    assert.equal(verifyJson.authoritativeTier, "PRO_ANNUAL");

    // Firestore 503 outage returns controlled 500 and emits structured JSON error log
    backend.triggerNextFailure();
    const outageResp = await fetch(`${replicaA.baseUrl}/v1/sync/telemetry?since=0&limit=10`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path: "/v1/sync/telemetry",
        rawBody: "",
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "outage-read-001"
      })
    });
    assert.equal(outageResp.status, 500);
    assert.ok(loggedLines.some((l) => l.includes("control_plane_unhandled_error")));
  } finally {
    await replicaA.close();
    await replicaB.close();
  }
});

test("enforces concurrent rate limits, time-window reset, replay-window expiry, and per-record complexity caps", async () => {
  const keyId = "rate_limit_dev_01";
  const keyBytes = Buffer.alloc(32, 0x22);
  let nowMs = 1_765_100_000_000;

  const srv = await startTestServer({
    registeredDeviceKeys: new Map([[keyId, keyBytes]]),
    maxWindowRequests: 3,
    windowSeconds: 60,
    replayWindowMs: 300_000,
    nowProvider: () => nowMs
  });

  try {
    // 1. Expired timestamp (> 300s old) is rejected with 401
    const expiredResp = await fetch(`${srv.baseUrl}/v1/sync/telemetry?since=0&limit=5`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path: "/v1/sync/telemetry",
        rawBody: "",
        keyId,
        keyBytes,
        timestampMs: nowMs - 400_000,
        nonce: "expired-ts-nonce-001"
      })
    });
    assert.equal(expiredResp.status, 401);

    // 2. Fire 5 concurrent valid requests against limit=3 -> 2 succeed (1 used above) + 3 return 429
    const burst = await Promise.all(
      [1, 2, 3, 4, 5].map((i) =>
        fetch(`${srv.baseUrl}/v1/sync/telemetry?since=0&limit=5`, {
          method: "GET",
          headers: buildSignedHeaders({
            method: "GET",
            path: "/v1/sync/telemetry",
            rawBody: "",
            keyId,
            keyBytes,
            timestampMs: nowMs,
            nonce: `concurrent-nonce-00${i}`
          })
        })
      )
    );
    const statuses = burst.map((r) => r.status).sort();
    assert.deepEqual(statuses, [200, 200, 429, 429, 429]);

    // 3. Advance clock past 60s window -> rate limit resets cleanly
    nowMs += 65_000;
    const afterReset = await fetch(`${srv.baseUrl}/v1/sync/telemetry?since=0&limit=5`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path: "/v1/sync/telemetry",
        rawBody: "",
        keyId,
        keyBytes,
        timestampMs: nowMs,
        nonce: "post-window-reset-001"
      })
    });
    assert.equal(afterReset.status, 200);

    // 4. Oversized single telemetry record (> 2048 bytes) rejected with 400
    const bloatedBody = JSON.stringify({
      deviceKeyId: keyId,
      records: [
        {
          recordTimestampMillis: nowMs,
          downloadMbps: 100,
          uploadMbps: 50,
          pingMs: 10,
          jitterMs: 1,
          networkType: "Wi-Fi",
          redactedNetworkLabel: "ok",
          extraJunkPayload: "x".repeat(2500)
        }
      ]
    });
    const bloatedResp = await fetch(`${srv.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/sync/telemetry",
        rawBody: bloatedBody,
        keyId,
        keyBytes,
        timestampMs: nowMs,
        nonce: "bloated-rec-001"
      }),
      body: bloatedBody
    });
    assert.equal(bloatedResp.status, 400);
  } finally {
    await srv.close();
  }
});

test("SlabSlidingWindowRateLimiter wraps ring slots, evicts LRU keys under pressure, and powers /v1/runtime/footprint", async () => {
  const { SlabSlidingWindowRateLimiter } = await import("../lib/slabRingLimiter.mjs");

  const limiter = new SlabSlidingWindowRateLimiter({
    maxRequests: 3,
    windowMs: 1_000,
    maxTrackedKeys: 2
  });

  // Ring buffer fill and reject at capacity
  assert.equal(limiter.consume("dev_a", 100).allowed, true);
  assert.equal(limiter.consume("dev_a", 200).allowed, true);
  assert.equal(limiter.consume("dev_a", 300).allowed, true);
  const rejected = limiter.consume("dev_a", 400);
  assert.equal(rejected.allowed, false);
  assert.ok(rejected.retryAfterSeconds >= 1);

  // Advance clock past first timestamp (100) so circular ring head advances & wraps cleanly
  assert.equal(limiter.consume("dev_a", 1_150).allowed, true);
  assert.equal(limiter.remaining("dev_a", 1_150), 0);

  // Fill second slot, then add third key to trigger bounded LRU eviction without growing slab
  assert.equal(limiter.consume("dev_b", 1_160).allowed, true);
  assert.equal(limiter.consume("dev_c", 1_170).allowed, true);

  const stats = limiter.stats();
  assert.equal(stats.implementation, "typed-array-ring-slab");
  assert.equal(stats.metadataBytesPerSlot, 16);
  assert.equal(stats.trackedKeys, 2);
  assert.equal(stats.allocatedRings, 2);
  assert.ok(stats.totalEvicted >= 1);
  assert.equal(stats.totalRejected, 1);

  // Verify live /v1/runtime/footprint endpoint exposes tuned HTTP & slab stats
  const srv = await startTestServer({
    rateLimiter: limiter,
    keepAliveTimeoutMs: 15_000,
    maxConnections: 1_024
  });
  try {
    const resp = await fetch(`${srv.baseUrl}/v1/runtime/footprint`);
    assert.equal(resp.status, 200);
    const body = await resp.json();
    assert.equal(body.httpTuning.keepAliveTimeoutMs, 15_000);
    assert.equal(body.httpTuning.maxConnections, 1_024);
    assert.equal(body.rateLimiter.implementation, "typed-array-ring-slab");
    assert.equal(body.rateLimiter.metadataBytesPerSlot, 16);
    assert.ok(body.memory.rssBytes > 0);
    assert.ok(body.peakConnections >= 1);
  } finally {
    await srv.close();
  }
});

test("POST/GET /v1/sync/telemetry supports AES-256-GCM HKDF envelopes, rejects tampered/AAD-mismatched ciphertexts, and enforces strict mode", async () => {
  const {
    ENVELOPE_VERSION,
    encryptTelemetryEnvelope,
    decryptTelemetryEnvelope
  } = await import("../lib/envelopeCrypto.mjs");

  const deviceKey = Buffer.alloc(32, 0x42);
  const keyId = sha256Hex(deviceKey).slice(0, 12);
  const srv = await startTestServer({
    requireRegisteredDeviceKeys: true,
    requirePayloadEncryption: true,
    registeredDeviceKeys: new Map([[keyId, deviceKey]])
  });

  try {
    const now = Date.now();
    const path = "/v1/sync/telemetry";

    // 1. Plaintext POST must be rejected when PULSENET_REQUIRE_PAYLOAD_ENCRYPTION=true
    const plaintextNonce = "nonce_plain_001";
    const plaintextBody = JSON.stringify({
      deviceKeyId: keyId,
      clientTimestampMillis: now,
      idempotencyNonce: plaintextNonce,
      records: [
        {
          recordTimestampMillis: now - 1_000,
          downloadMbps: 300.5,
          uploadMbps: 120.2,
          pingMs: 11.4,
          jitterMs: 1.2,
          networkType: "WIFI",
          redactedNetworkLabel: "Wi-Fi (Redacted)",
          serverRegion: "BOM",
          dataUsedMb: 42.0
        }
      ]
    });
    const plainResp = await fetch(`${srv.baseUrl}${path}`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path,
        rawBody: plaintextBody,
        keyId,
        keyBytes: deviceKey,
        timestampMs: now,
        nonce: plaintextNonce
      }),
      body: plaintextBody
    });
    assert.equal(plainResp.status, 400);

    // 2. Valid AES-256-GCM encrypted envelope succeeds
    const encNonce = "nonce_aead_001";
    const records = [
      {
        recordTimestampMillis: now - 500,
        downloadMbps: 615.8,
        uploadMbps: 240.4,
        pingMs: 8.9,
        jitterMs: 0.9,
        networkType: "WIFI",
        redactedNetworkLabel: "HomeFiber",
        serverRegion: "BOM",
        dataUsedMb: 64.0
      }
    ];
    const envelope = encryptTelemetryEnvelope({
      plaintextJson: JSON.stringify(records),
      masterDeviceKeyBytes: deviceKey,
      keyId,
      timestampMs: now,
      nonce: encNonce,
      method: "POST",
      path
    });
    const encBody = JSON.stringify({
      deviceKeyId: keyId,
      clientTimestampMillis: now,
      idempotencyNonce: encNonce,
      records: [],
      encryptedEnvelope: envelope
    });
    const encResp = await fetch(`${srv.baseUrl}${path}`, {
      method: "POST",
      headers: {
        "X-PulseNet-Payload-Encryption": ENVELOPE_VERSION,
        ...buildSignedHeaders({
          method: "POST",
          path,
          rawBody: encBody,
          keyId,
          keyBytes: deviceKey,
          timestampMs: now,
          nonce: encNonce
        })
      },
      body: encBody
    });
    assert.equal(encResp.status, 200);
    const encResult = await encResp.json();
    assert.equal(encResult.acceptedCount, 1);
    assert.equal(encResult.payloadEncrypted, true);

    // 3. Replaying valid envelope with different nonce (AAD mismatch) must fail closed
    const wrongNonce = "nonce_aead_002";
    const mismatchBody = JSON.stringify({
      deviceKeyId: keyId,
      clientTimestampMillis: now,
      idempotencyNonce: wrongNonce,
      records: [],
      encryptedEnvelope: envelope
    });
    const mismatchResp = await fetch(`${srv.baseUrl}${path}`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path,
        rawBody: mismatchBody,
        keyId,
        keyBytes: deviceKey,
        timestampMs: now,
        nonce: wrongNonce
      }),
      body: mismatchBody
    });
    assert.equal(mismatchResp.status, 400);

    // 4. GET /v1/sync/telemetry with X-PulseNet-Accept-Encryption returns decryptable AES-256-GCM envelope
    const getNonce = "nonce_get_aead_001";
    const getResp = await fetch(`${srv.baseUrl}${path}?since=0&limit=10`, {
      method: "GET",
      headers: {
        "X-PulseNet-Accept-Encryption": ENVELOPE_VERSION,
        ...buildSignedHeaders({
          method: "GET",
          path,
          rawBody: "",
          keyId,
          keyBytes: deviceKey,
          timestampMs: now,
          nonce: getNonce
        })
      }
    });
    assert.equal(getResp.status, 200);
    const getPayload = await getResp.json();
    assert.equal(getPayload.payloadEncrypted, true);
    assert.equal(getPayload.records.length, 0);
    assert.equal(getPayload.encryptedEnvelope.version, ENVELOPE_VERSION);

    const decrypted = decryptTelemetryEnvelope({
      envelope: getPayload.encryptedEnvelope,
      masterDeviceKeyBytes: deviceKey,
      keyId,
      timestampMs: now,
      nonce: getNonce,
      method: "GET",
      path
    });
    assert.equal(decrypted.ok, true);
    const parsedRecords = JSON.parse(decrypted.plaintextJson);
    assert.equal(parsedRecords.length, 1);
    assert.equal(parsedRecords[0].downloadMbps, 615.8);
  } finally {
    await srv.close();
  }
});

test("GET /v1/security/crypto-posture advertises hybrid TLS 1.3 PQC posture and security headers", async () => {
  const srv = await startTestServer({
    requirePayloadEncryption: false
  });
  try {
    const resp = await fetch(`${srv.baseUrl}/v1/security/crypto-posture`);
    assert.equal(resp.status, 200);
    assert.match(resp.headers.get("strict-transport-security") ?? "", /max-age=63072000/);
    assert.match(resp.headers.get("x-pulsenet-crypto-policy") ?? "", /tls1\.3-hybrid-pqc/);

    const posture = await resp.json();
    assert.equal(posture.tlsMinVersion, "TLSv1.3");
    assert.ok(posture.preferredKeyExchangeGroups.includes("X25519MLKEM768"));
    assert.equal(posture.payloadEncryption.cipher, "AES-256-GCM");
    assert.equal(posture.payloadEncryption.kdf, "HKDF-SHA256");
    assert.equal(posture.payloadEncryption.postGroverSecurityBits, 128);
    assert.equal(posture.payloadEncryption.mode, "hybrid-with-fallback");
  } finally {
    await srv.close();
  }
});

test("BoundedResponseCache and GET/HEAD /v1/diagnostics/edge-profile enforce LRU bounds, ETag 304, gzip, and expose footprint metrics", async () => {
  const http = await import("node:http");
  const zlib = await import("node:zlib");
  const { BoundedResponseCache } = await import("../lib/responseCache.mjs");

  // 1. Verify strict LRU eviction bounds on BoundedResponseCache
  const tinyCache = new BoundedResponseCache({ maxEntries: 2, maxBytes: 4096 });
  tinyCache.getOrCompute("k1", 1000, 60_000, () => ({ v: "one".repeat(30) }));
  tinyCache.getOrCompute("k2", 1001, 60_000, () => ({ v: "two".repeat(30) }));
  tinyCache.getOrCompute("k1", 1002, 60_000, () => ({ v: "should-hit" })); // refresh k1
  tinyCache.getOrCompute("k3", 1003, 60_000, () => ({ v: "three".repeat(30) })); // evicts k2
  const cacheStats = tinyCache.stats();
  assert.equal(cacheStats.entries, 2);
  assert.equal(cacheStats.hits, 1);
  assert.equal(cacheStats.evictions, 1);

  // 2. Verify live GET/HEAD /v1/diagnostics/edge-profile ETag 304 + real raw gzip encoding
  const srv = await startTestServer();
  const port = srv.server.address().port;

  const rawRequest = ({ method = "GET", path, headers = {} }) =>
    new Promise((resolve, reject) => {
      const req = http.request({ host: "127.0.0.1", port, method, path, headers }, (res) => {
        const chunks = [];
        res.on("data", (c) => chunks.push(c));
        res.on("end", () =>
          resolve({
            status: res.statusCode,
            headers: res.headers,
            body: Buffer.concat(chunks)
          })
        );
      });
      req.on("error", reject);
      req.end();
    });

  try {
    // First GET (MISS) with Accept-Encoding: gzip
    const first = await rawRequest({
      path: "/v1/diagnostics/edge-profile",
      headers: { "Accept-Encoding": "gzip" }
    });
    assert.equal(first.status, 200);
    assert.equal(first.headers["x-pulsenet-cache"], "MISS");
    assert.equal(first.headers["content-encoding"], "gzip");
    assert.ok(first.headers.etag);
    const decoded = JSON.parse(zlib.gunzipSync(first.body).toString("utf8"));
    assert.equal(decoded.protocolCapabilities.http2Supported, true);
    assert.equal(decoded.protocolCapabilities.http3EdgeRecommended, true);

    // Second GET (HIT) with identity encoding returns uncompressed JSON
    const second = await rawRequest({
      path: "/v1/diagnostics/edge-profile",
      headers: { "Accept-Encoding": "identity" }
    });
    assert.equal(second.status, 200);
    assert.equal(second.headers["x-pulsenet-cache"], "HIT");
    assert.equal(second.headers["content-encoding"], undefined);
    assert.equal(second.headers.etag, first.headers.etag);

    // Third GET with matching If-None-Match returns 304 Not Modified with empty body
    const notMod = await rawRequest({
      path: "/v1/diagnostics/edge-profile",
      headers: { "If-None-Match": first.headers.etag }
    });
    assert.equal(notMod.status, 304);
    assert.equal(notMod.body.byteLength, 0);

    // HEAD probe returns 200 with zero body bytes (for burst packet-loss sweeps)
    const headResp = await rawRequest({
      method: "HEAD",
      path: "/v1/diagnostics/edge-profile",
      headers: { "Accept-Encoding": "identity" }
    });
    assert.equal(headResp.status, 200);
    assert.equal(headResp.body.byteLength, 0);

    // Runtime footprint exposes live responseCache stats
    const fpResp = await fetch(`${srv.baseUrl}/v1/runtime/footprint`);
    assert.equal(fpResp.status, 200);
    const fp = await fpResp.json();
    assert.ok(fp.responseCache.hits >= 2);
    assert.ok(fp.responseCache.notModified304Count >= 1);
    assert.ok(fp.responseCache.bytesSavedByGzip > 0);
    assert.ok(fp.responseCache.bytesSavedBy304 > 0);
  } finally {
    await srv.close();
  }
});

test("GET /v1/sync/telemetry emits private per-device ETag and returns 304 Not Modified on matching If-None-Match", async () => {
  const deviceKey = Buffer.alloc(32, 0x55);
  const keyId = sha256Hex(deviceKey).slice(0, 12);
  const srv = await startTestServer({
    requireRegisteredDeviceKeys: true,
    requirePayloadEncryption: false,
    registeredDeviceKeys: new Map([[keyId, deviceKey]])
  });

  try {
    const now = Date.now();
    const path = "/v1/sync/telemetry";

    // Seed one record
    const postBody = JSON.stringify({
      deviceKeyId: keyId,
      clientTimestampMillis: now,
      idempotencyNonce: "nonce_etag_post_1",
      records: [
        {
          recordTimestampMillis: now - 500,
          downloadMbps: 420.0,
          uploadMbps: 180.0,
          pingMs: 9.5,
          jitterMs: 1.1,
          networkType: "WIFI",
          redactedNetworkLabel: "Wi-Fi",
          serverRegion: "BOM",
          dataUsedMb: 30.0
        }
      ]
    });
    const postResp = await fetch(`${srv.baseUrl}${path}`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path,
        rawBody: postBody,
        keyId,
        keyBytes: deviceKey,
        timestampMs: now,
        nonce: "nonce_etag_post_1"
      }),
      body: postBody
    });
    assert.equal(postResp.status, 200);

    // First GET receives private ETag
    const get1 = await fetch(`${srv.baseUrl}${path}?since=0&limit=10`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path,
        rawBody: "",
        keyId,
        keyBytes: deviceKey,
        timestampMs: now,
        nonce: "nonce_etag_get_1"
      })
    });
    assert.equal(get1.status, 200);
    const etag = get1.headers.get("etag");
    assert.ok(etag);
    assert.equal(get1.headers.get("cache-control"), "private, no-cache");

    // Second GET with matching If-None-Match returns 304 Not Modified
    const get2 = await fetch(`${srv.baseUrl}${path}?since=0&limit=10`, {
      method: "GET",
      headers: {
        "If-None-Match": etag,
        ...buildSignedHeaders({
          method: "GET",
          path,
          rawBody: "",
          keyId,
          keyBytes: deviceKey,
          timestampMs: now,
          nonce: "nonce_etag_get_2"
        })
      }
    });
    assert.equal(get2.status, 304);
  } finally {
    await srv.close();
  }
});

test("permanently rejects lifetime SKUs on RTDN and resets legacy PRO_LIFETIME records to FREE on verify", async () => {
  const keyId = "dev_lifetime_block_1";
  const deviceKey = Buffer.alloc(32, 0x55);
  const rtdnToken = "rtdn_secret_lifetime_block_test";
  const store = new ControlPlaneStore({
    initialDeviceKeys: new Map([[keyId, deviceKey]])
  });

  // Seed a legacy stored PRO_LIFETIME entitlement directly in the store
  const legacyTokenHash = `tok#${sha256Hex("legacy-lifetime-purchase-token").slice(0, 12)}`;
  store.entitlementsByTokenHash.set(legacyTokenHash, {
    purchaseTokenHash: legacyTokenHash,
    authoritativeTier: "PRO_LIFETIME",
    authoritativeStatus: "ACTIVE",
    expiresAtMillis: null,
    eventTimeMillis: 1733300600000,
    lastMessageId: "legacy-lifetime-msg-1"
  });

  const srv = await startTestServer({
    store,
    rtdnWebhookToken: rtdnToken,
    allowedPackageName: "com.aistudio.pulsenet.kxwrmq"
  });

  try {
    // 1. RTDN with pulsenet_pro_lifetime is rejected with HTTP 400
    for (const blockedSku of ["pulsenet_pro_lifetime", "pulsenet_lifetime_pass"]) {
      const rtdnRes = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: `Bearer ${rtdnToken}` },
        body: JSON.stringify({
          message: {
            messageId: `blocked-${blockedSku}`,
            data: Buffer.from(
              JSON.stringify({
                packageName: "com.aistudio.pulsenet.kxwrmq",
                eventTimeMillis: 1733300700000,
                subscriptionNotification: {
                  notificationType: 4,
                  purchaseToken: `tok-${blockedSku}`,
                  subscriptionId: blockedSku
                }
              })
            ).toString("base64")
          }
        })
      });
      assert.equal(rtdnRes.status, 400);
    }

    // 2. RTDN oneTimeProductNotification is rejected with HTTP 400
    const oneTimeRes = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${rtdnToken}` },
      body: JSON.stringify({
        message: {
          messageId: "blocked-onetime-1",
          data: Buffer.from(
            JSON.stringify({
              packageName: "com.aistudio.pulsenet.kxwrmq",
              eventTimeMillis: 1733300800000,
              oneTimeProductNotification: {
                notificationType: 1,
                purchaseToken: "tok-onetime",
                sku: "pulsenet_lifetime_pass"
              }
            })
          ).toString("base64")
        }
      })
    });
    assert.equal(oneTimeRes.status, 400);

    // 3. Direct store.applyPlayRtdn also rejects lifetime SKUs
    const directOutcome = await store.applyPlayRtdn({
      messageId: "direct-lifetime-1",
      purchaseTokenHash: "tok#direct123456",
      notificationType: 4,
      subscriptionId: "pulsenet_pro_lifetime"
    });
    assert.equal(directOutcome.applied, false);

    // 4. POST /v1/billing/verify resets legacy PRO_LIFETIME record to FREE (verified: false)
    const verifyBody = JSON.stringify({
      deviceKeyId: keyId,
      currentTier: "LIFETIME_PASS",
      purchaseTokenHash: legacyTokenHash
    });
    const verifyRes = await fetch(`${srv.baseUrl}/v1/billing/verify`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/billing/verify",
        rawBody: verifyBody,
        keyId,
        keyBytes: deviceKey,
        timestampMs: Date.now(),
        nonce: "verify-legacy-lifetime-001"
      }),
      body: verifyBody
    });
    assert.equal(verifyRes.status, 200);
    const verifyJson = await verifyRes.json();
    assert.equal(verifyJson.verified, false);
    assert.equal(verifyJson.authoritativeTier, "FREE");
    assert.equal(verifyJson.authoritativeStatus, "FREE");
    assert.equal(verifyJson.expiresAtMillis, null);
    assert.match(verifyJson.message, /lifetime/i);
  } finally {
    await srv.close();
  }
});

test("enforces tenant-isolated scoped API keys, signed webhooks with replay defense, metered quotas, Enterprise RTDN, and hash-chained audit logs", async () => {
  const keyA = "tenant_alpha_dev";
  const keyBytesA = Buffer.alloc(32, 0x31);
  const keyB = "tenant_beta_dev";
  const keyBytesB = Buffer.alloc(32, 0x42);
  const rtdnToken = "rtdn_enterprise_test_secret";

  const srv = await startTestServer({
    registeredDeviceKeys: new Map([
      [keyA, keyBytesA],
      [keyB, keyBytesB]
    ]),
    rtdnWebhookToken: rtdnToken,
    allowedPackageName: "com.aistudio.pulsenet.kxwrmq"
  });

  try {
    // 1. Enterprise Monthly recurring RTDN is accepted cleanly
    const entRtdnRes = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${rtdnToken}` },
      body: JSON.stringify({
        message: {
          messageId: "ent-monthly-msg-1",
          data: Buffer.from(
            JSON.stringify({
              packageName: "com.aistudio.pulsenet.kxwrmq",
              eventTimeMillis: 1733300900000,
              subscriptionNotification: {
                notificationType: 4,
                purchaseToken: "tok-enterprise-monthly-1",
                subscriptionId: "pulsenet_enterprise_monthly"
              }
            })
          ).toString("base64")
        }
      })
    });
    assert.equal(entRtdnRes.status, 200);
    const entRtdnJson = await entRtdnRes.json();
    assert.equal(entRtdnJson.applied, true);
    assert.equal(entRtdnJson.entitlement.authoritativeTier, "ENTERPRISE_MONTHLY");

    // 2. Tenant A issues a short-lived scoped API key (PRO tier) with usage:read + audit:read
    const issueBody = JSON.stringify({
      label: "CI Metrics Reader",
      scopes: ["usage:read", "audit:read"],
      ttlHours: 24,
      planTier: "PRO"
    });
    const issueRes = await fetch(`${srv.baseUrl}/v1/integrations/keys`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/integrations/keys",
        rawBody: issueBody,
        keyId: keyA,
        keyBytes: keyBytesA,
        timestampMs: Date.now(),
        nonce: "int-issue-1"
      }),
      body: issueBody
    });
    assert.equal(issueRes.status, 201);
    const issued = await issueRes.json();
    assert.ok(issued.plainSecretKey.startsWith("pn_live_"));

    // 3. Scoped key can read usage & audit, but is blocked (403) from managing webhooks
    const usageWithKey = await fetch(`${srv.baseUrl}/v1/integrations/usage`, {
      method: "GET",
      headers: { Authorization: `Bearer ${issued.plainSecretKey}` }
    });
    assert.equal(usageWithKey.status, 200);
    const usageJson = await usageWithKey.json();
    assert.equal(usageJson.planTier, "PRO");
    assert.equal(usageJson.authKind, "scoped_api_key");

    const scopeDenied = await fetch(`${srv.baseUrl}/v1/integrations/webhooks`, {
      method: "GET",
      headers: { Authorization: `Bearer ${issued.plainSecretKey}` }
    });
    assert.equal(scopeDenied.status, 403);

    // 4. Tenant A rejects SSRF webhook URL (400), creates public HTTPS webhook (201)
    const badWhBody = JSON.stringify({
      name: "Metadata SSRF",
      targetUrl: "https://169.254.169.254/latest",
      events: ["speedtest.completed"]
    });
    const badWhRes = await fetch(`${srv.baseUrl}/v1/integrations/webhooks`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/integrations/webhooks",
        rawBody: badWhBody,
        keyId: keyA,
        keyBytes: keyBytesA,
        timestampMs: Date.now(),
        nonce: "int-wh-bad-1"
      }),
      body: badWhBody
    });
    assert.equal(badWhRes.status, 400);

    const goodWhBody = JSON.stringify({
      name: "Ops Alert Hook",
      targetUrl: "https://hooks.example.com/pulsenet",
      events: ["speedtest.completed", "sla.breach.detected"]
    });
    const goodWhRes = await fetch(`${srv.baseUrl}/v1/integrations/webhooks`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/integrations/webhooks",
        rawBody: goodWhBody,
        keyId: keyA,
        keyBytes: keyBytesA,
        timestampMs: Date.now(),
        nonce: "int-wh-good-1"
      }),
      body: goodWhBody
    });
    assert.equal(goodWhRes.status, 201);
    const createdWh = await goodWhRes.json();
    assert.ok(createdWh.plainSigningSecret.startsWith("whsec_"));

    // 5. Sign & meter test webhook, verify HMAC-SHA256 (200), then reject replay (400)
    const testPath = `/v1/integrations/webhooks/${createdWh.webhook.webhookId}/test`;
    const testRes = await fetch(`${srv.baseUrl}${testPath}`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: testPath,
        rawBody: "{}",
        keyId: keyA,
        keyBytes: keyBytesA,
        timestampMs: Date.now(),
        nonce: "int-wh-test-1"
      }),
      body: "{}"
    });
    assert.equal(testRes.status, 200);
    const testJson = await testRes.json();
    assert.equal(testJson.usage.webhookDeliveries, 1);

    const verifyWhBody = JSON.stringify({
      webhookId: createdWh.webhook.webhookId,
      signatureHeader: testJson.envelope.signatureHeader,
      idempotencyKey: testJson.envelope.idempotencyKey,
      eventType: testJson.envelope.eventType,
      payloadJson: testJson.envelope.payloadJson
    });
    const verifyOk = await fetch(`${srv.baseUrl}/v1/integrations/webhooks/verify`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/integrations/webhooks/verify",
        rawBody: verifyWhBody,
        keyId: keyA,
        keyBytes: keyBytesA,
        timestampMs: Date.now(),
        nonce: "int-wh-verify-1"
      }),
      body: verifyWhBody
    });
    assert.equal(verifyOk.status, 200);
    assert.equal((await verifyOk.json()).valid, true);

    const verifyReplay = await fetch(`${srv.baseUrl}/v1/integrations/webhooks/verify`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/integrations/webhooks/verify",
        rawBody: verifyWhBody,
        keyId: keyA,
        keyBytes: keyBytesA,
        timestampMs: Date.now(),
        nonce: "int-wh-verify-2"
      }),
      body: verifyWhBody
    });
    assert.equal(verifyReplay.status, 400);
    assert.equal((await verifyReplay.json()).valid, false);

    // 6. Strict cross-tenant isolation: Tenant B cannot delete Tenant A's webhook or revoke Tenant A's key
    const delWhPath = `/v1/integrations/webhooks/${createdWh.webhook.webhookId}`;
    const crossTenantDel = await fetch(`${srv.baseUrl}${delWhPath}`, {
      method: "DELETE",
      headers: buildSignedHeaders({
        method: "DELETE",
        path: delWhPath,
        rawBody: "",
        keyId: keyB,
        keyBytes: keyBytesB,
        timestampMs: Date.now(),
        nonce: "int-cross-del-1"
      })
    });
    assert.equal(crossTenantDel.status, 403);

    // 7. Tenant A revokes its scoped key -> subsequent Bearer call immediately gets 401
    const revokePath = `/v1/integrations/keys/${issued.key.keyId}`;
    const revokeRes = await fetch(`${srv.baseUrl}${revokePath}`, {
      method: "DELETE",
      headers: buildSignedHeaders({
        method: "DELETE",
        path: revokePath,
        rawBody: "",
        keyId: keyA,
        keyBytes: keyBytesA,
        timestampMs: Date.now(),
        nonce: "int-revoke-1"
      })
    });
    assert.equal(revokeRes.status, 200);

    const afterRevoke = await fetch(`${srv.baseUrl}/v1/integrations/usage`, {
      method: "GET",
      headers: { Authorization: `Bearer ${issued.plainSecretKey}` }
    });
    assert.equal(afterRevoke.status, 401);

    // 8. Tenant A audit trail reports unbroken SHA-256 hash chain
    const auditRes = await fetch(`${srv.baseUrl}/v1/integrations/audit`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path: "/v1/integrations/audit",
        rawBody: "",
        keyId: keyA,
        keyBytes: keyBytesA,
        timestampMs: Date.now(),
        nonce: "int-audit-1"
      })
    });
    assert.equal(auditRes.status, 200);
    const auditJson = await auditRes.json();
    assert.equal(auditJson.chainVerified, true);
    assert.ok(auditJson.count >= 5);
  } finally {
    await srv.close();
  }
});

function createMockPostgresExecutor() {
  const executedQueries = [];
  const deviceKeys = new Map();
  const replayNonces = new Set();
  const telemetryRows = [];
  const rtdnEvents = new Set();
  const entitlements = new Map();
  const decisionRows = new Map();

  const query = async (sql, params = []) => {
    executedQueries.push({ sql, params });
    const normalized = sql.replace(/\s+/g, " ").trim();

    if (normalized.startsWith("INSERT INTO cp_device_keys")) {
      const [keyId, keyBase64, updatedAt] = params;
      deviceKeys.set(keyId, { key_id: keyId, key_base64: keyBase64, updated_at_millis: updatedAt });
      return { rows: [] };
    }
    if (normalized.startsWith("SELECT key_base64 FROM cp_device_keys")) {
      const row = deviceKeys.get(params[0]);
      return { rows: row ? [row] : [] };
    }
    if (normalized.startsWith("INSERT INTO cp_replay_nonces")) {
      const [nonceKey] = params;
      if (replayNonces.has(nonceKey)) return { rows: [] };
      replayNonces.add(nonceKey);
      return { rows: [{ nonce_key: nonceKey }] };
    }
    if (normalized.startsWith("INSERT INTO cp_telemetry_records")) {
      const exists = telemetryRows.some(
        (r) => r.device_key_id === params[0] && r.record_timestamp_millis === params[1]
      );
      if (exists) return { rows: [] };
      telemetryRows.push({
        device_key_id: params[0],
        record_timestamp_millis: params[1],
        download_mbps: params[2],
        upload_mbps: params[3],
        ping_ms: params[4],
        jitter_ms: params[5],
        loaded_download_ping_ms: params[6],
        loaded_upload_ping_ms: params[7],
        bufferbloat_grade: params[8],
        network_type: params[9],
        redacted_network_label: params[10],
        server_region: params[11],
        data_used_mb: params[12],
        is_background: params[13]
      });
      return { rows: [{ record_timestamp_millis: params[1] }] };
    }
    if (normalized.startsWith("SELECT") && normalized.includes("FROM cp_telemetry_records")) {
      const [deviceKeyId, sinceMs, limit] = params;
      const rows = telemetryRows
        .filter((r) => r.device_key_id === deviceKeyId && r.record_timestamp_millis > sinceMs)
        .sort((a, b) => a.record_timestamp_millis - b.record_timestamp_millis)
        .slice(0, limit);
      return { rows };
    }
    if (normalized.startsWith("INSERT INTO cp_rtdn_events")) {
      const [messageId] = params;
      if (rtdnEvents.has(messageId)) return { rows: [] };
      rtdnEvents.add(messageId);
      return { rows: [{ message_id: messageId }] };
    }
    if (normalized.startsWith("INSERT INTO cp_entitlements")) {
      entitlements.set(params[0], {
        purchase_token_hash: params[0],
        authoritative_tier: params[1],
        authoritative_status: params[2],
        expires_at_millis: params[3],
        event_time_millis: params[4],
        last_message_id: params[5]
      });
      return { rows: [] };
    }
    if (normalized.includes("FROM cp_entitlements")) {
      const row = entitlements.get(params[0]);
      return { rows: row ? [row] : [] };
    }
    if (normalized.startsWith("INSERT INTO cp_decision_evaluations")) {
      const row = {
        device_key_id: params[0],
        record_timestamp_millis: params[1],
        overall_score: params[2],
        tier_grade: params[3],
        category: params[4],
        gaming_ready: params[5],
        video_call_ready: params[6],
        streaming_4k_ready: params[7],
        sla_dispute_recommended: params[8],
        confidence_percent: params[9],
        summary_reason: params[10],
        recommended_action: params[11],
        evaluation_source: params[12],
        model_used: params[13],
        evaluated_at_millis: params[14]
      };
      decisionRows.set(`${row.device_key_id}:${row.record_timestamp_millis}`, row);
      return { rows: [] };
    }
    if (normalized.startsWith("SELECT") && normalized.includes("FROM cp_decision_evaluations")) {
      const [deviceKeyId, verdictFilter, limit] = params;
      let rows = [...decisionRows.values()].filter((r) => r.device_key_id === deviceKeyId);
      if (verdictFilter === "GAMING_READY") rows = rows.filter((r) => r.gaming_ready);
      else if (verdictFilter === "CALLS_READY") rows = rows.filter((r) => r.video_call_ready);
      else if (verdictFilter === "STREAMING_4K_READY") rows = rows.filter((r) => r.streaming_4k_ready);
      else if (verdictFilter === "SLA_DISPUTE") rows = rows.filter((r) => r.sla_dispute_recommended);

      if (normalized.includes("ORDER BY overall_score DESC")) {
        rows.sort((a, b) => b.overall_score - a.overall_score || b.evaluated_at_millis - a.evaluated_at_millis);
      } else if (normalized.includes("ORDER BY overall_score ASC")) {
        rows.sort((a, b) => a.overall_score - b.overall_score || b.evaluated_at_millis - a.evaluated_at_millis);
      } else {
        rows.sort((a, b) => b.evaluated_at_millis - a.evaluated_at_millis || b.record_timestamp_millis - a.record_timestamp_millis);
      }
      return { rows: rows.slice(0, limit) };
    }
    if (normalized.startsWith("DELETE FROM cp_telemetry_records")) {
      const [deviceKeyId] = params;
      const kept = [];
      const removed = [];
      for (const r of telemetryRows) {
        if (r.device_key_id === deviceKeyId) removed.push({ record_timestamp_millis: r.record_timestamp_millis });
        else kept.push(r);
      }
      telemetryRows.length = 0;
      telemetryRows.push(...kept);
      return { rows: removed };
    }
    if (normalized.startsWith("DELETE FROM cp_decision_evaluations")) {
      const [deviceKeyId] = params;
      const removed = [];
      for (const [k, row] of decisionRows.entries()) {
        if (row.device_key_id === deviceKeyId) {
          removed.push({ record_timestamp_millis: row.record_timestamp_millis });
          decisionRows.delete(k);
        }
      }
      return { rows: removed };
    }
    if (normalized.startsWith("DELETE FROM cp_device_keys")) {
      const [keyId] = params;
      const existed = deviceKeys.delete(keyId);
      return { rows: existed ? [{ key_id: keyId }] : [] };
    }

    throw new Error(`Unexpected SQL in mock executor: ${normalized}`);
  };

  return { query, executedQueries };
}

test("PostgresControlPlaneStore uses 100% bound $1..$N SQL parameters and supports full CRUD + decision sort/filter", async () => {
  const { PostgresControlPlaneStore } = await import("../lib/postgresStore.mjs");
  const mockPg = createMockPostgresExecutor();
  const store = new PostgresControlPlaneStore({ query: mockPg.query, nowProvider: () => 1_765_500_000_000 });

  const keyId = "pg_device_01";
  const keyBytes = Buffer.alloc(32, 0x5c);
  await store.saveDeviceKey(keyId, keyBytes);
  const loadedKey = await store.getDeviceKey(keyId);
  assert.deepEqual(loadedKey, keyBytes);

  assert.equal((await store.claimReplayNonce(keyId, "nonce-pg-1")).ok, true);
  assert.equal((await store.claimReplayNonce(keyId, "nonce-pg-1")).duplicate, true);

  const ingested = await store.ingestTelemetryBatch(keyId, [
    {
      recordTimestampMillis: 1_765_500_001_000,
      downloadMbps: 410.5,
      uploadMbps: 205.2,
      pingMs: 11.0,
      jitterMs: 1.4,
      networkType: "Wi-Fi",
      redactedNetworkLabel: "FiberLink",
      serverRegion: "BOM",
      dataUsedMb: 55.0
    }
  ]);
  assert.equal(ingested.acceptedCount, 1);
  const queried = await store.queryTelemetrySince(keyId, 0, 10);
  assert.equal(queried.length, 1);
  assert.equal(queried[0].downloadMbps, 410.5);

  const rtdn = await store.applyPlayRtdn({
    messageId: "pg-rtdn-1",
    purchaseTokenHash: "tok#pg1234567890",
    notificationType: 4,
    subscriptionId: "pulsenet_pro_annual",
    eventTimeMillis: 1_765_500_002_000
  });
  assert.equal(rtdn.applied, true);
  const ent = await store.getAuthoritativeEntitlement("tok#pg1234567890");
  assert.equal(ent.authoritativeTier, "PRO_ANNUAL");

  await store.saveDecisionEvaluation(keyId, {
    recordTimestampMillis: 1_765_500_001_000,
    overallScore: 95,
    tierGrade: "S",
    category: "Ultra-Responsive Link",
    gamingReady: true,
    videoCallReady: true,
    streaming4kReady: true,
    slaDisputeRecommended: false,
    confidencePercent: 94,
    summaryReason: "Clean fiber run.",
    recommendedAction: "No action needed.",
    evaluationSource: "LOCAL_CALIBRATED",
    modelUsed: "calibrated-rubric-v1",
    evaluatedAtMillis: 1_765_500_003_000
  });
  await store.saveDecisionEvaluation(keyId, {
    recordTimestampMillis: 1_765_500_002_000,
    overallScore: 39,
    tierGrade: "F",
    category: "ISP SLA Shortfall",
    gamingReady: false,
    videoCallReady: false,
    streaming4kReady: false,
    slaDisputeRecommended: true,
    confidencePercent: 92,
    summaryReason: "Severe SLA shortfall.",
    recommendedAction: "Open ISP ticket.",
    evaluationSource: "GEMINI_DECISIONS_API",
    modelUsed: "gemini-decision-1",
    evaluatedAtMillis: 1_765_500_004_000
  });

  const injectionRes = await store.queryDecisionEvaluations(keyId, {
    verdictFilter: "ALL' OR 1=1 --",
    sortBy: "overall_score DESC; DROP TABLE cp_decision_evaluations; --",
    limit: 10
  });
  assert.equal(injectionRes.length, 2);

  const slaOnly = await store.queryDecisionEvaluations(keyId, {
    verdictFilter: "SLA_DISPUTE",
    sortBy: "LOWEST_SCORE",
    limit: 10
  });
  assert.equal(slaOnly.length, 1);
  assert.equal(slaOnly[0].tierGrade, "F");

  for (const { sql } of mockPg.executedQueries) {
    assert.ok(!sql.includes("DROP TABLE"));
    assert.ok(!sql.includes(keyId));
    assert.ok(!sql.includes("tok#pg1234567890"));
  }
});

test("POST /v1/decisions/evaluate and GET /v1/decisions support PostgreSQL persistence, calibrated rubric, fail-closed AI, and gemini-decision-1", async () => {
  const mockPg = createMockPostgresExecutor();
  const keyId = "decision_dev_01";
  const keyBytes = Buffer.alloc(32, 0x61);

  const srvNoAi = await startTestServer({
    postgresQuery: mockPg.query,
    registeredDeviceKeys: new Map([[keyId, keyBytes]]),
    geminiApiKey: ""
  });
  await srvNoAi.store.saveDeviceKey(keyId, keyBytes);

  try {
    const health = await (await fetch(`${srvNoAi.baseUrl}/healthz`)).json();
    assert.equal(health.storageBackend, "postgresql");

    const unauth = await fetch(`${srvNoAi.baseUrl}/v1/decisions/evaluate`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ record: { recordTimestampMillis: 1_765_600_000_000, downloadMbps: 20 } })
    });
    assert.equal(unauth.status, 401);

    const slaBody = JSON.stringify({
      promisedDownloadMbps: 100,
      slaThresholdPercent: 70,
      record: {
        recordTimestampMillis: 1_765_600_001_000,
        downloadMbps: 24.5,
        uploadMbps: 4.2,
        pingMs: 118.0,
        jitterMs: 29.0,
        bufferbloatGrade: "F",
        packetLossPercent: 3.5,
        networkType: "Wi-Fi",
        redactedNetworkLabel: "home@user.com 192.168.1.9"
      }
    });
    const evalResp = await fetch(`${srvNoAi.baseUrl}/v1/decisions/evaluate`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/decisions/evaluate",
        rawBody: slaBody,
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "dec-rubric-001"
      }),
      body: slaBody
    });
    assert.equal(evalResp.status, 200);
    const evalJson = await evalResp.json();
    assert.equal(evalJson.storageBackend, "postgresql");
    assert.equal(evalJson.evaluation.slaDisputeRecommended, true);
    assert.equal(evalJson.evaluation.gamingReady, false);
    assert.equal(evalJson.evaluation.evaluationSource, "LOCAL_CALIBRATED");

    const reqAiBody = JSON.stringify({
      requireAi: true,
      record: {
        recordTimestampMillis: 1_765_600_002_000,
        downloadMbps: 250.0,
        uploadMbps: 120.0,
        pingMs: 10.0,
        jitterMs: 1.0
      }
    });
    const reqAiResp = await fetch(`${srvNoAi.baseUrl}/v1/decisions/evaluate`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/decisions/evaluate",
        rawBody: reqAiBody,
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "dec-failclosed-001"
      }),
      body: reqAiBody
    });
    assert.equal(reqAiResp.status, 503);
  } finally {
    await srvNoAi.close();
  }

  const capturedUpstreamCalls = [];
  const srvWithAi = await startTestServer({
    postgresQuery: mockPg.query,
    geminiApiKey: "server-secret-manager-gemini-key",
    decisionsFetchImpl: async (url, init) => {
      capturedUpstreamCalls.push({ url, init });
      return {
        ok: true,
        status: 200,
        async json() {
          return {
            outputs: [
              {
                text: JSON.stringify({
                  overallScore: 96,
                  tierGrade: "S",
                  category: "Ultra-Responsive Link",
                  gamingReady: true,
                  videoCallReady: true,
                  streaming4kReady: true,
                  slaDisputeRecommended: false,
                  confidencePercent: 95,
                  summaryReason: "Fiber gigabit throughput with 9 ms ping passes every check.",
                  recommendedAction: "Continue scheduled monitoring."
                })
              }
            ]
          };
        }
      };
    }
  });

  try {
    const aiBody = JSON.stringify({
      promisedDownloadMbps: 300,
      slaThresholdPercent: 70,
      record: {
        recordTimestampMillis: 1_765_600_005_000,
        downloadMbps: 495.0,
        uploadMbps: 230.0,
        pingMs: 9.0,
        jitterMs: 1.2,
        bufferbloatGrade: "A+",
        networkType: "Wi-Fi",
        redactedNetworkLabel: "secret@corp.example 10.0.0.44"
      }
    });
    const aiResp = await fetch(`${srvWithAi.baseUrl}/v1/decisions/evaluate`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/decisions/evaluate",
        rawBody: aiBody,
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "dec-gemini-001"
      }),
      body: aiBody
    });
    assert.equal(aiResp.status, 200);
    const aiJson = await aiResp.json();
    assert.equal(aiJson.evaluation.overallScore, 96);
    assert.equal(aiJson.evaluation.tierGrade, "S");
    assert.equal(aiJson.evaluation.evaluationSource, "GEMINI_DECISIONS_API");
    assert.equal(aiJson.evaluation.modelUsed, "gemini-decision-1");

    assert.equal(capturedUpstreamCalls.length, 1);
    assert.equal(
      capturedUpstreamCalls[0].url,
      "https://generativelanguage.googleapis.com/v1beta/interactions"
    );
    assert.equal(capturedUpstreamCalls[0].init.headers["x-goog-api-key"], "server-secret-manager-gemini-key");
    assert.equal(capturedUpstreamCalls[0].init.headers["User-Agent"], "aistudio-build");
    const parsedUpstreamBody = JSON.parse(capturedUpstreamCalls[0].init.body);
    assert.equal(parsedUpstreamBody.model, "gemini-decision-1");
    assert.ok(!parsedUpstreamBody.input.includes("secret@corp.example"));
    assert.ok(!parsedUpstreamBody.input.includes("10.0.0.44"));

    const queryAll = await fetch(
      `${srvWithAi.baseUrl}/v1/decisions?verdictFilter=ALL&sortBy=HIGHEST_SCORE&limit=10`,
      {
        method: "GET",
        headers: buildSignedHeaders({
          method: "GET",
          path: "/v1/decisions",
          rawBody: "",
          keyId,
          keyBytes,
          timestampMs: Date.now(),
          nonce: "dec-query-all-001"
        })
      }
    );
    assert.equal(queryAll.status, 200);
    const allJson = await queryAll.json();
    assert.equal(allJson.evaluations.length, 2);
    assert.equal(allJson.evaluations[0].overallScore, 96);
    assert.ok(allJson.evaluations[1].slaDisputeRecommended);

    const querySla = await fetch(
      `${srvWithAi.baseUrl}/v1/decisions?verdictFilter=SLA_DISPUTE&sortBy=LOWEST_SCORE&limit=10`,
      {
        method: "GET",
        headers: buildSignedHeaders({
          method: "GET",
          path: "/v1/decisions",
          rawBody: "",
          keyId,
          keyBytes,
          timestampMs: Date.now(),
          nonce: "dec-query-sla-001"
        })
      }
    );
    assert.equal(querySla.status, 200);
    const slaJson = await querySla.json();
    assert.equal(slaJson.evaluations.length, 1);
    assert.equal(slaJson.evaluations[0].slaDisputeRecommended, true);
  } finally {
    await srvWithAi.close();
  }
});

test("DELETE /v1/devices/data purges telemetry, decisions, and device key across Memory, Postgres, and Firestore adapters with strict security headers", async () => {
  const { FirestoreRestControlPlaneStore } = await import("../lib/firestoreStore.mjs");
  const { PostgresControlPlaneStore } = await import("../lib/postgresStore.mjs");

  const keyId = "play_del_dev_01";
  const keyBytes = crypto.randomBytes(32);

  // 1. In-memory server end-to-end test + HTTP security header verification
  const memSrv = await startTestServer({
    registeredDeviceKeys: new Map([[keyId, keyBytes]])
  });
  try {
    const syncBody = JSON.stringify({
      records: [
        {
          recordTimestampMillis: 1_765_700_001_000,
          downloadMbps: 220,
          uploadMbps: 95,
          pingMs: 14,
          jitterMs: 2.1,
          bufferbloatGrade: "A",
          networkType: "Wi-Fi",
          redactedNetworkLabel: "Redacted",
          serverRegion: "AUTO",
          dataUsedMb: 40,
          isBackground: false
        }
      ]
    });
    const syncRes = await fetch(`${memSrv.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers: buildSignedHeaders({
        method: "POST",
        path: "/v1/sync/telemetry",
        rawBody: syncBody,
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "del-seed-sync-001"
      }),
      body: syncBody
    });
    assert.equal(syncRes.status, 200);
    assert.equal(syncRes.headers.get("x-frame-options"), "DENY");
    assert.equal(syncRes.headers.get("referrer-policy"), "no-referrer");
    assert.equal(syncRes.headers.get("x-content-type-options"), "nosniff");

    const delRes = await fetch(`${memSrv.baseUrl}/v1/devices/data`, {
      method: "DELETE",
      headers: buildSignedHeaders({
        method: "DELETE",
        path: "/v1/devices/data",
        rawBody: "",
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "del-exec-001"
      })
    });
    assert.equal(delRes.status, 200);
    const delJson = await delRes.json();
    assert.equal(delJson.deleted, true);
    assert.equal(delJson.keyId, keyId);
    assert.equal(delJson.deletedTelemetryCount, 1);
    assert.equal(delJson.deviceKeyRevoked, true);

    // Subsequent signed request with the revoked key MUST fail closed (401)
    const afterRes = await fetch(`${memSrv.baseUrl}/v1/sync/telemetry`, {
      method: "GET",
      headers: buildSignedHeaders({
        method: "GET",
        path: "/v1/sync/telemetry",
        rawBody: "",
        keyId,
        keyBytes,
        timestampMs: Date.now(),
        nonce: "del-after-001"
      })
    });
    assert.equal(afterRes.status, 401);
  } finally {
    await memSrv.close();
  }

  // 2. PostgreSQL adapter parameterized deleteDeviceData verification
  const mockPg = createMockPostgresExecutor();
  const pgStore = new PostgresControlPlaneStore({ query: mockPg.query });
  await pgStore.saveDeviceKey(keyId, keyBytes);
  await pgStore.ingestTelemetryBatch(keyId, [
    {
      recordTimestampMillis: 1_765_700_002_000,
      downloadMbps: 180,
      uploadMbps: 60,
      pingMs: 18,
      jitterMs: 3.0,
      networkType: "Wi-Fi",
      redactedNetworkLabel: "Redacted",
      serverRegion: "AUTO",
      dataUsedMb: 25
    }
  ]);
  await pgStore.saveDecisionEvaluation(keyId, {
    recordTimestampMillis: 1_765_700_002_000,
    overallScore: 88,
    tierGrade: "A",
    category: "Balanced",
    gamingReady: true,
    videoCallReady: true,
    streaming4kReady: true,
    slaDisputeRecommended: false,
    confidencePercent: 90,
    summaryReason: "Good link.",
    recommendedAction: "Keep monitoring.",
    evaluationSource: "CALIBRATED_RUBRIC",
    modelUsed: "calibrated-rubric-v1",
    evaluatedAtMillis: 1_765_700_003_000
  });
  const pgDel = await pgStore.deleteDeviceData(keyId);
  assert.equal(pgDel.deletedTelemetryCount, 1);
  assert.equal(pgDel.deletedDecisionCount, 1);
  assert.equal(pgDel.deviceKeyRevoked, true);
  assert.equal(await pgStore.getDeviceKey(keyId), null);
  assert.deepEqual(await pgStore.queryTelemetrySince(keyId, 0, 10), []);
  assert.deepEqual(await pgStore.queryDecisionEvaluations(keyId), []);

  // 3. Firestore REST adapter deleteDeviceData verification
  const fsCalls = [];
  const fsStore = new FirestoreRestControlPlaneStore({
    projectId: "pulsenet-test-proj",
    collectionPrefix: "pulsenet",
    tokenProvider: async () => "fake-gcp-token",
    fetchImpl: async (url, init = {}) => {
      fsCalls.push({ url, method: init.method ?? "GET" });
      if (url.endsWith(":runQuery")) {
        return {
          ok: true,
          status: 200,
          json: async () => [
            { document: { name: "projects/pulsenet-test-proj/databases/(default)/documents/pulsenet_telemetry_records/rec1" } },
            { document: { name: "projects/pulsenet-test-proj/databases/(default)/documents/pulsenet_telemetry_records/rec2" } }
          ]
        };
      }
      return { ok: true, status: 200, json: async () => ({}) };
    }
  });
  const fsDel = await fsStore.deleteDeviceData(keyId);
  assert.equal(fsDel.deletedTelemetryCount, 2);
  assert.equal(fsDel.deviceKeyRevoked, true);
  assert.equal(fsCalls.filter((c) => c.method === "DELETE").length, 3);
});





