import test from "node:test";
import assert from "node:assert/strict";
import { createControlPlaneServer } from "../server.mjs";
import { assertSafePublicHttpsUrl, hmacSha256Hex, sha256Hex } from "../lib/security.mjs";

async function startTestServer(options = {}) {
  const ctx = createControlPlaneServer(options);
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

test("assertSafePublicHttpsUrl blocks HTTP, loopback, RFC1918, CGNAT, and metadata hosts", () => {
  assert.equal(assertSafePublicHttpsUrl("http://example.com").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://127.0.0.1/hook").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://169.254.169.254/latest").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://10.0.0.5/api").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://100.64.0.1/api").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://metadata.google.internal").ok, false);
  assert.equal(assertSafePublicHttpsUrl("https://pulsenet-api-asia-south1.run.app").ok, true);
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
    const stored = srv.store.queryTelemetrySince(keyId, 0, 10);
    assert.equal(stored.length, 1);
    assert.ok(!stored[0].redactedNetworkLabel.includes("admin@example.com"));
    assert.ok(!stored[0].redactedNetworkLabel.includes("192.168.1.10"));
  } finally {
    await srv.close();
  }
});

test("Play RTDN webhook enforces bearer auth, deduplicates messageId, and backs /v1/billing/verify", async () => {
  const rtdnToken = "test-rtdn-secret-token";
  const keyId = "devkey999888";
  const keyBytes = Buffer.alloc(32, 0x55);
  const srv = await startTestServer({
    rtdnWebhookToken: rtdnToken,
    registeredDeviceKeys: new Map([[keyId, keyBytes]])
  });

  try {
    const purchaseToken = "play-token-xyz-987654";
    const rtdnData = Buffer.from(
      JSON.stringify({
        eventTimeMillis: 1733300050000,
        subscriptionNotification: {
          notificationType: 4, // PURCHASED -> ACTIVE
          purchaseToken,
          subscriptionId: "pulsenet_pro_annual",
          expiryTimeMillis: 1764836050000
        }
      })
    ).toString("base64");

    const envelope = JSON.stringify({
      message: { messageId: "pubsub-msg-001", data: rtdnData }
    });

    // Unauthorized request must fail
    const unauth = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: envelope
    });
    assert.equal(unauth.status, 401);

    // Authorized RTDN applies ACTIVE entitlement
    const okRtdn = await fetch(`${srv.baseUrl}/v1/billing/rtdn`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${rtdnToken}`
      },
      body: envelope
    });
    assert.equal(okRtdn.status, 200);
    const rtdnJson = await okRtdn.json();
    assert.equal(rtdnJson.applied, true);
    assert.equal(rtdnJson.entitlement.authoritativeStatus, "ACTIVE");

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
    const unregHeaders = buildSignedHeaders({
      method: "POST",
      path: "/v1/sync/telemetry",
      rawBody: payload,
      keyId,
      keyBytes,
      timestampMs: Date.now(),
      nonce: "nonce-unreg-0001"
    });
    const unregResp = await fetch(`${srv.baseUrl}/v1/sync/telemetry`, {
      method: "POST",
      headers: unregHeaders,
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
