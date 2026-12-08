#!/usr/bin/env node
/**
 * PulseNet Automated Repository Consistency & Release Hygiene Gate.
 * Zero-dependency Node 20+ verifier wired into GitHub CI to prevent drift
 * between code, Room schemas, OpenAPI specs, release guards, workflows, and docs.
 */
import fs from "node:fs";
import path from "node:path";

const failures = [];
const checks = [];

function check(name, fn) {
  try {
    const detail = fn();
    checks.push({ name, detail: detail || "OK" });
  } catch (err) {
    failures.push({ name, error: err instanceof Error ? err.message : String(err) });
  }
}

// 1. Room @Database version == exported JSON schema
let roomVersion = null;
check("Room version & schema snapshot", () => {
  const dbSrc = fs.readFileSync(
    "app/src/main/java/com/example/data/local/PulseNetDatabase.kt",
    "utf8"
  );
  const m = dbSrc.match(/version\s*=\s*(\d+)/);
  if (!m) throw new Error("Could not parse @Database(version = ...) in PulseNetDatabase.kt");
  roomVersion = Number(m[1]);
  const schemaPath = `app/schemas/com.example.data.local.PulseNetDatabase/${roomVersion}.json`;
  if (!fs.existsSync(schemaPath)) {
    throw new Error(`Missing exported Room schema snapshot: ${schemaPath}`);
  }
  const schema = JSON.parse(fs.readFileSync(schemaPath, "utf8"));
  if (schema?.database?.version !== roomVersion) {
    throw new Error(
      `Schema JSON version (${schema?.database?.version}) != @Database version (${roomVersion})`
    );
  }
  return `v${roomVersion} (${schemaPath})`;
});

// 2. Release App Check & Firebase fail-closed build guards
check("Release App Check & Firebase fail-closed guards", () => {
  const gradle = fs.readFileSync("app/build.gradle.kts", "utf8");
  if (/\bimplementation\s*\(\s*libs\.firebase\.appcheck\.debug\s*\)/.test(gradle)) {
    throw new Error("firebase.appcheck.debug must use debugImplementation, not implementation");
  }
  if (!/\bdebugImplementation\s*\(\s*libs\.firebase\.appcheck\.debug\s*\)/.test(gradle)) {
    throw new Error("Missing debugImplementation(libs.firebase.appcheck.debug) in app/build.gradle.kts");
  }
  for (const required of [
    "verifyReleaseSigningEnv",
    "verifyReleaseFirebaseConfig",
    "isMinifyEnabled = true",
    "isShrinkResources = true",
    "useLegacyPackaging = false",
  ]) {
    if (!gradle.includes(required)) {
      throw new Error(`app/build.gradle.kts missing required release guard: ${required}`);
    }
  }
  const releaseInstaller = fs.readFileSync(
    "app/src/release/java/com/example/data/ai/VariantAppCheckInstaller.kt",
    "utf8"
  );
  if (releaseInstaller.includes("DebugAppCheckProviderFactory")) {
    throw new Error("Release App Check installer must never reference DebugAppCheckProviderFactory");
  }
  return "debugImplementation isolated + verifyReleaseFirebaseConfig active";
});

// 3. Documentation consistency (no stale Room v7 or 7.0 MB DEX claims in active root/index docs)
check("Documentation version & metric consistency", () => {
  const docsToCheck = ["README.md", "docs/README.md", "AGENTS.md", "AUDIT_REPORT.md"];
  for (const docPath of docsToCheck) {
    const text = fs.readFileSync(docPath, "utf8");
    if (/\bRoom v7\b/i.test(text) || /v1[–-]v7/.test(text)) {
      throw new Error(`Stale Room v7 reference found in ${docPath}`);
    }
    if (/\b7\.0 MB\b/.test(text)) {
      throw new Error(`Stale 7.0 MB DEX reference found in ${docPath}`);
    }
  }
  const readme = fs.readFileSync("README.md", "utf8");
  if (roomVersion && !readme.includes(`v${roomVersion}`)) {
    throw new Error(`README.md does not reference current Room v${roomVersion}`);
  }
  return `${docsToCheck.length} active docs aligned with Room v${roomVersion}`;
});

// 4. OpenAPI path count parity
check("OpenAPI 3.1.0 path count parity", () => {
  const openapi = fs.readFileSync("docs/openapi.yaml", "utf8");
  const pathMatches = openapi.match(/^  \/[^\s:]+:/gm) || [];
  const pathCount = pathMatches.length;
  if (pathCount < 19) {
    throw new Error(`Expected >= 19 documented OpenAPI paths, found ${pathCount}`);
  }
  const readme = fs.readFileSync("README.md", "utf8");
  if (!readme.includes(`${pathCount} documented OpenAPI paths`) && !readme.includes(`${pathCount} OpenAPI paths`)) {
    throw new Error(`README.md path count does not match docs/openapi.yaml (${pathCount} paths)`);
  }
  return `${pathCount} documented OpenAPI paths match README.md`;
});

