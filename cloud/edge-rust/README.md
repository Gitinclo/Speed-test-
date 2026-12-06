# PulseNet Optional Rust Single-Core Edge Module (`cloud/edge-rust/`)

This optional crate sits **alongside** (does not replace) PulseNet's Google Cloud India (`asia-south1`) Cloud Run control plane and default Cloudflare Edge payload routing. It provides a concrete Rust implementation and bare-metal blueprint for applying the techniques from *"16 Million Web Servers on Just ONE CPU Core"* to self-hosted speed-test payload nodes.

## Core Techniques Implemented

1. **16-Byte Compact Connection Descriptor (`ConnSlot`):** Compile-time verified `size_of::<ConnSlot>() == 16` stored in a pre-allocated `ConnSlabTable` with O(1) free-list reuse and zero per-connection heap allocations.
2. **Zero-Allocation High-Entropy Payload Slab (`RotatingPayloadSlab`):** Pre-allocated xorshift64* slab mirroring Android's `RotatingPayloadPool.kt` with `Cache-Control: no-store, no-cache` and `Content-Encoding: identity`.
3. **IPv6 AnyIP Addressing (`Ipv6AnyIpRange`):** Maps arbitrary virtual endpoint IDs across a locally routed IPv6 `/64`, bypassing the 65,535-port IPv4 limit.
4. **Kernel-Bypass Blueprint (`--features kernel-bypass` + `scripts/setup-ipv6-anyip-afxdp.sh`):** Pairs `smoltcp` userspace TCP with Linux `AF_XDP` single-queue zero-copy rings for bare-metal edge nodes when traffic crosses the Cloud Run/Cloudflare break-even threshold (see `docs/HIGH_DENSITY_EDGE_AND_COST_BLUEPRINT.md`).

## Local Build & Test (Requires Rust 1.75+)

```bash
cd cloud/edge-rust
cargo test
cargo run --release
```

Endpoints exposed: `GET /ping`, `GET /download?bytes=4194304`, `POST /upload`, `GET /metrics`.
