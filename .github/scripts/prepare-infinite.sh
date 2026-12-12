#!/usr/bin/env bash
# Checks out infinite-core and applies the Android tunnel-name patch.
#
# The daemon build and the host tests share this so both run on exactly the
# source a phone gets, and the ref is a commit rather than a branch: an upstream
# push cannot change what an old tag builds.
#
# usage: prepare-infinite.sh [dest]
# Env:   INFINITE_REF (commit; pinned below)

set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
upstream="${1:-${UPSTREAM_DIR:-$root/native/upstream}}"
infinite_ref="${INFINITE_REF:-d73724065723d054428375c37ca5acfce412f0b2}"
upstream_url="https://gitlab.com/jekooo/opencode-infinite.git"

fetch_ref() {
  # A shallow fetch by commit works on GitLab for reachable commits; if a server
  # refuses it, a full fetch of main still lands the pinned commit.
  git -C "$upstream" fetch --quiet --depth 1 origin "$infinite_ref" \
    || git -C "$upstream" fetch --quiet origin main
}

if [ ! -d "$upstream/.git" ]; then
  rm -rf "$upstream"
  mkdir -p "$(dirname "$upstream")"
  git init --quiet "$upstream"
  git -C "$upstream" remote add origin "$upstream_url"
  fetch_ref
elif [ "$(git -C "$upstream" rev-parse HEAD 2>/dev/null || true)" != "$infinite_ref" ]; then
  fetch_ref
fi
git -C "$upstream" checkout --quiet "$infinite_ref"

echo "infinite-core at $(git -C "$upstream" rev-parse HEAD) (wanted $infinite_ref)"
python3 "$root/.github/scripts/patch-android-warp.py" "$upstream"
