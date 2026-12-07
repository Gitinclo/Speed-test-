---
name: RAM, ROM or Play Vitals Regression
about: Report PSS/RSS memory spikes, DEX size regression, 16 KB alignment failure, or Room WAL storage bloat
title: "[Vitals/Memory] "
labels: ["performance", "ram-rom-vitals"]
assignees: []
---

## 1. Regression Summary
Describe the observed RAM, ROM, DEX size, or Android Vitals threshold violation.

## 2. Measured Footprint vs. PulseNet Budgets
| Metric | PulseNet Budget | Observed Value |
| --- | --- | --- |
| Foreground Steady PSS / RSS | `<= 90 MB` | |
| Background Trimmed PSS | `<= 45 MB` | |
| Release `classes.dex` Size (R8 Full Mode) | `<= 7.5 MB` (baseline `7.0 MB`) | |
| `pulsenet.db` + `-wal` Disk Footprint | Auto-compacted (`<= 500` health rows) | |
| Share Cache (`shared_reports`) | `<= 8 MB` / `<= 15` files | |
| 16 KB ELF Page Alignment | Required (`useLegacyPackaging = false`) | |

## 3. Reproduction & Diagnostics
- **Device RAM Tier:** 4 GB / 6 GB / 8 GB / 12 GB+
- **Diagnostics Module 8 (RAM & ROM Vitals Monitor) Status:**
- **Build Type:** Release (R8 Full Mode) / Debug
- **Steps to Trigger (e.g., 50-test soak, background trim, PDF/Vision export):**
