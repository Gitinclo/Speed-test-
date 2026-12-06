# PulseNet Post-Quantum Encryption & Harvest-Now-Decrypt-Later (HNDL) Audit & Migration Guide

**Last Updated:** `04/12/2026`  
**Scope:** Android Client (`com.aistudio.pulsenet.kxwrmq`), Node.js Control Plane (`cloud/control-plane/`), GCP Edge / Terraform (`infra/terraform/`), Optional Rust Edge (`cloud/edge-rust/`).

---

## 1. Threat Model: Why Post-Quantum Hardening Matters Today

Even before cryptographically relevant quantum computers (CRQCs) exist at scale, adversaries perform **Harvest Now, Decrypt Later (HNDL)** attacks: recording encrypted TLS network sessions today and storing them until future quantum hardware can retroactively recover classical RSA or elliptic-curve key exchanges via **Shor's algorithm**.

Quantum computing impacts cryptography asymmetrically:

| Cryptographic Primitive | Quantum Algorithm | Classical Security | Post-Quantum Effective Security | PulseNet Action |
|---|---|---|---|---|
| **RSA-2048 / ECDSA / X25519 KEX** | Shor's Algorithm | 112–128 bit | **Broken (Polynomial Time)** | Migrate TLS key exchange to hybrid **X25519MLKEM768** (NIST FIPS 203); track **ML-DSA** (FIPS 204) for certs |
| **AES-128-GCM** | Grover's Algorithm | 128 bit | **64 bit (Weakened)** | Prioritize **AES-256-GCM** & **ChaCha20-Poly1305** |
| **AES-256-GCM / ChaCha20-Poly1305** | Grover's Algorithm | 256 bit | **128 bit (Quantum-Resilient)** | Enforced in OkHttp TLS 1.3 policy & telemetry AEAD envelopes |
| **HMAC-SHA256 / HKDF-SHA256 / SHA-256** | Grover / BHT | 256 bit | **128 bit (Quantum-Resilient)** | Retained for request signing & domain-separated key derivation |

---

## 2. Verified Cryptographic Inventory in PulseNet

| Layer | Component | Algorithm / Mechanism | Quantum Posture |
|---|---|---|---|
| **Android Key Storage** | `DeviceKeyVault` (`AndroidKeyStore`) | 256-bit per-install master secret wrapped by hardware-backed **AES-256-GCM** (`StrongBox` on API 28+ → `TEE` → labeled software fallback in JVM tests) with transparent migration from legacy plaintext preferences & epoch-tracked rotation | **Quantum-Resilient (128-bit PQ symmetric)** |
| **Android Request Signing** | `TelemetryIntegritySigner` | Per-device 256-bit **HMAC-SHA256** over canonical `METHOD\|PATH\|TS\|NONCE\|BODY_SHA256` with ±300s window & single-use replay nonces | **Quantum-Resilient (128-bit PQ symmetric)** |
| **Telemetry Sync Confidentiality** | `PayloadEnvelopeCipher` + `cloud/control-plane/lib/envelopeCrypto.mjs` | **HKDF-SHA256** (`info="pulsenet-telemetry-aead-v1"`, `salt=keyId`) deriving an independent 256-bit **AES-256-GCM** key; 96-bit CSPRNG IV; 128-bit GCM tag; AAD bound to `v1\|keyId\|timestamp\|nonce\|method\|path` | **HNDL-Mitigated (128-bit PQ symmetric defense-in-depth)** |
| **Android Transport TLS** | `HybridTlsTransportPolicy` (`SpeedTestEngine.defaultOkHttpClient()`) | Hybrid **TLS 1.3** priority (`TLS_AES_256_GCM_SHA384`, `TLS_CHACHA20_POLY1305_SHA256`, `TLS_AES_128_GCM_SHA256`) with safe fallback to modern ECDHE-AEAD TLS 1.2; cleartext blocked by `network_security_config.xml` | **Hybrid Transition / Ready** |
| **Live PQC Diagnostics** | `TlsPqcReadinessInspector` + `TlsPqcReadinessCard` (Module 6) | Inspects live HTTPS handshake, X.509 certificate key/expiry, Cloudflare `/cdn-cgi/trace` negotiated `kex=` (`X25519MLKEM768`), and Control Plane `/v1/security/crypto-posture`; outputs deterministic `0–100` HNDL score | **Live Operational Verification** |
| **Cloud Control Plane** | `cloud/control-plane/server.mjs` | Hybrid envelope ingress (`POST /v1/sync/telemetry`), optional encrypted egress (`GET /v1/sync/telemetry` with `X-PulseNet-Accept-Encryption`), `GET /v1/security/crypto-posture`, HSTS (`max-age=63072000; includeSubDomains; preload`), optional native TLS 1.3 listener (`X25519MLKEM768:X25519:P-256:P-384`) | **Hybrid-Ready + Strict Mode Toggle** |
| **GCP Edge Policy** | `infra/terraform/main.tf` | `google_compute_ssl_policy.pulsenet_pqc_tls13` (`RESTRICTED`, `min_tls_version = "TLS_1_3"`) paired with Google Frontend automatic hybrid `X25519MLKEM768` negotiation | **Quantum-Ready Edge KEX** |

