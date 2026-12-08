# PulseNet Dependabot PR Triage & Merge-Order Guide

> **Scope:** Operational playbook for triaging open Dependabot pull requests (including batch `#1`–`#21`) and maintaining `.github/dependabot.yml` without breaking PulseNet's verified Android toolchain or CI gates.

---

## 1. What Happens When `.github/dependabot.yml` Lands on `main`

PulseNet's `.github/dependabot.yml` enforces **grouped weekly updates** (`monday`) and **explicit toolchain pinning**:

| Ecosystem | Group Name | PR Cap | Protected / Ignored Updates |
| --- | --- | :---: | --- |
| **Gradle (`gradle/libs.versions.toml`)** | `android-minor-patch` | `3` | AGP (`com.android.application`, `com.android.tools.build:*`), Kotlin (`org.jetbrains.kotlin*`), KSP (`com.google.devtools.ksp*`), Jetpack Compose (`androidx.compose*`), Room (`androidx.room:*`), Google Services (`com.google.gms:*`), Firebase BOM (`com.google.firebase:firebase-bom`), unused commented-out catalog entries (`coil`, `retrofit`, `moshi`, `logging-interceptor`, `accompanist`, `play-services-location`, `camera`), and all `semver-major` jumps. |
| **GitHub Actions (`.github/workflows/`)** | `github-actions-all` | `2` | None — Dependabot preserves immutable 40-char commit SHA pins automatically; `scripts/verify_repo_consistency.mjs` enforces 100% SHA pinning in CI. |
| **Docker (`cloud/control-plane/Dockerfile`)** | `control-plane-node20-alpine` | `1` | `node` `semver-major` jumps (keeps container on the Node `20.x` LTS Alpine line matching CI). |
| **npm (`tests/firestore-rules/`)** | `firestore-rules-tooling` | `2` | All `semver-major` jumps (`firebase-tools`, `@firebase/rules-unit-testing`). |

> **Automatic Cleanup Behavior:** Once the updated `.github/dependabot.yml` is pushed to `main`, Dependabot re-scans open PRs `#1`–`#21` on its next cycle, **automatically closes** PRs matching newly ignored packages or superseded by a group, and consolidates remaining eligible bumps into at most **1 grouped PR per ecosystem**.

---

## 2. Immediate Triage Rules for Open PRs (`#1`–`#21`)

### Close Immediately (Do Not Merge)
Close any open PR that touches any of the following:
- **Core Android Toolchain:** AGP, Kotlin, KSP, Room, Compose BOM, Firebase BOM, or Google Services plugin — these versions are validated together as a tested matrix (`AGP 9.1.1` / `Kotlin 2.4.21` / `KSP 2.3.5` / `Room 2.7.0` / `Compose BOM 2024.09.00` / `Firebase BOM 35.1.0`).
- **Unused / Commented-Out Catalog Libraries:** `moshi`, `retrofit`, `coil`, `accompanist`, `camera*`, `play-services-location`, `logging-interceptor`.
- **Major Runtime/Tooling Jumps:** `node:22+` / `node:24+` in `cloud/control-plane/Dockerfile`, or major bumps to `firebase-tools` / `@firebase/rules-unit-testing`.

### Safe 4-Stage Merge Order (For Remaining Eligible / Grouped PRs)
Merge eligible PRs one stage at a time, letting `main` CI go green before advancing:

1. **Stage 1 — GitHub Actions (`github-actions-all`)**
   - Confirm every `uses:` line remains pinned to a 40-char commit SHA.
   - Required green checks: `Test, Lint & Build` (includes `scripts/verify_repo_consistency.mjs`), `Firestore Security Rules Emulator Tests`, `Node 20 Tests, Coverage & Container Hardening`.
2. **Stage 2 — Control Plane Docker (`control-plane-node20-alpine`)**
   - Confirm `FROM node:20.x.y-alpine...` remains on Node 20 LTS.
   - Required green checks: `Node 20 Tests, Coverage & Container Hardening` (Docker `/healthz` smoke test + Trivy `CRITICAL,HIGH` zero-fail scan).
3. **Stage 3 — Firestore Rules npm (`firestore-rules-tooling`)**
   - Confirm both `tests/firestore-rules/package.json` and `tests/firestore-rules/package-lock.json` are updated together.
   - Required green checks: `Firestore Security Rules Emulator Tests` (`npm ci` + emulator suite).
4. **Stage 4 — Non-Toolchain Android Libraries (`android-minor-patch`)**
   - Confirm `gradle/libs.versions.toml` diff contains only minor/patch updates to active non-toolchain libraries (e.g., `okhttp`, `datastore`, `work`, `play-billing-ktx`, `credentials`, `robolectric`).
   - Required green checks: `Test, Lint & Build` (all `143` Android tests, `lintDebug`, `compileReleaseKotlin`, `minifyReleaseWithR8`), plus verify release `classes.dex` stays `<= 8.0 MB`.

---

## 3. Fast GitHub CLI & PR Comment Commands

Inspect all open Dependabot PRs from your terminal (requires authenticated `gh` CLI):

```bash
gh pr list --repo Gitinclo/Speed-test- --author "app/dependabot" --state open --limit 30 \
  --json number,title,headRefName,statusCheckRollup \
  --template '{{range .}}#{{.number}}  {{.title}}  ({{.headRefName}}){{"\n"}}{{end}}'
```

Close any PR touching a pinned toolchain package or unused dependency without waiting for Dependabot's next schedule:

```bash
# Replace <PR_NUMBER> after inspecting the list above
gh pr comment <PR_NUMBER> --repo Gitinclo/Speed-test- --body "@dependabot close"
```

Rebase a queued grouped PR onto `main` after merging an earlier stage:

```bash
gh pr comment <PR_NUMBER> --repo Gitinclo/Speed-test- --body "@dependabot rebase"
```

---

## 4. Rollback & Intentional Toolchain Upgrades

- **If a merged dependency PR degrades DEX size (`> 8 MB`), lint, or tests:** Revert the single grouped merge commit immediately (`git revert -m 1 <merge_sha>`) so `main` stays green.
- **When intentionally upgrading the pinned Android toolchain (AGP/Kotlin/KSP/Room/Compose):** Do so in a dedicated manual PR—never via ungrouped Dependabot bumps—and run the full pre-commit gate in [`AGENTS.md`](../AGENTS.md) (`verify_repo_consistency.mjs`, `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:compileReleaseKotlin`, `:app:minifyReleaseWithR8`, and `:app:assembleDebug`).
