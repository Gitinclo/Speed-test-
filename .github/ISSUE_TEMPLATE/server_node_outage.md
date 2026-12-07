---
name: Server Node or Edge PoP Outage
about: Report unreachable test nodes, TLS certificate errors, HTTP 503 overload, or Anycast routing anomalies
title: "[Node Outage] "
labels: ["infrastructure", "outage"]
assignees: []
---

## 1. Affected Endpoint / Region
- **Node Hostname / PoP / Region (e.g., `asia-south1`, Mumbai):**
- **Failure Type:** Timeout / HTTP 503 / TLS Handshake / High RTT Tromboning / DNS Failure
- **IP Family:** IPv4 / IPv6 / Dual-Stack
- **First Observed (UTC):**

## 2. Diagnostic Evidence (Redacted)
- **PulseNet Error Code / Sealed `NetworkDiagnosticError`:**
- **Multi-Region Latency Comparison:**
- **Control Plane `/healthz` or `/v1/runtime/footprint` Status (if applicable):**

## 3. Impact Assessment
- [ ] Single ISP / ASN affected
- [ ] Multiple ISPs / Regional outage
- [ ] Control Plane telemetry sync or Play Billing verification impacted