---

## 3. Hybrid Compatibility & Rollout Controls

PulseNet implements **Hybrid TLS 1.3 PQC with safe fallback** so security upgrades roll out cleanly without breaking custom speed-test servers or staged app updates:

1. **Telemetry Envelope Encryption (`POST` / `GET /v1/sync/telemetry`):**
   - **Android default:** `payloadEncryptionEnabled = true` (user-configurable in **Settings → Cloud Control Plane → Hardware Key Vault & AEAD Sync**).
   - **Server default:** `PULSENET_REQUIRE_PAYLOAD_ENCRYPTION=false` (accepts both `aes-256-gcm-hkdf-v1` encrypted envelopes and legacy signed plaintext batches).
   - **Strict enforcement cutover:** Set `PULSENET_REQUIRE_PAYLOAD_ENCRYPTION=true` in Cloud Run once all deployed clients are upgraded; unencrypted batches will be rejected with HTTP `400`.
2. **Device Key Rotation Runbook:**
   - Users rotate their local 256-bit hardware-wrapped key from **Settings → Cloud Control Plane → Rotate Device Key**.
   - Key rotation increments the local epoch counter (`E1 -> E2`), wraps the fresh key in `AndroidKeyStore`, scrubs legacy plaintext storage, and updates the displayed `keyId` fingerprint.
   - When `PULSENET_REQUIRE_REGISTERED_KEYS=true` is enabled on the control plane, register the new `keyId` via `POST /v1/devices/register` before the next sync.

---

## 4. Phased NIST PQC Migration Roadmap (2026–2030)

- **Phase 1 — Implemented (2026):**
  - Hardware-backed Android Keystore wrapping (`StrongBox` / `TEE`) + transparent legacy key migration + epoch-tracked rotation.
  - Domain-separated `HKDF-SHA256` + `AES-256-GCM` application-layer telemetry envelope encryption (`aes-256-gcm-hkdf-v1`) on both Android and Node.js.
  - OkHttp Hybrid TLS 1.3 256-bit AEAD transport policy + GCP Terraform `TLS_1_3` SSL policy + live Diagnostics Module 6 TLS & PQC Readiness Scanner.
- **Phase 2 — Strict Enforcement (2026–2027):**
  - Flip `PULSENET_REQUIRE_PAYLOAD_ENCRYPTION=true` in production Cloud Run (`infra/terraform/main.tf`) after mobile fleet adoption exceeds 99%.
  - Upgrade container base image to Node.js LTS linked with OpenSSL 3.5+ for native ML-KEM-768 (`X25519MLKEM768`) in self-hosted TLS deployments.
- **Phase 3 — Post-Quantum Signatures & Certificates (2027–2030):**
  - Adopt NIST FIPS 204 (**ML-DSA**) / hybrid certificate chains as public WebPKI CAs and Android Trust Store roll out PQC root certificates.
  - Evaluate ML-KEM-1024 for long-retention compliance exports once NIST / CNSA 2.0 mandates take effect.