// 5. Workspace hygiene: zero leftover AI Studio paste dumps
check("Workspace paste/dump hygiene", () => {
  const pasteDir = "public/assets/aistudio";
  if (fs.existsSync(pasteDir)) {
    const leftover = fs.readdirSync(pasteDir).filter((f) => !f.startsWith("."));
    if (leftover.length > 0) {
      throw new Error(`Untracked paste/dump artifacts in ${pasteDir}: ${leftover.join(", ")}`);
    }
  }
  return "0 leftover files in public/assets/aistudio";
});

// 6. 100% immutable SHA pinning across all GitHub Actions workflows
check("GitHub Actions 40-char SHA pinning", () => {
  const wfDir = ".github/workflows";
  let total = 0;
  const unpinned = [];
  for (const file of fs.readdirSync(wfDir)) {
    if (!file.endsWith(".yml") && !file.endsWith(".yaml")) continue;
    const content = fs.readFileSync(path.join(wfDir, file), "utf8");
    for (const m of content.matchAll(/uses:\s*([^\s#]+)/g)) {
      const ref = m[1];
      if (ref.startsWith("./")) continue;
      total++;
      if (!/@[0-9a-f]{40}$/.test(ref)) {
        unpinned.push(`${file}: ${ref}`);
      }
    }
  }
  if (unpinned.length > 0) {
    throw new Error(`Unpinned GitHub Actions found: ${unpinned.join("; ")}`);
  }
  return `${total}/${total} workflow action references pinned to commit SHAs`;
});

// 7. Secret hygiene scan across code, cloud, infra, scripts, workflows, and docs
check("Zero hardcoded secrets or private keys", () => {
  const secretRegex =
    /(AIza[0-9A-Za-z\-_]{35}|sk-[A-Za-z0-9]{20,}|ghp_[A-Za-z0-9]{36}|-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----)/;
  const roots = ["app/src", "cloud", "infra", "docs", ".github", "scripts"];
  const hits = [];

  function walk(dir) {
    for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, ent.name);
      if (ent.isDirectory()) {
        if (["node_modules", "build", ".gradle", ".git", "target"].includes(ent.name)) continue;
        walk(full);
      } else if (
        ent.isFile() &&
        /\.(kt|java|xml|mjs|js|ts|json|yml|yaml|tf|md|sh|example|rules|rs|toml)$/i.test(ent.name)
      ) {
        if (full === "scripts/verify_repo_consistency.mjs") continue;
        const content = fs.readFileSync(full, "utf8");
        if (secretRegex.test(content)) hits.push(full);
      }
    }
  }

  for (const root of roots) {
    if (fs.existsSync(root)) walk(root);
  }
  if (hits.length > 0) {
    throw new Error(`Potential secret/private key detected in: ${hits.join(", ")}`);
  }
  return "clean across app/src, cloud, infra, docs, .github, scripts";
});

// 8. Governance & observability baseline artifacts present
check("Governance & observability baseline files", () => {
  const requiredFiles = [
    ".github/CODEOWNERS",
    "infra/terraform/observability.tf",
    "docs/OBSERVABILITY_AND_SLO_BASELINE.md",
    "docs/PLAY_STORE_LAUNCH_GUIDE.md",
    "docs/DEPENDABOT_PR_TRIAGE_GUIDE.md",
  ];
  const missing = requiredFiles.filter((f) => !fs.existsSync(f));
  if (missing.length > 0) {
    throw new Error(`Missing governance/observability files: ${missing.join(", ")}`);
  }
  return `${requiredFiles.length} governance & observability files verified`;
});

// 9. Dependabot grouping & Android toolchain pinning guardrails
check("Dependabot grouping & Android toolchain pinning", () => {
  const dependabot = fs.readFileSync(".github/dependabot.yml", "utf8");
  for (const requiredGroup of [
    "android-minor-patch:",
    "github-actions-all:",
    "control-plane-node20-alpine:",
    "firestore-rules-tooling:",
  ]) {
    if (!dependabot.includes(requiredGroup)) {
      throw new Error(`.github/dependabot.yml missing expected update group: ${requiredGroup}`);
    }
  }
  for (const requiredIgnore of [
    "com.android.application",
    "org.jetbrains.kotlin*",
    "com.google.devtools.ksp*",
    "androidx.compose*",
    "androidx.room:*",
    "version-update:semver-major",
  ]) {
    if (!dependabot.includes(requiredIgnore)) {
      throw new Error(`.github/dependabot.yml missing toolchain/major ignore rule: ${requiredIgnore}`);
    }
  }
  return "4 grouped ecosystems + pinned Android toolchain ignores active";
});

for (const c of checks) {
  console.log(`[PASS] ${c.name}: ${c.detail}`);
}

if (failures.length > 0) {
  for (const f of failures) {
    console.error(`[FAIL] ${f.name}: ${f.error}`);
  }
  process.exit(1);
}

console.log(`REPO_CONSISTENCY_PASS (${checks.length}/${checks.length} checks passed)`);
