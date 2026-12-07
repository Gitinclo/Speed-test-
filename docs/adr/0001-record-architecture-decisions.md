# ADR-0001: Record Architecture Decisions

- **Status:** Accepted
- **Date:** 2026-04-12
- **Component:** PulseNet Engineering Governance

## Context
PulseNet spans Android Kotlin/Compose measurement physics, Room schema evolution, R8 Full Mode / Play Vitals memory optimization, recurring-only Play Billing 7.1.1, and a zero-dependency Node 20 Cloud Control Plane. Architectural decisions must remain discoverable for contributors and AI coding agents.

## Decision
We record significant architectural decisions as numbered Markdown Architecture Decision Records (ADRs) under `docs/12-runbooks-adrs/` (starting at `ADR-0002`) using the template in `docs/adr/TEMPLATE.md`.

## Consequences
Every major transport, serialization, rendering, persistence, billing, or memory decision has an explicit Context, Decision, Consequences, and Verification record.
