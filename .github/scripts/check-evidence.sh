#!/usr/bin/env bash
# Fails when a documented verification cites a run that is not green.
#
# A docs-only push skips the APK job, so this is the cheap job that runs instead:
# it reads the machine-readable marker in docs/VERIFICATION.md and asks GitHub
# for each cited run's conclusion.
#
#   <!-- verified-runs: 1234567890 1234567891 -->
#
# Historical failures belong in prose, not in the marker.

set -euo pipefail

file="${1:-docs/VERIFICATION.md}"
repo="${GITHUB_REPOSITORY:-XKILLER2006Y/oc-infinite-android}"

if [ ! -f "$file" ]; then
  echo "missing $file"
  exit 1
fi

marker="$(grep -oE '<!-- verified-runs:[^>]*-->' "$file" | head -1 || true)"
if [ -z "$marker" ]; then
  echo "no verified-runs marker in $file"
  exit 1
fi

ids="$(printf '%s\n' "$marker" | sed -E 's/.*verified-runs:([^>]*)-->.*/\1/' | tr ' ' '\n' | grep -E '^[0-9]{8,}$' | sort -u || true)"
if [ -z "$ids" ]; then
  echo "the verified-runs marker names no run ids"
  exit 1
fi

fail=0
count=0
for id in $ids; do
  count=$((count + 1))
  conclusion="$(gh api "repos/$repo/actions/runs/$id" --jq '.conclusion' 2>/dev/null || echo missing)"
  echo "run $id: $conclusion"
  if [ "$conclusion" != "success" ]; then
    fail=1
  fi
done

if [ "$count" -eq 0 ]; then
  echo "no run ids checked"
  exit 1
fi

if [ "$fail" -ne 0 ]; then
  echo "a documented run is not green; fix the claim or the run"
  exit 1
fi

echo "all $count documented runs are green"
