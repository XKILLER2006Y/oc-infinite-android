#!/usr/bin/env bash
# Stages everything the APK needs to run the engine on the phone:
#
#   app/src/main/assets/engine/**        the OpenCode bundle (opencode.mjs + assets)
#   app/src/main/assets/cacert.pem       Mozilla roots; Android has no OpenSSL store
#   app/src/main/jniLibs/<abi>/lib*.so   Termux Node + its shared libraries
#
# Both archives are release assets, so the app repository never stores 130 MB of
# binaries. Called by android.yml and device.yml before Gradle runs.
#
# usage: fetch-engine.sh [engine-tag] [runtime-tag]

set -euo pipefail

engine_tag="${1:-${ENGINE_TAG:-engine-v0.1.0}}"
runtime_tag="${2:-${RUNTIME_TAG:-runtime-v0.1.0}}"
repo="${REPO:-XKILLER2006Y/oc-infinite-android}"
base="https://github.com/$repo/releases/download"

root="$(cd "$(dirname "$0")/../.." && pwd)"
app="$root/app/src/main"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

echo "engine  <- $engine_tag"
curl -fsSL -o "$tmp/engine.tar.gz" "$base/$engine_tag/oc-engine-android-arm64.tar.gz"
mkdir -p "$app/assets/engine"
tar -xzf "$tmp/engine.tar.gz" -C "$app/assets/engine"

echo "cacert  <- curl.se"
curl -fsSL -o "$app/assets/cacert.pem" https://curl.se/ca/cacert.pem

for pair in "arm64-v8a:aarch64" "x86_64:x86_64"; do
  abi="${pair%%:*}"
  arch="${pair##*:}"
  echo "runtime <- $abi ($arch)"
  mkdir -p "$app/jniLibs/$abi"
  curl -fsSL -o "$tmp/rt-$abi.tar.gz" "$base/$runtime_tag/node-runtime-$arch.tar.gz"
  tar -xzf "$tmp/rt-$abi.tar.gz" -C "$app/jniLibs/$abi"
done

echo "=== checks ==="
for required in \
  "$app/assets/engine/opencode.mjs" \
  "$app/assets/cacert.pem" \
  "$app/jniLibs/arm64-v8a/libnode_exec.so" \
  "$app/jniLibs/x86_64/libnode_exec.so" \
  "$app/jniLibs/arm64-v8a/libc++_shared.so" \
  "$app/jniLibs/x86_64/libc++_shared.so"; do
  [ -f "$required" ] || { echo "missing: $required"; exit 1; }
  printf '  ok %s (%s)\n' "${required#"$root"/}" "$(du -h "$required" | cut -f1)"
done
echo "engine assets: $(find "$app/assets/engine" -type f | wc -l) files, $(du -sh "$app/assets/engine" | cut -f1)"
