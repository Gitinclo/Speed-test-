#!/usr/bin/env bash
set -euo pipefail

DRY_RUN=false
MANIFEST_PATH="pulsenet_speedtest_docs_manifest.md"

for arg in "$@"; do
  case "$arg" in
    --dry-run)
      DRY_RUN=true
      ;;
    --manifest=*)
      MANIFEST_PATH="${arg#*=}"
      ;;
    -h|--help)
      echo "Usage: $0 [--dry-run] [--manifest=pulsenet_speedtest_docs_manifest.md]"
      exit 0
      ;;
    *)
      echo "Unknown argument: $arg" >&2
      exit 1
      ;;
  esac
done

echo "=== Step 1: Auditing & removing 47 unrelated RPG/cultivation files ==="
UNRELATED_FILES=(
  "ALCHEMY_AND_PILLS.md" "ARTIFACT_FORGING.md" "ASCENSION_PROTOCOL.md"
  "AUCTION_HOUSE_MECHANICS.md" "BALANCE_PHILOSOPHY.md" "BEAST_COMPENDIUM.md"
  "BLOODLINE_INHERITANCE.md" "BREAKTHROUGH_MECHANICS.md" "CALAMITIES_AND_EXTINCTIONS.md"
  "COMBAT_FORMULAS.md" "COSMOLOGY.md" "CREATION_MYTH.md" "DAMAGE_TAXONOMY.md"
  "DEMONIC_VS_RIGHTEOUS_PATHS.md" "DUAL_CULTIVATION_AND_BONDS.md" "FACTION_DIPLOMACY.md"
  "FORBIDDEN_TECHNIQUES.md" "FORMATION_ARRAYS.md" "Four-Path Cultivation.md"
  "HEAVENLY_LAWS.md" "HERBOLOGY_INDEX.md" "in-game- economy -marketplace.md"
  "KARMA_AND_DAO.md" "LANGUAGE_AND_RUNES.md" "LORE.md" "MERIDIAN_SYSTEM.md"
  "MIND_DEMONS.md" "PHYSIQUES.md" "POCKET_REALMS_AND_GROTTOES.md" "QI_ECONOMY.md"
  "REALMS_AND_TIERS.md" "RELICS_AND_TREASURES.md" "REPUTATION_SYSTEM.md"
  "RNG_AND_SEEDING.md" "SECLUSION_AND_MEDITATION.md" "SECT_HIERARCHY.md"
  "SIMULATION_TICK_LOOP.md" "SOUL_IMPRINTING.md" "SPIRIT_ROOTS.md"
  "TALISMAN_INSCRIPTION.md" "TECHNIQUE_SYNERGIES.md" "TIMELINE_OF_ERAS.md"
  "TRIBULATION_SYSTEM.md" "WORLD_GEOGRAPHY.md"
  ".github/ISSUE_TEMPLATE/balance_feedback.md"
  ".github/ISSUE_TEMPLATE/lore_inconsistency.md"
  ".github/PULL_REQUEST_TEMPLATE/lore_addition.md"
)

DELETED_COUNT=0
for f in "${UNRELATED_FILES[@]}"; do
  if [[ -f "$f" ]]; then
    if [[ "$DRY_RUN" == "true" ]]; then
      echo "[dry-run] Would delete: $f"
    else
      rm -f "$f"
      echo "Deleted: $f"
    fi
    DELETED_COUNT=$((DELETED_COUNT + 1))
  fi
done
echo "Unrelated RPG files removed/matched: ${DELETED_COUNT}"

if [[ ! -f "$MANIFEST_PATH" ]]; then
  echo "Error: Manifest file not found at '$MANIFEST_PATH'." >&2
  exit 1
fi

echo "=== Step 2: Verifying / scaffolding PulseNet Speed-Test Markdown files ==="
CREATED_COUNT=0
EXISTING_COUNT=0

while IFS= read -r filepath; do
  [[ -z "$filepath" ]] && continue
  if [[ -f "$filepath" ]]; then
    EXISTING_COUNT=$((EXISTING_COUNT + 1))
    continue
  fi

  if [[ "$DRY_RUN" == "true" ]]; then
    echo "[dry-run] Would create: $filepath"
    CREATED_COUNT=$((CREATED_COUNT + 1))
    continue
  fi

  mkdir -p "$(dirname "$filepath")"
  title="$(basename "$filepath" .md | tr '_-' ' ')"
  cat <<EOF > "$filepath"
# ${title}

- **Status:** Active Specification
- **Component:** PulseNet High-Accuracy Speed Test Engine (\`com.aistudio.pulsenet.kxwrmq\`)
- **Owner:** Network Telemetry & Android Platform Team

## 1. Purpose & Scope
Define the engineering specification, invariants, and verification criteria for **${title}** within PulseNet.

## 2. Technical Specification
- Deterministic throughput units: decimal Mbps (\`1,000,000 bits/sec\`), monotonic \`System.nanoTime()\` clocking, \`Cache-Control: no-store, no-cache\`, and \`Accept-Encoding: identity\`.
- Local persistence via Room v7 (\`PulseNetDatabase\`) with WAL truncation compaction; release DEX target \`<= 7.0 MB\` under R8 Full Mode.

## 3. Verification & Telemetry
- Validate with \`gradle :app:testDebugUnitTest :app:minifyReleaseWithR8 --console=plain\` and Cloud Node 20 tests.
EOF
  CREATED_COUNT=$((CREATED_COUNT + 1))
done < <(grep -Eo '^[0-9]+\. `(docs/[^`]+\.md|\.github/[^`]+\.md)`' "$MANIFEST_PATH" | grep -Eo '(docs/[^`]+\.md|\.github/[^`]+\.md)')

echo "Done! Existing Markdown files preserved: ${EXISTING_COUNT}, newly scaffolded: ${CREATED_COUNT}."
