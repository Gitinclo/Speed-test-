# NODE BANDWIDTH BILLING QUOTAS

| Field | Value |
| --- | --- |
| **Status** | Active Engineering Specification |
| **Domain** | Server Infrastructure, Anycast & Routing |
| **Component** | PulseNet Cloud Control Plane (asia-south1), Terraform IaC & Optional Rust Edge Node |
| **Owner** | Edge Infrastructure & Cloud Control Plane Team |
| **Implementation Alignment** | Implemented (GCP Control Plane + Rust Edge Crate + Terraform IaC; Multi-PoP Bare-Metal Blueprint) |
| **Target Toolchain** | Android SDK 36 (minSdk 26) • Kotlin 2.4.21 • Room v7 • OkHttp 4.10.0 • Play Billing 7.1.1 • Node 20 |

## 1. Purpose & Scope
This specification defines the engineering design, mathematical/protocol boundaries, security invariants, and verification gates for **NODE BANDWIDTH BILLING QUOTAS** within **PulseNet** (`com.aistudio.pulsenet.kxwrmq`).

## 2. Topic-Specific Design & PulseNet Contracts
- Google Play Billing 7.1.1 enforces recurring-only plans (Lifetime Pass permanently removed), 9-state `SubscriptionStateMachine`, append-only `billing_audit_ledger`, 64-hex server verification signatures, and Google OIDC `RS256` RTDN validation.

## 3. Domain Invariants & Engineering Guardrails
- Control plane runs as zero-dependency **Node.js 20** on GCP Cloud Run (`asia-south1`, Mumbai) with fail-closed startup secret checks in `NODE_ENV=production`.
- Rate limiting uses a zero-GC typed-array ring-slab limiter (`slabRingLimiter.mjs`, 16 bytes metadata per slot, deterministic LRU eviction) plus `/v1/runtime/footprint` introspection.
- Optional single-core bare-metal edge crate (`cloud/edge-rust/`) provides 16-byte `ConnSlot` slabs, rotating high-entropy payload slabs, and IPv6 AnyIP `/64` addressing to bypass the 65,535 IPv4 ephemeral port ceiling.
- Billing IAM (`roles/billing.projectManager`) is strictly isolated to `pulsenet-killswitch-sa` and never attached to `pulsenet-control-plane-sa`.
- Spend kill-switch defaults to dry-run (`KILL_SWITCH_ARMED=false`) with Firestore-persisted velocity alert tracking.

## 4. PulseNet Codebase & Artifact Mapping
- `cloud/control-plane/server.mjs`
- `cloud/control-plane/lib/slabRingLimiter.mjs`
- `cloud/control-plane/lib/firestoreStore.mjs`
- `cloud/edge-rust/src/lib.rs`
- `cloud/edge-rust/src/main.rs`
- `infra/terraform/main.tf`

## 5. Verification, Calibration & Telemetry Gates
- Zero-dependency Cloud Control Plane & Kill-Switch tests: `node --test --experimental-test-coverage cloud/control-plane/test/*.test.mjs cloud/spend-killswitch/test/*.test.mjs`
- Syntax gate: `node --check cloud/control-plane/server.mjs cloud/control-plane/lib/*.mjs cloud/spend-killswitch/index.mjs cloud/spend-killswitch/lib/*.mjs`
- OpenAPI 3.1.0 contract alignment checked against `docs/openapi.yaml` and `infra/terraform/main.tf`.
